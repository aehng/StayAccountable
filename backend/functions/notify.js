'use strict';

async function personName(user) {
  const data = (await user.get()).data();
  return data?.name || data?.email || 'your partner';
}

/** Queues one email per partner in `mail`, the format of Firebase's Trigger Email extension. */
async function notifyPartners(db, user, message) {
  const partners = await user.collection('partners').get();
  await Promise.all(partners.docs
    .map((partner) => partner.data().email)
    .filter(Boolean)
    .map((to) => db.collection('mail').add({ to, message })));
}

module.exports = { notifyPartners, personName };
