// Signs in for the Windows app and hands Google's token back to it on this computer, never anywhere else.
import { initializeApp } from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-app.js';
import {
  initializeAuth, connectAuthEmulator, inMemoryPersistence, browserPopupRedirectResolver, signInWithPopup, GoogleAuthProvider, signOut,
} from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-auth.js';

const asked = new URLSearchParams(location.search);
const port = asked.get('port') ?? '';
const state = asked.get('state') ?? '';
const say = (text) => { document.getElementById('message').textContent = text; };
const go = document.getElementById('go');

if (!/^\d{2,5}$/.test(port) || !state) {
  go.hidden = true;
  say('Start from the StayAccountable app on your computer.');
} else {
  const app = initializeApp(await (await fetch('/__/firebase/init.json')).json());
  // Kept in memory, so this never changes who is signed in to the partner site in this browser.
  const auth = initializeAuth(app, { persistence: inMemoryPersistence, popupRedirectResolver: browserPopupRedirectResolver });
  if (location.hostname === 'localhost') connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });

  const hand = (credential) => {
    const form = document.getElementById('back');
    form.action = `http://localhost:${Number(port)}/`;
    form.elements.state.value = state;
    form.elements.token.value = credential.idToken;
    form.submit();
  };
  go.addEventListener('click', async () => {
    try {
      const result = await signInWithPopup(auth, new GoogleAuthProvider());
      const credential = GoogleAuthProvider.credentialFromResult(result);
      await signOut(auth);
      hand(credential);
    } catch (error) {
      // The app asks for the password and joins the two accounts itself.
      const credential = error.code === 'auth/account-exists-with-different-credential' && GoogleAuthProvider.credentialFromError(error);
      if (credential) hand(credential);
      else say(`That did not work: ${error.message}`);
    }
  });
}
