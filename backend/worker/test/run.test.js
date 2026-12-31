// Runs inside `firebase emulators:exec` with auth and firestore. Only Google's push and token
// endpoints are faked; the database and accounts are the emulators.
import { test, before, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync, createVerify } from 'node:crypto';
import { run } from '../src/run.js';
import { Firestore } from '../src/firestore.js';
import { accessToken } from '../src/google.js';

const project = process.env.GCLOUD_PROJECT;
const env = {
  FIREBASE_PROJECT_ID: project,
  FIRESTORE_EMULATOR_HOST: process.env.FIRESTORE_EMULATOR_HOST,
  FIREBASE_AUTH_EMULATOR_HOST: process.env.FIREBASE_AUTH_EMULATOR_HOST,
};
const H = 3600e3;
const db = new Firestore(env, fetch);

let sent;
let bodies;
let pushStatus;
const fakeFetch = async (url, init) => {
  if (!String(url).startsWith('https://fcm.googleapis.com/')) return fetch(url, init);
  const { message } = JSON.parse(init.body);
  if (pushStatus[message.token]) return new Response('{}', { status: pushStatus[message.token] });
  sent.push(`${message.token}: ${message.notification.title}`);
  bodies.push(message.notification.body);
  return new Response('{}');
};
// Some work only runs on the quarter hour.
const quarter = (t) => Math.ceil(t / 900e3) * 900e3;
const sweep = (now = Date.now() + 60e3) => run(env, { fetch: fakeFetch, now });

before(() => assert.ok(env.FIRESTORE_EMULATOR_HOST, 'run through `npm test` in backend/'));
beforeEach(async () => {
  sent = [];
  bodies = [];
  pushStatus = {};
  await fetch(`http://${env.FIRESTORE_EMULATOR_HOST}/emulator/v1/projects/${project}/databases/(default)/documents`, { method: 'DELETE' });
});

/** A monitored person with one linked partner who has a phone to push to. */
async function pair(uid) {
  await db.set(`users/${uid}`, { name: uid });
  await db.set(`users/${uid}/partners/${uid}-pat`, { email: 'pat@example.com' });
  await db.set(`users/${uid}-pat/pushTokens/p1`, { token: `${uid}-token` });
}
const device = (uid, lastSeen, state = 'ok') =>
  db.set(`users/${uid}/devices/d1`, { name: 'Laptop', state, silent: false, lastSeen: new Date(lastSeen) });
const event = (uid, id, fields, at = Date.now()) =>
  db.set(`users/${uid}/events/${id}`, { deviceId: 'd1', createdAt: new Date(at), ...fields });

test('a flagged word is pushed to the partner without the word, and never to the monitored phone', async () => {
  await pair('jo');
  await device('jo', Date.now());
  await db.set('users/jo/pushTokens/d1', { token: 'jo-own-phone' });
  await event('jo', 'e1', { kind: 'detection', word: 'zebra', severity: 9, app: 'Chrome' });
  await sweep();
  assert.deepEqual(sent, ['jo-token: jo: flagged word recorded']);
  assert.ok(bodies[0].includes('Chrome') && bodies[0].includes('High'));
  assert.ok(!bodies[0].includes('zebra'));
});

test('a visit is one alert, then one follow-up when it ends', async () => {
  await pair('ki');
  await device('ki', Date.now());
  const start = Date.now() - 30e3;
  for (let i = 0; i < 4; i++) await event('ki', `e${i}`, { kind: 'detection', severity: 9, app: 'Chrome', visit: 'v1', at: start + i }, start + i);
  await sweep(Date.now() + 60e3);
  assert.deepEqual(sent, ['ki-token: ki: flagged word recorded']);
  await sweep(start + 4 * 60e3);
  assert.equal(sent.length, 1);
  await sweep(start + 7 * 60e3);
  await sweep(start + 8 * 60e3);
  assert.deepEqual(sent.slice(1), ['ki-token: ki: 3 more since then']);
  assert.match(bodies[1], /Chrome.*highest 9/);
  assert.equal((await db.list('visits')).length, 0);
  assert.equal((await db.list('digests')).length, 0);
});

test('a higher score in the same visit alerts again, and what was told is noted on each flag', async () => {
  await pair('lo');
  await device('lo', Date.now());
  const start = Date.now() - 30e3;
  for (const [i, severity] of [8, 9, 9, 10].entries()) {
    await event('lo', `e${i}`, { kind: 'detection', severity, app: 'Chrome', visit: 'v1' }, start + i);
  }
  await sweep();
  assert.equal(sent.length, 2);
  const told = [];
  for (let i = 0; i < 4; i++) told.push((await db.get(`users/lo/events/e${i}`)).alerts['lo-pat']);
  assert.deepEqual(told.map((t) => [t.what, t.why]), [['day', undefined], ['now', 'single'], ['more', undefined], ['now', 'higher']]);
  assert.equal((await db.get('digests/lo_lo-pat')).flags, 1);
});

test('the same screen is not counted twice when a run is repeated', async () => {
  await pair('me');
  await device('me', Date.now());
  await event('me', 'e1', { kind: 'detection', severity: 8, app: 'Chrome', visit: 'v1' }, Date.now() - 20e3);
  await sweep();
  await db.commit([db.remove('system/alerts')]);
  await sweep();
  assert.equal((await db.get('digests/me_me-pat')).flags, 1);
});

test('without a visit id, five minutes between flags starts another visit', async () => {
  await pair('ne');
  await device('ne', Date.now());
  const now = Date.now();
  await event('ne', 'a', { kind: 'detection', severity: 9, app: 'Chrome', at: now - 20 * 60e3 }, now - 40e3);
  await event('ne', 'b', { kind: 'detection', severity: 9, app: 'Chrome', at: now - 16 * 60e3 }, now - 30e3);
  await event('ne', 'c', { kind: 'detection', severity: 9, app: 'Chrome', at: now - 11 * 60e3 }, now - 20e3);
  await sweep(now);
  assert.deepEqual(sent, ['ne-token: ne: flagged word recorded', 'ne-token: ne: 1 more since then', 'ne-token: ne: flagged word recorded']);
});

test('each partner has their own preset', async () => {
  await pair('oz');
  await db.set('users/oz/partners/oz-strict', { preset: 'strict' });
  await db.set('users/oz/partners/oz-off', { preset: 'off' });
  await db.set('users/oz-strict/pushTokens/p1', { token: 'strict' });
  await db.set('users/oz-off/pushTokens/p1', { token: 'off' });
  await device('oz', Date.now());
  await event('oz', 'e1', { kind: 'detection', severity: 8, app: 'Chrome', visit: 'v1' }, Date.now() - 20e3);
  await sweep();
  assert.deepEqual(sent, ['strict: oz: flagged word recorded']);
  assert.deepEqual((await db.list('digests')).map((d) => d.id), ['oz_oz-pat']);
});

// The sample day on the mockup: [minute, app, score].
const SAMPLE = [[485, 'Messages', 2], [552, 'News', 7], [750, 'Shop', 9], [751, 'Shop', 8], [754, 'Shop', 8], [900, 'Photos', 5],
  [1040, 'Forum', 4], [1360, 'Browser', 10], [1361, 'Browser', 10], [1363, 'Browser', 9]];

for (const [preset, alerts] of [['strict', 4], ['balanced', 2], ['relaxed', 2]]) {
  test(`the sample day gives ${alerts} alerts when ${preset}`, async () => {
    const uid = `day-${preset}`;
    await pair(uid);
    await db.set(`users/${uid}/partners/${uid}-pat`, { preset });
    const start = Date.now() - 24 * H;
    await device(uid, Date.now() + 100 * H);
    let visit = 0;
    for (const [i, [minute, app, severity]] of SAMPLE.entries()) {
      const before = SAMPLE[i - 1];
      if (!before || before[1] !== app || minute - before[0] >= 5) visit += 1;
      const at = start + (minute - 485) * 60e3;
      await event(uid, `e${i}`, { kind: 'detection', severity, app, visit: `${uid}-${visit}`, at }, at);
      // The server runs every minute, so it sees each screen as it arrives.
      await sweep(at + 30e3);
    }
    await sweep(start + 23 * H);
    assert.equal(sent.filter((s) => s.endsWith('flagged word recorded')).length, alerts);
  });
}

test('each device on an account alerts for itself and is named', async () => {
  await pair('mo');
  await device('mo', Date.now());
  await db.set('users/mo/devices/pc', { name: 'Desk PC', state: 'ok', silent: false, lastSeen: new Date() });
  const start = Date.now() - 30e3;
  await event('mo', 'e1', { kind: 'detection', severity: 9, app: 'Chrome' }, start);
  await event('mo', 'e2', { kind: 'detection', severity: 9, app: 'msedge', deviceId: 'pc' }, start + 1);
  await event('mo', 'e3', { kind: 'detection', severity: 9, app: 'msedge', deviceId: 'pc' }, start + 2);
  await sweep();
  assert.equal(sent.length, 2);
  assert.ok(bodies[0].includes('Chrome on Laptop'), bodies[0]);
  assert.ok(bodies[1].includes('msedge on Desk PC'), bodies[1]);
});

test('breaks that the phone reports afterwards are pushed, except a phone that was off', async () => {
  await pair('lu');
  await device('lu', Date.now());
  const from = Date.now() - 45 * 60e3;
  await event('lu', 'e1', { kind: 'status', status: 'force_stopped', from, at: Date.now() }, Date.now() - 20e3);
  await event('lu', 'e2', { kind: 'status', status: 'phone_off', from, at: Date.now() }, Date.now() - 10e3);
  await sweep();
  assert.deepEqual(sent, ['lu-token: lu force-stopped the app']);
  assert.match(bodies[0], /45 minutes/);
});

test('a quiet spell is kept in the record with when it started', async () => {
  await pair('mo');
  const now = Date.now();
  await device('mo', now - 5 * H);
  await sweep(now);
  await device('mo', now);
  await sweep(quarter(now));
  const events = (await db.list('users/mo/events')).map((d) => d.data).sort((a, b) => a.status.localeCompare(b.status));
  assert.deepEqual(events.map((e) => [e.kind, e.status, e.from]),
    [['status', 'checking_in', now - 5 * H], ['status', 'no_check_in', now - 5 * H]]);
});

test('a status event is pushed to the partner once', async () => {
  await pair('ana');
  await device('ana', Date.now());
  await event('ana', 'e1', { kind: 'status', status: 'paused' });
  await sweep();
  await sweep();
  assert.deepEqual(sent, ['ana-token: ana paused monitoring']);
});

test('a backlog larger than one run is delivered over later runs, none twice', async () => {
  await pair('max');
  await device('max', Date.now());
  const start = Date.now() - 30e3;
  for (let i = 0; i < 12; i++) await event('max', `e${i}`, { kind: 'status', status: 'paused' }, start + i);
  await sweep();
  assert.ok(sent.length > 0 && sent.length < 12, `first run sent ${sent.length}`);
  for (let i = 0; i < 5; i++) await sweep();
  assert.equal(sent.length, 12);
});

test('a push that fails for now is retried on the next run', async () => {
  await pair('cy');
  await device('cy', Date.now());
  await event('cy', 'e1', { kind: 'status', status: 'signed_out' });
  pushStatus['cy-token'] = 503;
  await sweep();
  pushStatus = {};
  await sweep();
  assert.deepEqual(sent, ['cy-token: cy signed out']);
});

test('a token that no longer exists is forgotten and does not block alerts', async () => {
  await pair('di');
  await device('di', Date.now());
  await event('di', 'e1', { kind: 'status', status: 'paused' });
  pushStatus['di-token'] = 404;
  await sweep();
  assert.equal(await db.get('users/di-pat/pushTokens/p1'), null);
});

test('silence is pushed once, and the return once', async () => {
  await pair('bo');
  const now = Date.now();
  await device('bo', now - 5 * H);
  await sweep(now);
  await sweep(now);
  await device('bo', now);
  await sweep(quarter(now));
  await sweep(quarter(now));
  assert.deepEqual(sent, ['bo-token: No check-in from bo', 'bo-token: bo is checking in again']);
});

test('a device that was signed out or shut down on purpose stays quiet', async () => {
  await pair('el');
  await device('el', Date.now() - 5 * H, 'shut_down');
  await sweep();
  assert.deepEqual(sent, []);
});

test('a removed partner is told, then the link is gone', async () => {
  await pair('fi');
  await db.set('users/fi-pat/watching/fi', { email: 'fi@example.com' });
  await db.set('users/fi/partners/fi-pat', { email: 'pat@example.com', removedAt: new Date() });
  await sweep();
  await sweep();
  assert.deepEqual(sent, ["fi-token: You are no longer fi's partner"]);
  assert.equal(await db.get('users/fi/partners/fi-pat'), null);
  assert.equal(await db.get('users/fi-pat/watching/fi'), null);
});

test('a removed partner gets no further alerts', async () => {
  await pair('gu');
  await device('gu', Date.now());
  await db.set('users/gu/partners/gu-pat', { email: 'pat@example.com', removedAt: new Date() });
  await event('gu', 'e1', { kind: 'status', status: 'paused' });
  await sweep();
  assert.deepEqual(sent, ["gu-token: You are no longer gu's partner"]);
});

async function createAccount(email) {
  const res = await fetch(`http://${env.FIREBASE_AUTH_EMULATOR_HOST}/identitytoolkit.googleapis.com/v1/accounts:signUp?key=x`,
    { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email, password: 'emulator-only-pass', returnSecureToken: true }) });
  const { localId } = await res.json();
  assert.ok(localId, 'the auth emulator created an account');
  return localId;
}

test('deleting an account tells the partner and removes everything, including the sign-in', async () => {
  const email = `gone-${Date.now()}@example.com`;
  const uid = await createAccount(email);
  await pair(uid);
  await device(uid, Date.now());
  for (let i = 0; i < 3; i++) await event(uid, `e${i}`, { kind: 'detection', word: 'cat' });
  await db.set(`users/${uid}/pushTokens/d1`, { token: 'mine' });
  await db.set(`users/other/partners/${uid}`, { email });
  await db.set(`users/${uid}/watching/other`, { email: 'o@example.com' });
  await db.set(`users/${uid}/usage/u1`, { app: 'Chrome' });
  await db.set(`visits/${uid}_v9`, { uid, endsAt: new Date(Date.now() + 100 * H) });
  await db.set(`users/${uid}/allowed/com.bank`, { name: 'Bank' });
  await db.set(`users/${uid}/held/h1`, { word: 'cat' });
  await db.set(`users/${uid}/settings/pictures`, { level: 'low' });
  await db.set(`invites/CODE-${uid}`, { ownerUid: uid });
  await db.set(`users/${uid}`, { name: 'hal', deleteRequested: new Date() });

  for (let i = 0; i < 3; i++) await sweep();

  assert.deepEqual(sent, [`${uid}-token: hal deleted their account`]);
  for (const path of [`users/${uid}`, `users/${uid}/devices/d1`, `users/${uid}/events/e0`, `users/${uid}/pushTokens/d1`,
    `users/${uid}/settings/pictures`, `visits/${uid}_v9`,
    `users/${uid}/partners/${uid}-pat`, `users/other/partners/${uid}`, `invites/CODE-${uid}`]) {
    assert.equal(await db.get(path), null, path);
  }
  const again = await createAccount(email);
  assert.ok(again, 'the email can be used again, so the old sign-in was removed');
  assert.equal((await db.list(`users/${uid}/usage`)).length, 0);
  assert.equal((await db.list(`users/${uid}/allowed`)).length, 0);
  assert.equal((await db.list(`users/${uid}/held`)).length, 0);
});

test('the service account signs a token request Google can verify', async () => {
  const { privateKey, publicKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
  const account = { client_email: 'worker@example.com', private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }) };
  let assertion;
  const token = await accessToken({ FIREBASE_SERVICE_ACCOUNT: JSON.stringify(account) }, async (url, init) => {
    assert.equal(url, 'https://oauth2.googleapis.com/token');
    assertion = new URLSearchParams(init.body).get('assertion');
    return new Response(JSON.stringify({ access_token: 'abc', expires_in: 3600 }));
  });
  assert.equal(token, 'abc');
  const [head, claims, signature] = assertion.split('.');
  assert.ok(createVerify('RSA-SHA256').update(`${head}.${claims}`).verify(publicKey, signature, 'base64url'));
  const body = JSON.parse(Buffer.from(claims, 'base64url'));
  assert.equal(body.iss, 'worker@example.com');
  assert.match(body.scope, /firebase\.messaging/);
  assert.match(body.scope, /datastore/);
});

test('a request to leave an app unread is pushed to the partner', async () => {
  await pair('al');
  await device('al', Date.now());
  await event('al', 'r1', { kind: 'status', status: 'allow_requested', app: 'My Bank', reason: 'banking', at: Date.now() });
  await sweep();
  assert.deepEqual(sent, ['al-token: al asks to leave an app unread']);
  assert.ok(bodies[0].includes('My Bank') && bodies[0].includes('banking'));
});

const ask = async (uid, at) => {
  await db.set(`users/${uid}/allowed/r1`, { name: 'Shop', kind: 'app' });
  await event(uid, 'ask', { kind: 'status', status: 'allow_requested', app: 'Shop', request: 'r1' }, at - 20e3);
};

test('a waiting request reminds the partner the same day, the next day and 3 days later', async () => {
  await pair('ro');
  const start = Date.now();
  await device('ro', start + 200 * H);
  await ask('ro', start);
  await sweep(start);
  assert.equal(sent.length, 1);
  for (const [hours, total] of [[1, 1], [5, 2], [23, 2], [25, 3], [95, 3], [97, 4], [180, 4]]) {
    await sweep(start + hours * H);
    assert.equal(sent.length, total, `after ${hours} hours`);
  }
  assert.ok(sent.every((s) => s.startsWith('ro-token: ')));
});

test('approval deletes what was held and ends the reminders', async () => {
  await pair('su');
  const start = Date.now();
  await device('su', start + 10 * H);
  await ask('su', start);
  await db.set('users/su/held/h1', { request: 'r1', word: 'cat' });
  await db.set('users/su/held/other', { request: 'r2', word: 'cat' });
  await sweep(start);
  await db.set('users/su/allowed/r1', { name: 'Shop', kind: 'app', approved: true });
  await sweep(start + 5 * H);
  assert.equal(sent.length, 1);
  assert.deepEqual((await db.list('users/su/held')).map((d) => d.id), ['other']);
  assert.equal((await db.list('reminders')).length, 0);
});

test('a declined or withdrawn request keeps what was held and is not chased', async () => {
  for (const [uid, answer] of [['ta', { approved: false }], ['ub', { withdrawnAt: new Date() }]]) {
    await pair(uid);
    const start = Date.now();
    await device(uid, start + 10 * H);
    await ask(uid, start);
    await db.set(`users/${uid}/held/h1`, { request: 'r1', word: 'cat' });
    await sweep(start);
    await db.set(`users/${uid}/allowed/r1`, { name: 'Shop', ...answer });
    await sweep(start + 5 * H);
    assert.equal((await db.list(`users/${uid}/held`)).length, 1);
  }
  assert.equal(sent.length, 2);
  assert.equal((await db.list('reminders')).length, 0);
});

const prefs = (uid, alerts) => db.set(`users/${uid}/partners/${uid}-pat`, { alerts });

test('Missing spells are pushed, saved for the daily summary or dropped, as the partner chose', async () => {
  await pair('vi');
  await prefs('vi', { high: 0, medium: 1, low: 2, breaks: 1 });
  const start = quarter(Date.now());
  await device('vi', start + 40 * H);
  await event('vi', 'm', { kind: 'detection', severity: 8, app: 'Chrome' }, start - 40e3);
  await event('vi', 'h', { kind: 'detection', severity: 8, app: 'Mail' }, start - 30e3);
  await event('vi', 'b', { kind: 'status', status: 'access_lost', at: start }, start - 20e3);
  await sweep(start);
  assert.equal(sent.length, 0);
  await sweep(start + 23 * H);
  assert.equal(sent.length, 0);
  await sweep(start + 25 * H);
  assert.deepEqual(sent, ['vi-token: vi: daily summary']);
  assert.match(bodies[0], /^2 flags that did not alert you, highest 8 of 10, 1 Missing spell/);
  await sweep(start + 50 * H);
  assert.equal(sent.length, 1);
});

test('a low flag is only recorded, and a summary saved before visits is still sent whole', async () => {
  await pair('wi');
  const start = quarter(Date.now());
  await device('wi', start + 40 * H);
  await db.set('digests/wi_wi-pat', { uid: 'wi', partner: 'wi-pat', dueAt: new Date(start + H), medium: 2 });
  await event('wi', 'l', { kind: 'detection', severity: 2, app: 'Chrome' }, start - 40e3);
  await sweep(start);
  assert.equal(sent.length, 0);
  await sweep(start + 25 * H);
  assert.match(bodies[0], /^2 flags that did not alert you\./);
});

test('asking for help is pushed to the partner, without the message', async () => {
  await pair('wu');
  await device('wu', Date.now());
  await event('wu', 'h', { kind: 'status', status: 'help', message: 'Call me tonight?', at: Date.now() }, Date.now() - 20e3);
  await sweep();
  assert.deepEqual(sent, ['wu-token: wu is asking for help']);
  assert.equal(bodies[0], 'Open StayAccountable to read it, and get in touch.');
});

test('turning off your own monitoring is told once, and the quiet that follows is expected', async () => {
  await pair('xi');
  const now = Date.now();
  await device('xi', now - 30e3, 'watch_only');
  await event('xi', 'w', { kind: 'status', status: 'watch_only', at: now }, now - 20e3);
  await sweep(now);
  await sweep(now + 5 * H);
  assert.deepEqual(sent, ['xi-token: xi stopped monitoring their phone']);
});

test('an open request is looked at hourly, not every minute', async () => {
  await pair('yu');
  const start = Date.now();
  await device('yu', start + 10 * H);
  await ask('yu', start);
  await db.set('users/yu/held/h1', { request: 'r1', word: 'cat' });
  await sweep(start);
  await db.set('users/yu/allowed/r1', { name: 'Shop', approved: true });
  await sweep(start + 60e3);
  assert.equal((await db.list('users/yu/held')).length, 1);
  await sweep(start + H + 60e3);
  assert.equal((await db.list('users/yu/held')).length, 0);
});

const DAY = 24 * H;
const ids = async (path) => (await db.list(path)).map((d) => d.id).sort();
const flag = (uid, id, at, severity = 8) => event(uid, id, { kind: 'detection', word: 'cat', severity, app: 'Chrome' }, at);

test('a phone that comes back is noticed on the quarter hour', async () => {
  await pair('za');
  const start = quarter(Date.now());
  await device('za', start - 5 * H);
  await sweep(start + 60e3);
  await device('za', start + 2 * 60e3);
  await sweep(start + 3 * 60e3);
  assert.equal(sent.length, 1);
  await sweep(start + 900e3);
  assert.equal(sent.length, 2);
});

test('records go 14 days after the partner saw them, leaving counts', async () => {
  await pair('ab');
  const seen = quarter(Date.now());
  await device('ab', seen + 100 * DAY);
  await flag('ab', 'old-high', seen - 2 * H);
  await flag('ab', 'old-low', seen - H, 2);
  await event('ab', 'gap', { kind: 'status', status: 'force_stopped', from: seen - 3 * H, at: seen - 2 * H }, seen - 2 * H);
  await db.set('users/ab/usage/u1', { app: 'Chrome', from: seen - 2 * H, to: seen - 2 * H + 600e3, createdAt: new Date(seen - H) });
  await flag('ab', 'new', seen + H);
  await db.set('users/ab/partners/ab-pat', { email: 'pat@example.com', seenAt: new Date(seen) });
  await sweep(seen + 900e3);
  await sweep(seen + 13 * DAY);
  assert.equal((await ids('users/ab/events')).length, 4);
  await sweep(seen + 15 * DAY);
  assert.deepEqual(await ids('users/ab/events'), ['new']);
  assert.deepEqual(await ids('users/ab/usage'), []);
  // Counts are kept per day, and these records straddle midnight UTC when run just after it.
  const days = await db.list('users/ab/stats');
  const [high, low, breaks, breakMinutes, appMinutes] = ['high', 'low', 'breaks', 'breakMinutes', 'appMinutes']
    .map((key) => days.reduce((sum, day) => sum + (day.data[key] ?? 0), 0));
  assert.deepEqual({ high, low, breaks, breakMinutes, appMinutes }, { high: 1, low: 1, breaks: 1, breakMinutes: 60, appMinutes: 10 });
  assert.ok(!JSON.stringify(days.map((day) => day.data)).includes('cat'));
});

test('unseen records go after 90 days, but not what a waiting request holds', async () => {
  await pair('cd');
  const now = quarter(Date.now());
  await device('cd', now);
  await flag('cd', 'ancient', now - 91 * DAY);
  await flag('cd', 'recent', now - 89 * DAY);
  await db.set('users/cd/allowed/wait', { name: 'Shop' });
  await db.set('users/cd/allowed/no', { name: 'Notes', approved: false, decidedAt: new Date(now - 91 * DAY) });
  await db.set('users/cd/held/waiting', { request: 'wait', severity: 8, createdAt: new Date(now - 91 * DAY) });
  await db.set('users/cd/held/declined', { request: 'no', severity: 8, createdAt: new Date(now - 91 * DAY) });
  await sweep(now);
  assert.deepEqual(await ids('users/cd/events'), ['recent']);
  assert.deepEqual(await ids('users/cd/held'), ['waiting']);
});

test('full history can be kept, for one person or for everyone', async () => {
  const now = quarter(Date.now());
  await pair('ef');
  await device('ef', now);
  await flag('ef', 'ancient', now - 200 * DAY);
  await db.set('plans/ef', { keepHistory: true });
  await sweep(now);
  assert.deepEqual(await ids('users/ef/events'), ['ancient']);
  await db.set('plans/ef', { keepHistory: false });
  await run({ ...env, RETENTION_UNSEEN_DAYS: '0' }, { fetch: fakeFetch, now });
  assert.deepEqual(await ids('users/ef/events'), ['ancient']);
  await sweep(now);
  assert.deepEqual(await ids('users/ef/events'), []);
});

test('a device a partner removed is never announced as quiet or back', async () => {
  await pair('rm');
  await device('rm', Date.now() - 4 * H);
  await sweep();
  assert.equal(sent.length, 1);
  await db.commit([db.merge('users/rm/devices/d1', { removedAt: new Date(), silent: true })]);
  await sweep(quarter(Date.now() + 60e3));
  assert.equal(sent.length, 1);
  assert.deepEqual(await db.list('quiet'), []);
});
