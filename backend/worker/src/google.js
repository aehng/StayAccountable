// Signs in as the Firebase service account without the Admin SDK, which does not run on Workers.
const TOKEN_URL = 'https://oauth2.googleapis.com/token';
const SCOPES = ['datastore', 'firebase.messaging', 'identitytoolkit']
  .map((scope) => `https://www.googleapis.com/auth/${scope}`).join(' ');

// Kept between runs while the Worker instance stays warm.
let cached;

const base64url = (bytes) => btoa(String.fromCharCode(...new Uint8Array(bytes)))
  .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const encode = (value) => base64url(new TextEncoder().encode(JSON.stringify(value)));

async function signingKey(pem) {
  const der = Uint8Array.from(atob(pem.replace(/-----[^-]+-----|\s/g, '')), (c) => c.charCodeAt(0));
  return crypto.subtle.importKey('pkcs8', der, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
}

export async function accessToken(env, fetcher) {
  // The emulators accept "owner" as an administrator.
  if (!env.FIREBASE_SERVICE_ACCOUNT) return 'owner';
  const account = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT);
  const now = Math.floor(Date.now() / 1000);
  if (cached?.email === account.client_email && cached.expires > now + 60) return cached.token;

  const unsigned = `${encode({ alg: 'RS256', typ: 'JWT' })}.${encode({
    iss: account.client_email, scope: SCOPES, aud: TOKEN_URL, iat: now, exp: now + 3600,
  })}`;
  const signature = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', await signingKey(account.private_key),
    new TextEncoder().encode(unsigned));
  const response = await fetcher(TOKEN_URL, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: `${unsigned}.${base64url(signature)}`,
    }).toString(),
  });
  if (!response.ok) throw new Error(`Google refused the service account: ${response.status}`);
  const { access_token: token, expires_in: lifetime } = await response.json();
  cached = { email: account.client_email, token, expires: now + lifetime };
  return token;
}
