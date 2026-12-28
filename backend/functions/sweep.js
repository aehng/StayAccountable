'use strict';
const { silenceAction } = require('./alerts');
const { notifyPartners, personName } = require('./notify');

/** Alerts partners about devices that stopped checking in, and about ones that came back. */
async function sweep(db, now) {
  const devices = await db.collectionGroup('devices').get();
  for (const snapshot of devices.docs) {
    const user = snapshot.ref.parent.parent;
    const data = snapshot.data();
    const lastSeen = data.lastSeen?.toMillis();
    if (lastSeen === undefined) continue;

    const stateRef = user.collection('serverState').doc(snapshot.id);
    const state = (await stateRef.get()).data();
    const action = silenceAction({ lastSeen, state: data.state }, state, now);
    if (!action) continue;

    const person = await personName(user);
    const name = data.name || 'a device';
    if (action === 'silent') {
      const since = new Date(lastSeen).toISOString();
      await notifyPartners(db, user, {
        subject: `StayAccountable: no check-in from ${person}`,
        text: `${name} has not checked in since ${since}. It may be off or offline, or the app may have been removed or stopped.`,
      });
      await stateRef.set({ alertedLastSeen: lastSeen });
    } else {
      await notifyPartners(db, user, {
        subject: `StayAccountable: ${person} is checking in again`,
        text: `${name} is checking in again.`,
      });
      await stateRef.delete();
    }
  }
}

module.exports = { sweep };
