// Deletes old records, keeping daily counts. A record goes 14 days after the partners saw it, or
// after 90 days if nobody looked. RETENTION_SEEN_DAYS and RETENTION_UNSEEN_DAYS change those, 0
// turns one off, and a plans/{uid} document with keepHistory keeps everything for that person.
const DAY_MS = 24 * 60 * 60 * 1000;
const PAGE = 200;
// People looked at per run; runs are 15 minutes apart and take turns.
const PEOPLE = 2;

const BREAKS = new Set(['paused', 'access_lost', 'signed_out', 'service_stopped', 'notifications_off',
  'force_stopped', 'interrupted', 'reinstalled', 'phone_off', 'no_check_in', 'watch_only']);

const days = (value, fallback) => Number(value ?? fallback) * DAY_MS;

export async function expireRecords(context) {
  const { db, now } = context;
  if (Math.floor(now / 60000) % 15 !== 0) return;
  const state = await db.get('system/retention');
  let token = state?.token ?? '';
  for (let i = 0; i < PEOPLE && context.room(); i++) {
    const { documents, next } = await db.page('users', 1, token);
    if (documents[0]) await expireFor(context, documents[0].id);
    token = next;
    if (!token) break;
  }
  if (token !== (state?.token ?? '')) await db.set('system/retention', { token });
}

async function expireFor(context, uid) {
  const { db, env, now } = context;
  if ((await db.get(`plans/${uid}`))?.keepHistory) return;
  const seenKept = days(env.RETENTION_SEEN_DAYS, 14);
  const unseenKept = days(env.RETENTION_UNSEEN_DAYS, 90);
  const unseenBefore = unseenKept ? now - unseenKept : 0;
  const seenBefore = seenKept ? await seenUpTo(context, uid, now - seenKept) : 0;
  const cutoff = Math.max(unseenBefore, seenBefore);
  if (!cutoff) return;

  const old = (collection) => db.query({
    parent: `users/${uid}`, collection, where: [['createdAt', 'LESS_THAN_OR_EQUAL', new Date(cutoff)]], orderBy: 'createdAt', limit: PAGE,
  });
  for (const collection of ['events', 'usage']) await remove(db, uid, collection, await old(collection));

  // What a waiting request holds stays, and what a late decision has only just shown gets its turn.
  const held = await old('held');
  if (!held.length) return;
  const path = (doc) => `users/${uid}/allowed/${doc.data.request}`;
  const requests = await db.getAll([...new Set(held.map(path))]);
  await remove(db, uid, 'held', held.filter((doc) => {
    const request = requests.get(path(doc))?.data;
    const shown = request?.withdrawnAt ?? (request?.approved === false ? request.decidedAt : null);
    return shown && (doc.data.createdAt <= unseenBefore || shown <= seenBefore);
  }));
}

/**
 * The newest look by every partner that is at least the waiting time old. Each partner link only holds
 * the latest look, so the earlier ones are remembered here.
 */
async function seenUpTo({ db }, uid, oldEnough) {
  const partners = (await db.list(`users/${uid}/partners`)).filter((p) => !p.data.removedAt);
  const looks = partners.map((p) => p.data.seenAt?.getTime() ?? 0);
  const latest = looks.length ? Math.min(...looks) : 0;
  const saved = (await db.get(`retention/${uid}`))?.marks ?? [];
  const marks = latest > (saved.at(-1) ?? 0) ? [...saved, latest] : saved;
  const due = marks.filter((mark) => mark <= oldEnough);
  const upTo = due.at(-1) ?? 0;
  // Older marks are covered by the newest one that is due.
  const keep = marks.filter((mark) => mark >= upTo);
  if (keep.join() !== saved.join()) await db.set(`retention/${uid}`, { marks: keep });
  return upTo;
}

/** Deletes [documents] and adds them to the daily counts in one commit, so nothing is counted twice. */
async function remove(db, uid, collection, documents) {
  const counts = {};
  const add = (day, field, amount = 1) => {
    counts[day] ??= {};
    counts[day][field] = (counts[day][field] ?? 0) + amount;
  };
  for (const { data } of documents) {
    const day = data.createdAt.toISOString().slice(0, 10);
    if (collection === 'usage') add(day, 'appMinutes', Math.round((data.to - data.from) / 60000));
    else if (data.kind === 'status') {
      if (BREAKS.has(data.status)) add(day, 'breaks');
      // A quiet spell is timed by the check-in that ended it.
      if (data.from && data.at && data.status !== 'no_check_in') add(day, 'breakMinutes', Math.round((data.at - data.from) / 60000));
    } else if (!data.quiet) add(day, data.severity >= 8 ? 'high' : data.severity >= 5 ? 'medium' : 'low');
  }
  await db.commit([
    ...documents.map((doc) => db.remove(doc.path)),
    ...Object.entries(counts).map(([day, fields]) => db.add(`users/${uid}/stats/${day}`, fields)),
  ]);
}
