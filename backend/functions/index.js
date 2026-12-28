'use strict';
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { getAuth } = require('firebase-admin/auth');
const { onDocumentCreated, onDocumentDeleted } = require('firebase-functions/v2/firestore');
const { onSchedule } = require('firebase-functions/v2/scheduler');
const { onCall, HttpsError } = require('firebase-functions/v2/https');
const { statusAlert } = require('./alerts');
const { notifyPartners, personName } = require('./notify');
const { sweep } = require('./sweep');

initializeApp();
const db = getFirestore();

exports.onStatusEvent = onDocumentCreated('users/{uid}/events/{eventId}', async ({ data, params }) => {
  const event = data.data();
  const user = db.doc(`users/${params.uid}`);
  const device = (await user.collection('devices').doc(String(event.deviceId)).get()).data();
  const message = statusAlert(event, await personName(user), device?.name || 'a device');
  if (message) await notifyPartners(db, user, message);
});

exports.onPartnerRemoved = onDocumentDeleted('users/{uid}/partners/{partnerUid}', async ({ data, params }) => {
  const to = data.data().email;
  if (!to) return;
  const person = await personName(db.doc(`users/${params.uid}`));
  await db.collection('mail').add({
    to,
    message: {
      subject: `StayAccountable: you are no longer ${person}'s partner`,
      text: `The partner link with ${person} was removed. You will not get further alerts.`,
    },
  });
});

exports.checkSilence = onSchedule('every 15 minutes', () => sweep(db, Date.now()));

// Clients cannot delete events, so account deletion goes through here and partners are told first.
exports.deleteAccount = onCall(async ({ auth }) => {
  if (!auth) throw new HttpsError('unauthenticated', 'Sign in first.');
  const user = db.doc(`users/${auth.uid}`);
  const person = await personName(user);
  await notifyPartners(db, user, {
    subject: `StayAccountable: ${person} deleted their account`,
    text: `${person} deleted their StayAccountable account. Monitoring has ended.`,
  });
  const partners = await user.collection('partners').get();
  await Promise.all(partners.docs.map((p) => p.ref.delete()));
  await db.recursiveDelete(user);
  await getAuth().deleteUser(auth.uid);
});
