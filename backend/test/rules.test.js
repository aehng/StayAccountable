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
