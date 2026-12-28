import { initializeApp } from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-app.js';
import {
  getAuth, onAuthStateChanged, signInWithEmailAndPassword, signInWithPopup, GoogleAuthProvider, signOut,
} from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-auth.js';
import {
  getFirestore, doc, collection, getDoc, setDoc, deleteDoc, onSnapshot, serverTimestamp,
} from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-firestore.js';
import { getMessaging, getToken, isSupported } from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-messaging.js';
import { installGuide } from './install.js';

const $ = (id) => document.getElementById(id);
const say = (text) => { $('message').textContent = text; };
const failed = (error) => say(`That did not work: ${error.message}`);

const guide = installGuide({
  userAgent: navigator.userAgent,
  touchPoints: navigator.maxTouchPoints,
  standalone: matchMedia('(display-mode: standalone)').matches || navigator.standalone === true,
});
if (guide) {
  $('install').hidden = false;
  $('install').querySelector('p').textContent = guide.why;
  for (const step of guide.steps) $('install').querySelector('ol').append(Object.assign(document.createElement('li'), { textContent: step }));
}

// Hosting serves the project's settings here, so none are kept in the repository.
const app = initializeApp(await (await fetch('/__/firebase/init.json')).json());
const auth = getAuth(app);
const db = getFirestore(app);
const worker = 'serviceWorker' in navigator ? navigator.serviceWorker.register('/sw.js') : null;

function deviceId() {
  let id = localStorage.getItem('device');
  if (!id) localStorage.setItem('device', id = `web-${crypto.randomUUID()}`);
  return id;
}
const myToken = () => doc(db, 'users', auth.currentUser.uid, 'pushTokens', deviceId());

async function registerPush() {
  if (!(await isSupported()) || !worker) {
    return say('This browser cannot receive notifications here. On iPhone, add the site to your home screen first.');
  }
  if ((await Notification.requestPermission()) !== 'granted') return say('Notifications are blocked for this site.');
  const token = await getToken(getMessaging(app), { serviceWorkerRegistration: await worker });
  await setDoc(myToken(), { token, updatedAt: serverTimestamp() });
  say('Notifications are on.');
}

let stopPeople = null;
onAuthStateChanged(auth, async (user) => {
  $('signin').hidden = !!user;
  $('home').hidden = !user;
  stopPeople?.();
  if (!user) return;
  $('who').textContent = `Signed in as ${user.email}`;
  const profile = { email: user.email, name: user.displayName || user.email };
  await setDoc(doc(db, 'users', user.uid), profile, { merge: true }).catch(failed);
  stopPeople = onSnapshot(collection(db, 'users', user.uid, 'watching'), (people) => {
    $('people').replaceChildren(...people.docs.map((p) => Object.assign(document.createElement('li'), { textContent: p.data().email })));
  }, failed);
  if (globalThis.Notification?.permission === 'granted') registerPush().catch(failed);
});

$('signin').addEventListener('submit', (event) => {
  event.preventDefault();
  signInWithEmailAndPassword(auth, $('email').value.trim(), $('password').value).catch(failed);
});
$('google').addEventListener('click', () => signInWithPopup(auth, new GoogleAuthProvider()).catch(failed));
$('notify').addEventListener('click', () => registerPush().catch(failed));
$('signout').addEventListener('click', async () => {
  await deleteDoc(myToken()).catch(() => {});
  await signOut(auth);
});
$('link').addEventListener('click', async () => {
  const code = $('code').value.trim().toUpperCase();
  const me = auth.currentUser;
  try {
    const invite = (await getDoc(doc(db, 'invites', code))).data();
    if (!invite) return say('That code does not exist.');
    if (invite.ownerUid === me.uid) return say('That is your own code. Your partner needs to enter it.');
    await setDoc(doc(db, 'users', invite.ownerUid, 'partners', me.uid), { email: me.email, code, createdAt: serverTimestamp() });
    await setDoc(doc(db, 'users', me.uid, 'watching', invite.ownerUid), { email: invite.ownerEmail });
    say(`Linked to ${invite.ownerEmail}.`);
  } catch (error) {
    failed(error);
  }
});
