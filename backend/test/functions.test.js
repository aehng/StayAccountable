// Runs inside `firebase emulators:exec` with auth, firestore and functions.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const from = (name) => require(require.resolve(name, { paths: [path.join(__dirname, '..', 'functions')] }));
const { initializeApp } = from('firebase-admin/app');
const { getFirestore, Timestamp } = from('firebase-admin/firestore');
const { sweep } = require('../functions/sweep');

initializeApp({ projectId: process.env.GCLOUD_PROJECT });
const db = getFirestore();
const H = 3600e3;

const mailTo = async (to) => (await db.collection('mail').where('to', '==', to).get()).docs.map((d) => d.data().message.subject);
async function waitFor(check) {
  for (let i = 0; i < 60; i++) {
    const value = await check();
    if (value) return value;
    await new Promise((r) => setTimeout(r, 500));
  }
  throw new Error('timed out');
}

async function person(uid) {
  await db.doc(`users/${uid}`).set({ name: uid });
  await db.doc(`users/${uid}/partners/p`).set({ email: `${uid}-partner@example.com` });
}

test('a status event emails the partner', async () => {
  await person('ana');
  await db.doc('users/ana/devices/d1').set({ name: 'Phone', lastSeen: Timestamp.now(), state: 'ok' });
  await db.collection('users/ana/events').add({ kind: 'status', status: 'paused', deviceId: 'd1' });
  const subjects = await waitFor(async () => { const s = await mailTo('ana-partner@example.com'); return s.length && s; });
  assert.deepEqual(subjects, ['StayAccountable: ana paused monitoring']);
});

test('silence is emailed once, and the return once', async () => {
  await person('bo');
  const now = Date.now();
  const device = db.doc('users/bo/devices/d1');
  await device.set({ name: 'Laptop', lastSeen: Timestamp.fromMillis(now - 5 * H), state: 'ok' });
  await sweep(db, now);
  await sweep(db, now);
  await device.set({ name: 'Laptop', lastSeen: Timestamp.fromMillis(now), state: 'ok' });
  await sweep(db, now);
  await sweep(db, now);
  assert.deepEqual((await mailTo('bo-partner@example.com')).sort(), [
    'StayAccountable: bo is checking in again',
    'StayAccountable: no check-in from bo',
  ]);
});
