const { test, before, after, beforeEach } = require('node:test');
const fs = require('node:fs');
const path = require('node:path');
const { initializeTestEnvironment, assertSucceeds, assertFails } = require('@firebase/rules-unit-testing');
const { doc, getDoc, getDocs, setDoc, updateDoc, deleteDoc, collection, serverTimestamp, Timestamp } = require('firebase/firestore');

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
const device = () => ({ name: 'Phone', platform: 'android', state: 'ok', lastSeen: serverTimestamp() });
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

test('server-only collections are closed to clients', async () => {
  await assertFails(setDoc(doc(db('sam'), 'mail/m1'), { to: 'x@example.com' }));
  await assertFails(getDocs(collection(db('sam'), 'users/sam/serverState')));
});
