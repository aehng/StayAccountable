// Emulator helper: act as the test partner.  node test/partner.js <invite code> | show
const { initializeApp } = require('firebase/app');
const { getAuth, connectAuthEmulator, createUserWithEmailAndPassword, signInWithEmailAndPassword } = require('firebase/auth');
const fs = require('firebase/firestore');

const app = initializeApp({ projectId: process.env.PROJECT || 'stayaccountable-4830c', apiKey: 'emulator' });
const auth = getAuth(app);
connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
const db = fs.getFirestore(app);
fs.connectFirestoreEmulator(db, '127.0.0.1', 8080);
const EMAIL = 'pat@example.test';
const PASSWORD = 'emulator-only-pass';

(async () => {
  const { user } = await createUserWithEmailAndPassword(auth, EMAIL, PASSWORD)
    .catch(() => signInWithEmailAndPassword(auth, EMAIL, PASSWORD));
  const arg = process.argv[2];
  if (arg !== 'show') {
    const invite = (await fs.getDoc(fs.doc(db, 'invites', arg))).data();
    await fs.setDoc(fs.doc(db, 'users', invite.ownerUid, 'partners', user.uid), { email: EMAIL, code: arg, createdAt: fs.serverTimestamp() });
    await fs.setDoc(fs.doc(db, 'users', user.uid, 'watching', invite.ownerUid), { email: invite.ownerEmail });
    console.log('linked to', invite.ownerEmail);
  }
  for (const watched of (await fs.getDocs(fs.collection(db, 'users', user.uid, 'watching'))).docs) {
    for (const d of (await fs.getDocs(fs.collection(db, 'users', watched.id, 'devices'))).docs) {
      console.log('device', d.data().name, d.data().state);
    }
    const events = await fs.getDocs(fs.query(fs.collection(db, 'users', watched.id, 'events'), fs.orderBy('at')));
    for (const e of events.docs) {
      const { kind, status, word, app: where } = e.data();
      console.log('event', kind, status ?? `${word} in ${where}`);
    }
  }
  // The admin view of queued emails (the emulator accepts "owner" as an admin token).
  const mail = await (await fetch(`http://127.0.0.1:8080/v1/projects/${app.options.projectId}/databases/(default)/documents/mail`,
    { headers: { Authorization: 'Bearer owner' } })).json();
  for (const m of mail.documents ?? []) console.log('mail', m.fields.to.stringValue, '|', m.fields.message.mapValue.fields.subject.stringValue);
  process.exit(0);
})().catch((e) => { console.error(e.message); process.exit(1); });
