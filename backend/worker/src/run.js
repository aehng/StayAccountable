import {
  SILENCE_MS, deletedAlert, detectionAlert, digestAlert, isExpectedQuiet, reminderAlert, removedAlert, returnedAlert, silentAlert, statusAlert,
} from './alerts.js';
import { Firestore } from './firestore.js';
import { accessToken } from './google.js';
import { expireRecords } from './retention.js';

// The free plan allows 50 outgoing requests per run. Work left over waits for the next minute.
const REQUEST_BUDGET = 45;
// What one more alert can cost: names, partners, their tokens and the pushes.
const ALERT_COST = 10;
// Events are read a few seconds late so that one still being committed is not skipped.
const SETTLE_MS = 5000;
const FIRST_RUN_LOOKBACK_MS = 10 * 60 * 1000;
const EVENT_PAGE = 200;
// Work that can wait runs on the quarter hour, to save database reads.
const quarterHour = (now) => Math.floor(now / 60000) % 15 === 0;
// Flagged words come in bursts; one push covers a burst.
const DETECTION_COOLDOWN_MS = 5 * 60 * 1000;
const DIGEST_AFTER_MS = 24 * 60 * 60 * 1000;
// What a partner is told unless they choose otherwise: 0 right away, 1 daily summary, 2 never.
const ALERT_DEFAULTS = { high: 0, medium: 1, low: 2, breaks: 0 };
// An unanswered request is kept for good, so it is only looked at this often: every look costs reads.
const REQUEST_CHECK_MS = 60 * 60 * 1000;
// Reminders for an unanswered skip request: the same day, the next day, then 3 days after that.
const REMIND_AFTER_MS = [4, 24, 96].map((hours) => hours * 60 * 60 * 1000);

/** One pass over everything a partner might need to hear about. */
export async function run(env, { fetch: fetcher = (...args) => fetch(...args), now = Date.now() } = {}) {
  let used = 0;
  const counted = (...args) => { used += 1; return fetcher(...args); };
  const context = { env, fetch: counted, now, pushed: 0, db: new Firestore(env, counted), room: () => REQUEST_BUDGET - used >= ALERT_COST };

  // One failing part must not stop the others.
  const failures = [];
  for (const part of [announceRemovals, deleteAccounts, announceEvents, followRequests, sendDigests, announceSilence, announceReturns, expireRecords]) {
    try {
      if (context.room()) await part(context);
    } catch (error) {
      failures.push(error);
    }
  }
  if (failures.length) throw new AggregateError(failures, failures.map((e) => e.message).join('; '));
}

const nameOf = (data) => data?.name || data?.email || 'your partner';

/** Sends to every phone of one user. False means a temporary failure worth retrying. */
async function pushTo({ env, fetch: fetcher, db }, uid, { title, body }) {
  let delivered = true;
  for (const entry of await db.list(`users/${uid}/pushTokens`)) {
    const response = await fetcher(`https://fcm.googleapis.com/v1/projects/${env.FIREBASE_PROJECT_ID}/messages:send`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${await accessToken(env, fetcher)}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        message: {
          token: entry.data.token,
          notification: { title, body },
          android: { priority: 'HIGH', notification: { channel_id: 'partner' } },
          webpush: { headers: { Urgency: 'high' } },
        },
      }),
    });
    if (response.status === 404) await db.commit([db.remove(entry.path)]);
    else if (response.status === 429 || response.status >= 500) delivered = false;
    else if (!response.ok) console.warn(`Push refused: ${response.status}`);
  }
  return delivered;
}

/** With a [kind] each partner's choice for it applies: now, in their daily summary, or not at all. */
async function notifyPartners(context, owner, message, kind, cooling = false) {
  let delivered = true;
  const later = [];
  for (const partner of await context.db.list(`users/${owner}/partners`)) {
    if (partner.data.removedAt) continue;
    const choice = kind ? partner.data.alerts?.[kind] ?? ALERT_DEFAULTS[kind] : 0;
    if (choice === 1) later.push(partner.id);
    else if (choice === 0 && !cooling) {
      context.pushed += 1;
      if (!(await pushTo(context, partner.id, message))) delivered = false;
    }
  }
  // Saved last: a retry of a failed push must not count the same thing twice.
  if (delivered) for (const partner of later) await saveForSummary(context, owner, partner, kind);
  return delivered;
}

async function saveForSummary({ db, now }, owner, partner, kind) {
  const path = `digests/${owner}_${partner}`;
  const saved = await db.get(path);
  if (!saved) await db.set(path, { uid: owner, partner, dueAt: new Date(now + DIGEST_AFTER_MS), [kind]: 1 });
  else await db.commit([db.add(path, { [kind]: 1 })]);
}

async function sendDigests(context) {
  const { db, now } = context;
  if (!quarterHour(now)) return;
  const due = await db.query({ collection: 'digests', where: [['dueAt', 'LESS_THAN_OR_EQUAL', new Date(now)]], orderBy: 'dueAt', limit: 5 });
  for (const digest of due) {
    if (!context.room()) return;
    const { uid, partner } = digest.data;
    const link = await db.get(`users/${uid}/partners/${partner}`);
    if (link && !link.removedAt) {
      const person = nameOf(await db.get(`users/${uid}`));
      if (!(await pushTo(context, partner, digestAlert(digest.data, person)))) continue;
    }
    await db.commit([db.remove(digest.path)]);
  }
}

async function announceRemovals(context) {
  const { db } = context;
  for (const link of await db.having('partners', 'removedAt', { group: true, limit: 3 })) {
    if (!context.room()) return;
    const [, owner, , partner] = link.parts;
    if (await pushTo(context, partner, removedAlert(nameOf(await db.get(`users/${owner}`))))) {
      await db.commit([db.remove(link.path), db.remove(`users/${partner}/watching/${owner}`)]);
    }
  }
}

/** Accounts are erased here because clients cannot delete events, and the partner must hear first. */
async function deleteAccounts(context) {
  const { db } = context;
  const [account] = await db.having('users', 'deleteRequested', { limit: 1 });
  if (!account) return;
  const uid = account.id;
  if (!account.data.deletionNotified) {
    if (!(await notifyPartners(context, uid, deletedAlert(nameOf(account.data))))) return;
    await db.commit([db.merge(account.path, { deletionNotified: true })]);
  }

  const under = (name) => db.list(`users/${uid}/${name}`, ['events', 'usage', 'held', 'stats'].includes(name) ? EVENT_PAGE : 50);
  const [stats, words, settings, suggestions, events, usage, held, allowed, devices, partners, watching, tokens] = [
    await under('stats'), await under('words'), await under('settings'), await under('suggestions'), await under('events'), await under('usage'), await under('held'), await under('allowed'), await under('devices'), await under('partners'),
    await under('watching'), await under('pushTokens'),
  ];
  const reminders = await db.query({ collection: 'reminders', where: [['uid', 'EQUAL', uid]] });
  const digests = await db.query({ collection: 'digests', where: [['uid', 'EQUAL', uid]] });
  const invites = await db.query({ collection: 'invites', where: [['ownerUid', 'EQUAL', uid]] });
  const paths = [
    ...[stats, words, settings, suggestions, events, usage, held, allowed, devices, partners, watching, tokens, invites, reminders, digests].flat().map((d) => d.path),
    ...partners.map((p) => `users/${p.id}/watching/${uid}`),
    ...watching.map((w) => `users/${w.id}/partners/${uid}`),
    ...devices.map((d) => `quiet/${uid}_${d.id}`),
    `retention/${uid}`, `plans/${uid}`,
  ];
  await db.commit(paths.map((path) => db.remove(path)));
  // More than one page of history: finish on a later run.
  if ([events, usage, held, stats].some((page) => page.length === EVENT_PAGE)) return;

  await deleteSignIn(context, uid);
  await db.commit([db.remove(account.path), db.remove(`pushes/${uid}`)]);
}

async function deleteSignIn({ env, fetch: fetcher }, uid) {
  const emulator = env.FIREBASE_AUTH_EMULATOR_HOST;
  const host = emulator ? `http://${emulator}/identitytoolkit.googleapis.com` : 'https://identitytoolkit.googleapis.com';
  const response = await fetcher(`${host}/v1/projects/${env.FIREBASE_PROJECT_ID}/accounts:delete`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${emulator ? 'owner' : await accessToken(env, fetcher)}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({ localId: uid }),
  });
  if (!response.ok && !(await response.text()).includes('USER_NOT_FOUND')) {
    throw new Error(`Could not delete a sign-in: ${response.status}`);
  }
}

async function announceEvents(context) {
  const { db, now } = context;
  const saved = await db.get('system/alerts');
  let cursor = saved ?? { createdAt: new Date(now - FIRST_RUN_LOOKBACK_MS).toISOString(), name: '' };
  let moved = !saved;

  const values = [{ timestampValue: cursor.createdAt }];
  if (cursor.name) values.push({ referenceValue: cursor.name });
  const events = await db.query({
    collection: 'events',
    group: true,
    where: [['kind', 'IN', ['status', 'detection']], ['createdAt', 'LESS_THAN_OR_EQUAL', new Date(now - SETTLE_MS)]],
    orderBy: 'createdAt',
    startAt: { values, before: false },
    limit: 10,
  });

  for (const event of events) {
    if (!context.room()) break;
    const uid = event.parts[1];
    if (event.data.kind === 'detection') {
      if (!(await announceDetection(context, uid, event.data))) break;
    } else if (statusAlert(event.data, '', '')) {
      const person = nameOf(await db.get(`users/${uid}`));
      const device = await db.get(`users/${uid}/devices/${event.data.deviceId}`);
      // Requests and calls for help always get through.
      const kind = ['help', 'allow_requested'].includes(event.data.status) ? undefined : 'breaks';
      if (!(await notifyPartners(context, uid, statusAlert(event.data, person, device?.name || 'a device'), kind))) break;
      if (event.data.status === 'allow_requested' && event.data.request) {
        await db.set(`reminders/${uid}_${event.data.request}`, { uid, request: event.data.request, askedAt: new Date(now), checkAt: new Date(now), sent: 0 });
      }
    }
    // The untouched timestamp string keeps microseconds that a Date would drop.
    cursor = { createdAt: event.raw.fields.createdAt.timestampValue, name: event.raw.name };
    moved = true;
  }
  if (moved) await db.set('system/alerts', cursor);
}

/** False means try this event again later. */
async function announceDetection(context, uid, detection) {
  const { db, now } = context;
  const severity = detection.severity ?? 10;
  const kind = severity >= 8 ? 'high' : severity >= 5 ? 'medium' : 'low';
  const person = nameOf(await db.get(`users/${uid}`));
  // A burst on one device is one push; summaries count every flag, so only immediate ones cool down.
  const last = await db.get(`pushes/${uid}`);
  const key = `${kind}At_${detection.deviceId}`;
  const cooling = now - last?.[key] < DETECTION_COOLDOWN_MS;
  const device = cooling ? null : await db.get(`users/${uid}/devices/${detection.deviceId}`);
  const before = context.pushed;
  if (!(await notifyPartners(context, uid, detectionAlert(detection, person, device?.name), kind, cooling))) return false;
  if (context.pushed > before) await db.set(`pushes/${uid}`, { ...last, [key]: new Date(now) });
  return true;
}

/**
 * Skip requests until a partner answers or the person withdraws: remind the partner a few times, and
 * on approval delete what was held, which only the server can do.
 */
async function followRequests(context) {
  const { db, now } = context;
  const open = await db.query({ collection: 'reminders', where: [['checkAt', 'LESS_THAN_OR_EQUAL', new Date(now)]], orderBy: 'checkAt', limit: 10 });
  const requestPath = (entry) => `users/${entry.data.uid}/allowed/${entry.data.request}`;
  const requests = await db.getAll(open.map(requestPath));
  for (const entry of open) {
    if (!context.room()) return;
    const { uid, request, askedAt, sent } = entry.data;
    const asked = requests.get(requestPath(entry))?.data;
    if (asked?.approved === true) {
      const held = await db.query({ parent: `users/${uid}`, collection: 'held', where: [['request', 'EQUAL', request]], limit: EVENT_PAGE });
      const writes = held.map((doc) => db.remove(doc.path));
      if (held.length < EVENT_PAGE) writes.push(db.remove(entry.path));
      await db.commit(writes);
    } else if (!asked || asked.approved === false || asked.withdrawnAt) {
      await db.commit([db.remove(entry.path)]);
    } else {
      const due = sent < REMIND_AFTER_MS.length && now - askedAt >= REMIND_AFTER_MS[sent];
      if (due) {
        const person = nameOf(await db.get(`users/${uid}`));
        if (!(await notifyPartners(context, uid, reminderAlert(asked, person)))) continue;
      }
      await db.commit([db.merge(entry.path, { sent: due ? sent + 1 : sent, checkAt: new Date(now + REQUEST_CHECK_MS) })]);
    }
  }
}

/** An entry in the person's record for a spell the server saw, so it can be shown as a break. */
function breakEvent(db, uid, status, deviceId, since, now) {
  return db.replace(`users/${uid}/events/${status}-${deviceId}-${since.getTime()}`,
    { kind: 'status', status, deviceId, from: since.getTime(), at: now, createdAt: new Date(now) });
}

async function announceSilence(context) {
  const { db, now } = context;
  const quiet = await db.query({
    collection: 'devices',
    group: true,
    where: [['silent', 'EQUAL', false], ['lastSeen', 'LESS_THAN', new Date(now - SILENCE_MS)]],
    orderBy: 'lastSeen',
    limit: 3,
  });
  for (const device of quiet) {
    if (!context.room()) return;
    const uid = device.parts[1];
    // Marked only if no check-in has arrived in the meantime.
    const writes = [db.merge(device.path, { silent: true }, device.raw.updateTime)];
    if (!isExpectedQuiet(device.data.state)) {
      const person = nameOf(await db.get(`users/${uid}`));
      const message = silentAlert(person, device.data.name || 'A device', device.data.lastSeen);
      if (!(await notifyPartners(context, uid, message, 'breaks'))) continue;
      writes.push(db.replace(`quiet/${uid}_${device.id}`, { uid, deviceId: device.id, lastSeen: device.data.lastSeen }));
      writes.push(breakEvent(db, uid, 'no_check_in', device.id, device.data.lastSeen, now));
    }
    await db.commit(writes);
  }
}

async function announceReturns(context) {
  const { db, now } = context;
  if (!quarterHour(now)) return;
  const reported = await db.list('quiet');
  const devicePath = (entry) => `users/${entry.data.uid}/devices/${entry.data.deviceId}`;
  const devices = await db.getAll(reported.map(devicePath));
  for (const entry of reported) {
    if (!context.room()) return;
    const device = devices.get(devicePath(entry));
    const removed = Boolean(device?.data.removedAt);
    if (device && !removed && !(device.data.lastSeen > entry.data.lastSeen)) continue;
    const returned = device && !removed;
    if (returned) {
      const person = nameOf(await db.get(`users/${entry.data.uid}`));
      const message = returnedAlert(person, device.data.name || 'A device');
      if (!(await notifyPartners(context, entry.data.uid, message, 'breaks'))) continue;
    }
    const writes = [db.remove(entry.path)];
    if (returned) writes.push(breakEvent(db, entry.data.uid, 'checking_in', entry.data.deviceId, entry.data.lastSeen, device.data.lastSeen.getTime()));
    await db.commit(writes);
  }
}
