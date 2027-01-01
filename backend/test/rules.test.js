const { test, before, after, beforeEach } = require('node:test');
const fs = require('node:fs');
const path = require('node:path');
const { initializeTestEnvironment, assertSucceeds, assertFails } = require('@firebase/rules-unit-testing');
const { doc, getDoc, getDocs, setDoc, updateDoc, deleteDoc, collection, serverTimestamp, deleteField, Timestamp, query, where } = require('firebase/firestore');

let env;
before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-rules',
    firestore: { rules: fs.readFileSync(path.join(__dirname, '..', 'firestore.rules'), 'utf8') },
  });
});
after(() => env.cleanup());
beforeEach(() => env.clearFirestore());

const db = (uid) => env.authenticatedContext(uid, { email: `${uid}@example.com` }).firestore();
const seed = (fn) => env.withSecurityRulesDisabled((ctx) => fn(ctx.firestore()));

const event = () => ({ kind: 'detection', word: 'cat', severity: 8, app: 'chrome', deviceId: 'd1', at: 1, createdAt: serverTimestamp() });
const device = () => ({ name: 'Phone', platform: 'android', state: 'ok', silent: false, lastSeen: serverTimestamp() });
const link = (code) => ({ email: 'pat@example.com', code, createdAt: serverTimestamp() });
const linkPartner = () => seed((s) => setDoc(doc(s, 'users/sam/partners/pat'), { email: 'pat@example.com' }));

test('a user writes their own events but nobody can change or delete them', async () => {
  await assertSucceeds(setDoc(doc(db('sam'), 'users/sam/events/e1'), event()));
  await assertFails(updateDoc(doc(db('sam'), 'users/sam/events/e1'), { word: 'x' }));
  await assertFails(deleteDoc(doc(db('sam'), 'users/sam/events/e1')));
});

test('events cannot be forged for someone else or backdated', async () => {
  await assertFails(setDoc(doc(db('eve'), 'users/sam/events/e1'), event()));
  await assertFails(setDoc(doc(db('sam'), 'users/sam/events/e2'), { ...event(), createdAt: Timestamp.fromMillis(0) }));
  await assertFails(setDoc(doc(db('sam'), 'users/sam/events/e3'), { ...event(), kind: 'other' }));
});

test('a linked partner reads events and devices; strangers cannot', async () => {
  await seed((s) => setDoc(doc(s, 'users/sam/events/e1'), { kind: 'status' }));
  await assertFails(getDocs(collection(db('pat'), 'users/sam/events')));
  await linkPartner();
  await assertSucceeds(getDocs(collection(db('pat'), 'users/sam/events')));
  await assertSucceeds(getDocs(collection(db('pat'), 'users/sam/devices')));
  await assertFails(getDocs(collection(db('eve'), 'users/sam/events')));
  await assertFails(setDoc(doc(db('pat'), 'users/sam/events/e2'), event()));
});

test('a device heartbeat must use server time and the device cannot be removed', async () => {
  await assertSucceeds(setDoc(doc(db('sam'), 'users/sam/devices/d1'), device()));
  await assertFails(setDoc(doc(db('sam'), 'users/sam/devices/d1'), { ...device(), lastSeen: Timestamp.fromMillis(Date.now() + 1e9) }));
  await assertFails(deleteDoc(doc(db('sam'), 'users/sam/devices/d1')));
});

test('an invite code links a partner', async () => {
  await assertSucceeds(setDoc(doc(db('sam'), 'invites/CODE1234'), { ownerUid: 'sam', ownerEmail: 'sam@example.com', createdAt: serverTimestamp() }));
  await assertSucceeds(getDoc(doc(db('pat'), 'invites/CODE1234')));
  await assertSucceeds(setDoc(doc(db('pat'), 'users/sam/partners/pat'), link('CODE1234')));
});

test('linking needs a real, fresh invite from that person, and you cannot be your own partner', async () => {
  await seed(async (s) => {
    await setDoc(doc(s, 'invites/OLD00000'), { ownerUid: 'sam', createdAt: Timestamp.fromMillis(Date.now() - 49 * 3600e3) });
    await setDoc(doc(s, 'invites/MINE0000'), { ownerUid: 'sam', createdAt: Timestamp.now() });
  });
  await assertFails(setDoc(doc(db('pat'), 'users/sam/partners/pat'), link('NOPE0000')));
  await assertFails(setDoc(doc(db('pat'), 'users/sam/partners/pat'), link('OLD00000')));
  await assertFails(setDoc(doc(db('pat'), 'users/lee/partners/pat'), link('MINE0000')));
  await assertFails(setDoc(doc(db('sam'), 'users/sam/partners/sam'), link('MINE0000')));
  await assertFails(setDoc(doc(db('eve'), 'users/sam/partners/pat'), link('MINE0000')));
});

test('invites cannot be listed or made in another name', async () => {
  await assertFails(getDocs(collection(db('eve'), 'invites')));
  await assertFails(setDoc(doc(db('eve'), 'invites/CODE1234'), { ownerUid: 'sam', ownerEmail: 'sam@example.com', createdAt: serverTimestamp() }));
});

test('a heartbeat cannot claim the server already reported it quiet', async () => {
  await assertFails(setDoc(doc(db('sam'), 'users/sam/devices/d1'), { ...device(), silent: true }));
  const { silent, ...unmarked } = device();
  await assertFails(setDoc(doc(db('sam'), 'users/sam/devices/d1'), unmarked));
});

test('removing a partner only marks the link, cuts access and cannot be undone', async () => {
  await linkPartner();
  await assertFails(deleteDoc(doc(db('sam'), 'users/sam/partners/pat')));
  await assertFails(updateDoc(doc(db('sam'), 'users/sam/partners/pat'), { email: 'x@example.com' }));
  await assertSucceeds(updateDoc(doc(db('sam'), 'users/sam/partners/pat'), { removedAt: serverTimestamp() }));
  await assertFails(getDocs(collection(db('pat'), 'users/sam/events')));
  await assertFails(updateDoc(doc(db('sam'), 'users/sam/partners/pat'), { removedAt: deleteField() }));
});

test('a partner can leave on their own', async () => {
  await linkPartner();
  await assertSucceeds(deleteDoc(doc(db('pat'), 'users/sam/partners/pat')));
});

test('push tokens are private to their owner', async () => {
  await assertSucceeds(setDoc(doc(db('pat'), 'users/pat/pushTokens/d1'), { token: 't', updatedAt: serverTimestamp() }));
  await assertFails(getDocs(collection(db('sam'), 'users/pat/pushTokens')));
  await assertFails(setDoc(doc(db('sam'), 'users/pat/pushTokens/d1'), { token: 'mine' }));
});

test('server-only collections are closed to clients', async () => {
  await assertFails(setDoc(doc(db('sam'), 'system/alerts'), { cursor: 'x' }));
  await assertFails(deleteDoc(doc(db('sam'), 'quiet/sam_d1')));
});

const request = () => ({ target: 'com.example.shop', kind: 'app', name: 'Shop', reason: 'private', requestedAt: serverTimestamp() });
const decision = (approved) => ({ approved, decidedBy: 'pat', decidedAt: serverTimestamp() });
const allowed = (uid) => doc(db(uid), 'users/sam/allowed/r1');
const held = () => ({ kind: 'detection', request: 'r1', word: 'cat', severity: 8, app: 'Shop', at: 1, createdAt: serverTimestamp() });
const heldDoc = (uid, id = 'h1') => doc(db(uid), `users/sam/held/${id}`);
const heldList = (uid) => getDocs(query(collection(db(uid), 'users/sam/held'), where('request', '==', 'r1')));

test('only a partner decides a request, once, and nobody can remove it', async () => {
  await assertFails(setDoc(allowed('sam'), { ...request(), approved: true }));
  await assertSucceeds(setDoc(allowed('sam'), request()));
  await assertFails(updateDoc(allowed('sam'), decision(true)));
  await assertFails(updateDoc(allowed('eve'), decision(true)));
  await assertFails(deleteDoc(allowed('sam')));
  await assertFails(setDoc(allowed('sam'), request()));
  await assertFails(updateDoc(allowed('sam'), { endedAt: serverTimestamp() }));
  await linkPartner();
  await assertSucceeds(getDoc(allowed('pat')));
  await assertFails(updateDoc(allowed('pat'), { ...decision(true), name: 'Something else' }));
  await assertSucceeds(updateDoc(allowed('pat'), decision(true)));
  await assertFails(updateDoc(allowed('pat'), decision(false)));
  await assertSucceeds(updateDoc(allowed('sam'), { endedAt: serverTimestamp() }));
  await assertFails(deleteDoc(allowed('pat')));
});

test('held matches stay hidden while waiting and cannot be erased; a decline shows them', async () => {
  await linkPartner();
  await assertFails(setDoc(heldDoc('sam'), held()));
  await assertSucceeds(setDoc(allowed('sam'), request()));
  await assertSucceeds(setDoc(heldDoc('sam'), held()));
  await assertFails(heldList('pat'));
  await assertFails(deleteDoc(heldDoc('sam')));
  await assertFails(updateDoc(heldDoc('sam'), { word: 'x' }));
  await assertSucceeds(updateDoc(allowed('pat'), decision(false)));
  await assertSucceeds(heldList('pat'));
  await assertFails(heldList('eve'));
  // A match saved offline that arrives after the decline is still kept.
  await assertSucceeds(setDoc(heldDoc('sam', 'h2'), held()));
});

test('approval keeps held matches hidden, also after the skip is ended', async () => {
  await linkPartner();
  await assertSucceeds(setDoc(allowed('sam'), request()));
  await assertSucceeds(setDoc(heldDoc('sam'), held()));
  await assertSucceeds(updateDoc(allowed('pat'), decision(true)));
  await assertFails(heldList('pat'));
  await assertFails(setDoc(heldDoc('sam', 'h2'), held()));
  await assertSucceeds(updateDoc(allowed('pat'), { endedAt: serverTimestamp() }));
  await assertFails(heldList('pat'));
});

test('the person can withdraw a waiting request, which shows what was held', async () => {
  await linkPartner();
  await assertSucceeds(setDoc(allowed('sam'), request()));
  await assertSucceeds(setDoc(heldDoc('sam'), held()));
  await assertFails(updateDoc(allowed('pat'), { withdrawnAt: serverTimestamp() }));
  await assertSucceeds(updateDoc(allowed('sam'), { withdrawnAt: serverTimestamp() }));
  await assertSucceeds(heldList('pat'));
  await assertFails(updateDoc(allowed('pat'), decision(true)));
});

test('a decided request cannot be withdrawn', async () => {
  await linkPartner();
  await assertSucceeds(setDoc(allowed('sam'), request()));
  await assertSucceeds(updateDoc(allowed('pat'), decision(true)));
  await assertFails(updateDoc(allowed('sam'), { withdrawnAt: serverTimestamp() }));
});

test('only the partner sets what notifies them', async () => {
  await linkPartner();
  const link = (uid) => doc(db(uid), 'users/sam/partners/pat');
  const alerts = { high: 0, medium: 1, low: 2, breaks: 0 };
  await assertFails(updateDoc(link('sam'), { alerts }));
  await assertFails(updateDoc(link('pat'), { alerts: { ...alerts, high: 3 } }));
  await assertFails(updateDoc(link('pat'), { alerts: { high: 0 } }));
  await assertFails(updateDoc(link('pat'), { alerts, code: 'x' }));
  await assertSucceeds(updateDoc(link('pat'), { alerts }));
  for (const preset of ['strict', 'balanced', 'relaxed', 'off']) await assertSucceeds(updateDoc(link('pat'), { preset }));
  await assertFails(updateDoc(link('pat'), { preset: 'loud' }));
  await assertFails(updateDoc(link('sam'), { preset: 'off' }));
  await assertFails(updateDoc(link('pat'), { preset: 'off', code: 'x' }));
});

test('word weights are set by partners; the person can only suggest', async () => {
  const word = (uid) => doc(db(uid), 'users/sam/words/kiss');
  const idea = (uid) => doc(db(uid), 'users/sam/suggestions/kiss');
  const weight = { severity: 0, by: 'pat', updatedAt: serverTimestamp() };
  await linkPartner();
  await assertFails(setDoc(word('sam'), { ...weight, by: 'sam' }));
  await assertFails(setDoc(word('eve'), { ...weight, by: 'eve' }));
  await assertFails(setDoc(word('pat'), { ...weight, severity: 11 }));
  await assertSucceeds(setDoc(word('pat'), weight));
  await assertSucceeds(getDoc(word('sam')));
  await assertFails(deleteDoc(word('sam')));
  await assertSucceeds(setDoc(idea('sam'), { severity: 0, reason: 'films', createdAt: serverTimestamp() }));
  await assertFails(setDoc(idea('pat'), { severity: 0, reason: '', createdAt: serverTimestamp() }));
  await assertSucceeds(getDoc(idea('pat')));
  await assertSucceeds(deleteDoc(idea('pat')));
});

test('a partner can mark a flag as fine but change nothing else', async () => {
  await linkPartner();
  const flag = (uid) => doc(db(uid), 'users/sam/events/e1');
  await assertSucceeds(setDoc(flag('sam'), { kind: 'detection', word: 'cat', severity: 8, createdAt: serverTimestamp() }));
  await assertFails(updateDoc(flag('sam'), { fineAt: serverTimestamp(), fineBy: 'sam' }));
  await assertFails(updateDoc(flag('pat'), { severity: 1 }));
  await assertFails(updateDoc(flag('pat'), { fineAt: serverTimestamp(), fineBy: 'someone' }));
  await assertSucceeds(updateDoc(flag('pat'), { fineAt: serverTimestamp(), fineBy: 'pat' }));
});

const answer = (right) => ({ right, at: serverTimestamp() });

test('a partner says a flag was right or wrong, changes it and clears it', async () => {
  await linkPartner();
  const flag = (uid) => doc(db(uid), 'users/sam/events/e1');
  await assertSucceeds(setDoc(flag('sam'), event()));
  await assertSucceeds(updateDoc(flag('pat'), { 'labels.pat': answer(true) }));
  await assertSucceeds(updateDoc(flag('pat'), { 'labels.pat': answer(false) }));
  await assertSucceeds(getDoc(flag('sam')));
  await assertSucceeds(updateDoc(flag('pat'), { 'labels.pat': deleteField() }));
  // Marking a flag fine still works once it has been answered.
  await assertSucceeds(updateDoc(flag('pat'), { 'labels.pat': answer(true) }));
  await assertSucceeds(updateDoc(flag('pat'), { fineAt: serverTimestamp(), fineBy: 'pat' }));
});

test('an answer is a yes or no and a server time, on a flag, with nothing else', async () => {
  await linkPartner();
  const flag = (uid) => doc(db(uid), 'users/sam/events/e1');
  await assertSucceeds(setDoc(flag('sam'), event()));
  await assertFails(updateDoc(flag('pat'), { 'labels.pat': answer('yes') }));
  await assertFails(updateDoc(flag('pat'), { 'labels.pat': { right: true } }));
  await assertFails(updateDoc(flag('pat'), { 'labels.pat': { right: true, at: Timestamp.fromMillis(0) } }));
  await assertFails(updateDoc(flag('pat'), { 'labels.pat': { ...answer(true), note: 'text' } }));
  await assertFails(updateDoc(flag('pat'), { 'labels.pat': true }));
  await assertFails(updateDoc(flag('pat'), { labels: 'right' }));
  await assertFails(updateDoc(flag('pat'), { 'labels.pat': answer(true), severity: 1 }));
  await seed((s) => setDoc(doc(s, 'users/sam/events/s1'), { kind: 'status', status: 'help' }));
  await assertFails(updateDoc(doc(db('pat'), 'users/sam/events/s1'), { 'labels.pat': answer(true) }));
});

test('nobody else can give, change or clear a partner’s answer', async () => {
  await linkPartner();
  await seed((s) => setDoc(doc(s, 'users/sam/partners/lee'), { email: 'lee@example.com' }));
  const flag = (uid) => doc(db(uid), 'users/sam/events/e1');
  await assertSucceeds(setDoc(flag('sam'), event()));
  // The monitored person: not as their own, not as the partner's, not by recording it with the flag.
  await assertFails(updateDoc(flag('sam'), { 'labels.sam': answer(true) }));
  await assertFails(updateDoc(flag('sam'), { 'labels.pat': answer(true) }));
  await assertFails(setDoc(doc(db('sam'), 'users/sam/events/e2'), { ...event(), labels: { pat: answer(true) } }));
  await assertSucceeds(updateDoc(flag('pat'), { 'labels.pat': answer(false) }));
  await assertFails(updateDoc(flag('sam'), { 'labels.pat': answer(true) }));
  await assertFails(updateDoc(flag('sam'), { 'labels.pat': deleteField() }));
  await assertFails(updateDoc(flag('sam'), { labels: deleteField() }));
  await assertFails(deleteDoc(flag('sam')));
  await assertFails(setDoc(flag('sam'), event()));
  // Another partner has their own answer only.
  await assertFails(updateDoc(flag('lee'), { 'labels.pat': answer(true) }));
  await assertFails(updateDoc(flag('lee'), { labels: { lee: answer(true) } }));
  await assertFails(updateDoc(flag('lee'), { labels: deleteField() }));
  await assertSucceeds(updateDoc(flag('lee'), { 'labels.lee': answer(true) }));
  await assertFails(updateDoc(flag('eve'), { 'labels.eve': answer(true) }));
  // A removed partner loses this with everything else.
  await assertSucceeds(updateDoc(doc(db('sam'), 'users/sam/partners/pat'), { removedAt: serverTimestamp() }));
  await assertFails(updateDoc(flag('pat'), { 'labels.pat': answer(true) }));
  await assertFails(getDoc(flag('pat')));
});

test('a held flag can be answered only once it is shown', async () => {
  await linkPartner();
  await assertSucceeds(setDoc(allowed('sam'), request()));
  await assertFails(setDoc(heldDoc('sam'), { ...held(), labels: { pat: answer(true) } }));
  await assertSucceeds(setDoc(heldDoc('sam'), held()));
  await assertFails(updateDoc(heldDoc('pat'), { 'labels.pat': answer(true) }));
  await assertSucceeds(updateDoc(allowed('pat'), decision(false)));
  await assertSucceeds(updateDoc(heldDoc('pat'), { 'labels.pat': answer(true) }));
  await assertFails(updateDoc(heldDoc('sam'), { 'labels.pat': deleteField() }));
});

test('partners mark when they looked and read the counts; plans are out of reach', async () => {
  await linkPartner();
  const link = (uid) => doc(db(uid), 'users/sam/partners/pat');
  await assertFails(updateDoc(link('sam'), { seenAt: serverTimestamp() }));
  await assertFails(updateDoc(link('pat'), { seenAt: Timestamp.fromMillis(0) }));
  await assertSucceeds(updateDoc(link('pat'), { seenAt: serverTimestamp() }));
  await assertSucceeds(getDoc(doc(db('pat'), 'users/sam/stats/2026-01-01')));
  await assertFails(getDoc(doc(db('sam'), 'users/sam/stats/2026-01-01')));
  await assertFails(setDoc(doc(db('sam'), 'users/sam/stats/2026-01-01'), { high: 0 }));
  await assertFails(setDoc(doc(db('sam'), 'plans/sam'), { keepHistory: true }));
});

test('only a partner can remove a device, and a check-in brings it back', async () => {
  const at = () => doc(db('sam'), 'users/sam/devices/d1');
  const removal = (by) => ({ removedAt: serverTimestamp(), removedBy: by, silent: true });
  await linkPartner();
  await assertSucceeds(setDoc(at(), device()));
  await assertFails(updateDoc(at(), removal('sam')));
  await assertFails(updateDoc(doc(db('eve'), 'users/sam/devices/d1'), removal('eve')));
  await assertFails(updateDoc(doc(db('pat'), 'users/sam/devices/d1'), { ...removal('pat'), name: 'x' }));
  await assertSucceeds(updateDoc(doc(db('pat'), 'users/sam/devices/d1'), removal('pat')));
  // A check-in that leaves the mark in place is refused; one that replaces the entry clears it.
  await assertFails(setDoc(at(), device(), { merge: true }));
  await assertSucceeds(setDoc(at(), device()));
});

test('only a partner sets how sensitive picture checking is', async () => {
  const setting = (uid) => doc(db(uid), 'users/sam/settings/pictures');
  const value = (by) => ({ level: 'low', by, updatedAt: serverTimestamp() });
  await linkPartner();
  await assertFails(setDoc(setting('sam'), value('sam')));
  await assertFails(setDoc(setting('eve'), value('eve')));
  await assertFails(setDoc(setting('pat'), { ...value('pat'), level: 'off' }));
  await assertSucceeds(setDoc(setting('pat'), value('pat')));
  await assertSucceeds(setDoc(setting('pat'), { ...value('pat'), level: 'medium' }));
  await assertSucceeds(getDoc(setting('sam')));
  await assertFails(deleteDoc(setting('sam')));
});
