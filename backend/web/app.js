import { initializeApp } from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-app.js';
import {
  getAuth, connectAuthEmulator, onAuthStateChanged, signInWithEmailAndPassword, createUserWithEmailAndPassword,
  signInWithPopup, GoogleAuthProvider, signOut,
} from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-auth.js';
import {
  getFirestore, connectFirestoreEmulator, doc, collection, query, where, orderBy, limit, getDoc, setDoc, updateDoc,
  deleteDoc, onSnapshot, serverTimestamp, runTransaction,
} from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-firestore.js';
import { getMessaging, getToken, isSupported } from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-messaging.js';
import { installGuide } from './install.js';
import { appTotals, breaks, week } from './timeline.js';
import { PRESETS, VISITS, arithmetic, context as contextName, presetOf, roles, rule, why } from './formula.js';
import { BUTTON, CARD, FIELD, PICTURE, PLAIN, sketchOf, spotOf } from './sketch.js';

// The word for a stretch without monitoring. Kept in one place: it has been changed before.
const MISSING = 'Missing';
const ALERT_DEFAULTS = { high: 0, medium: 1, low: 2, breaks: 0 };
const LEVELS = ['Off', 'Low', 'Medium', 'High'];
const LEVEL_SEVERITY = [0, 2, 5, 9];

const $ = (id) => document.getElementById(id);
const say = (text) => {
  $('message').textContent = text;
  clearTimeout(say.timer);
  say.timer = setTimeout(() => { $('message').textContent = ''; }, 6000);
};
const failed = (error) => say(`That did not work: ${error.message}`);
const attempt = (promise) => promise.catch(failed);

/** An element. Text is only ever set as text, so nothing from a record can become markup. */
function h(tag, props = {}, ...children) {
  const element = document.createElement(tag);
  for (const [name, value] of Object.entries(props)) {
    if (name.startsWith('on')) element.addEventListener(name.slice(2), value);
    else if (name === 'style') element.style.cssText = value;
    else if (value !== false && value != null) element.setAttribute(name, value);
  }
  element.append(...children.flat().filter((child) => child != null && child !== false));
  return element;
}
const muted = (text) => h('p', { class: 'muted' }, text);
const card = (...children) => h('div', { class: 'card' }, ...children);
const button = (label, onclick, kind = '') => h('button', { type: 'button', class: `button ${kind}`, onclick }, label);
const row = (title, sub, { tag, onclick, key } = {}) => h(
  onclick ? 'button' : 'div',
  { class: 'row', type: onclick && 'button', onclick, 'data-key': key },
  tag && h('span', { class: `tag ${tag[0]}` }, tag[1]),
  h('span', { class: 'words' }, h('b', {}, title), sub ? h('span', { class: 'muted' }, sub) : null),
  onclick && h('span', { class: 'muted' }, '›'),
);
const choices = (labels, selected, pick) => h('div', { class: 'choices' },
  labels.map((label, i) => h('button', { type: 'button', 'aria-pressed': String(i === selected), onclick: () => pick(i) }, label)));
const input = (props) => h('input', props);
const what = (e) => (e.context === 'picture' ? 'picture' : e.picture ? 'words and picture' : e.items?.length > 1 ? 'words' : 'word');
const times = (i) => (i.count > 1 && i.word !== 'picture' ? ` ×${i.count}` : '');
const severityTag = (severity) => (severity >= 8 ? ['high', 'High'] : severity >= 5 ? ['medium', 'Medium'] : ['low', 'Low']);
const level = (severity) => (severity <= 0 ? 0 : severity < 5 ? 1 : severity < 8 ? 2 : 3);

const clock = (at) => new Date(at).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
const midnight = (at) => new Date(at).setHours(0, 0, 0, 0);
function dayName(at) {
  const days = Math.round((midnight(Date.now()) - midnight(at)) / 86400000);
  if (days <= 0) return 'Today';
  if (days === 1) return 'Yesterday';
  return new Date(at).toLocaleDateString([], days < 7 ? { weekday: 'long' } : { month: 'short', day: 'numeric' });
}
function duration(ms) {
  const minutes = Math.max(1, Math.floor(ms / 60000));
  if (minutes < 60) return `${minutes} min`;
  return minutes < 48 * 60 ? `${Math.floor(minutes / 60)} h ${minutes % 60} min` : `${Math.floor(minutes / 1440)} days`;
}
const ago = (at) => (Date.now() - at < 60000 ? 'just now' : `${duration(Date.now() - at)} ago`);
const personName = (email = '', name = '') => (name && !name.includes('@') ? name
  : email.split('@')[0].replace(/^./, (c) => c.toUpperCase()));
const statusLabel = (status) => ({
  monitoring: 'Monitoring is on', ok: 'Monitoring is on', paused: 'Monitoring was paused', access_lost: 'Screen access was turned off',
  service_stopped: 'Monitoring service stopped', notifications_off: 'Notifications were turned off', signed_out: 'Signed out',
  shut_down: 'Off or asleep', force_stopped: 'App was force-stopped', interrupted: 'Monitoring was interrupted',
  phone_off: 'Phone was off', reinstalled: 'App was reinstalled', no_check_in: 'Stopped checking in',
  checking_in: 'Stopped checking in, then came back', watch_only: 'Monitoring was turned off', help: 'Asked for help',
}[status] ?? status);
const requestState = (r) => {
  if (r.withdrawnAt) return 'Withdrawn: screen is read. Held words are in the record.';
  if (r.approved === undefined) return 'Waiting for you. Anything found there is held back until you answer.';
  if (r.approved === false) return 'Declined: screen is read. Held words are in the record.';
  return r.endedAt ? 'Approval ended: screen is read.' : 'Approved: screen not read. Held words deleted.';
};
const waiting = (r) => r.approved === undefined && !r.withdrawnAt;

// Hosting serves the project's settings here, so none are kept in the repository.
const app = initializeApp(await (await fetch('/__/firebase/init.json')).json());
const auth = getAuth(app);
const db = getFirestore(app);
// For checking screens against local emulators with made-up accounts.
if (location.hostname === 'localhost' && new URLSearchParams(location.search).has('emulator')) {
  connectAuthEmulator(auth, 'http://127.0.0.1:9199', { disableWarnings: true });
  connectFirestoreEmulator(db, '127.0.0.1', 8180);
}
const worker = 'serviceWorker' in navigator ? navigator.serviceWorker.register('/sw.js') : null;
const defaultWords = fetch('/words.csv').then((r) => r.text()).then((csv) => new Map(csv.split('\n').slice(1)
  .map((line) => line.trim().split(',')).filter((parts) => parts.length === 2).map(([word, n]) => [word.trim().toLowerCase(), Number(n)])));
let baseWords = new Map();
defaultWords.then((words) => { baseWords = words; render(); }).catch(failed);

const guide = () => installGuide({
  userAgent: navigator.userAgent,
  touchPoints: navigator.maxTouchPoints,
  standalone: matchMedia('(display-mode: standalone)').matches || navigator.standalone === true,
});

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
  say('Alerts are on.');
  render();
}

// What the screens show. Live queries fill it and every change redraws.
const state = { people: new Map(), myPhone: '', filter: 0, wordsOf: null, find: '', revealed: null, creating: false };
let stops = [];

function watchPerson(uid, email) {
  const data = { uid, email, events: [], held: new Map(), devices: [], allDevices: [], allowed: [], usage: [], words: new Map(), suggestions: [], preset: 'balanced', pictureLevel: 'high', name: '', phone: '', alerts: ALERT_DEFAULTS, stops: [] };
  const listen = (ref, apply) => data.stops.push(onSnapshot(ref, (snapshot) => { apply(snapshot); render(); }, failed));
  const at = (name) => collection(db, 'users', uid, name);
  const docs = (snapshot) => snapshot.docs.map((d) => ({ id: d.id, ...d.data({ serverTimestamps: 'estimate' }) }));
  listen(doc(db, 'users', uid), (s) => { data.name = s.data()?.name ?? ''; data.phone = s.data()?.phone ?? ''; });
  listen(query(at('events'), orderBy('at', 'desc'), limit(200)), (s) => { data.events = docs(s); });
  listen(at('devices'), (s) => { data.allDevices = docs(s).map((d) => ({ ...d, lastSeen: d.lastSeen?.toMillis() ?? 0, removedAt: d.removedAt?.toMillis() })); data.devices = data.allDevices.filter((d) => !d.removedAt); });
  // From an hour before midnight: a stretch crossing it is at most 10 minutes long.
  listen(query(at('usage'), where('from', '>=', midnight(Date.now()) - 3600000)), (s) => { data.usage = docs(s); });
  listen(at('words'), (s) => { data.words = new Map(docs(s).map((d) => [d.id, d.severity])); });
  listen(at('suggestions'), (s) => { data.suggestions = docs(s); });
  listen(doc(db, 'users', uid, 'settings', 'pictures'), (s) => { data.pictureLevel = PICTURE_LEVELS.some(([key]) => key === s.data()?.level) ? s.data().level : 'high'; });
  listen(doc(db, 'users', uid, 'partners', auth.currentUser.uid), (s) => { data.alerts = { ...ALERT_DEFAULTS, ...s.data()?.alerts }; data.preset = presetOf(s.data()); });
  listen(at('allowed'), (s) => {
    data.allowed = docs(s);
    for (const request of data.allowed) {
      if ((request.approved === false || request.withdrawnAt) && !data.held.has(request.id)) {
        data.held.set(request.id, []);
        listen(query(at('held'), where('request', '==', request.id)), (held) => {
          data.held.set(request.id, docs(held).map((e) => ({ ...e, held: true })));
        });
      }
    }
  });
  return data;
}

/** The record, plus whatever was held under requests since declined or withdrawn. Newest first. */
const record = (data) => [...data.events, ...[...data.held.values()].flat()].sort((a, b) => b.at - a.at);
const moments = (data) => [
  ...record(data).map((e) => ({
    id: e.id, at: e.at, severity: e.kind === 'detection' ? e.severity : null, status: e.status ?? '', from: e.from, device: e.deviceId,
  })),
  // Removing a device ends the spell it left open.
  ...data.allDevices.filter((d) => d.removedAt).map((d) => ({ id: `removed-${d.id}`, at: d.removedAt, status: 'removed', device: d.id })),
];
const missingNow = (data) => breaks(moments(data)).findLast((gap) => gap.end == null);
const nameOf = (data) => personName(data.email, data.name);
// Which device something came from, when there is more than one to tell apart.
const deviceName = (data, id) => (data.allDevices.length > 1 ? data.allDevices.find((d) => d.id === id)?.name : undefined);
const onDevice = (data, id) => (deviceName(data, id) ? ` on ${deviceName(data, id)}` : '');

/** Notes that this partner looked, at most once a day. The record's 14 days start from it. */
function markSeen(uid) {
  const key = `seen-${uid}`;
  if (Date.now() - Number(localStorage.getItem(key) ?? 0) < 86400000) return;
  localStorage.setItem(key, String(Date.now()));
  updateDoc(doc(db, 'users', uid, 'partners', auth.currentUser.uid), { seenAt: serverTimestamp() })
    .catch(() => localStorage.removeItem(key));
}

// Screens

function signInScreen() {
  const email = input({ type: 'email', id: 'email', placeholder: 'Email', autocomplete: 'username', required: 'required' });
  const password = input({ type: 'password', id: 'password', placeholder: 'Password (6 or more characters)', autocomplete: 'current-password', required: 'required' });
  const form = h('form', {
    class: 'card',
    onsubmit: (event) => {
      event.preventDefault();
      const enter = state.creating ? createUserWithEmailAndPassword : signInWithEmailAndPassword;
      attempt(enter(auth, email.value.trim(), password.value));
    },
  }, email, password, h('button', { class: 'button' }, state.creating ? 'Create account' : 'Sign in'));
  return [
    h('h1', {}, 'StayAccountable'),
    muted('Everything a partner can do, on any computer or phone, iPhone included. Nothing on this device is monitored.'),
    button('Sign in with Google', () => attempt(signInWithPopup(auth, new GoogleAuthProvider())), 'outlined'),
    form,
    button(state.creating ? 'Have an account? Sign in' : 'New here? Create an account', () => { state.creating = !state.creating; render(); }, 'quiet'),
  ];
}

async function link(code) {
  const me = auth.currentUser;
  if (code.length !== 8) return say('Enter the 8-character code.');
  const invite = (await getDoc(doc(db, 'invites', code))).data();
  if (!invite) return say('That code does not exist.');
  if (invite.ownerUid === me.uid) return say('That is your own code. Your partner needs to enter it.');
  await setDoc(doc(db, 'users', invite.ownerUid, 'partners', me.uid), { email: me.email, code, createdAt: serverTimestamp() });
  await setDoc(doc(db, 'users', me.uid, 'watching', invite.ownerUid), { email: invite.ownerEmail });
  say(`You are now ${personName(invite.ownerEmail)}’s partner.`);
}

function peopleScreen() {
  const code = input({ id: 'code', maxlength: '8', placeholder: 'Their 8-character code', autocapitalize: 'characters' });
  const suggest = guide() && !localStorage.getItem('noInstall');
  const rows = [...state.people.values()].map((data) => {
    const missing = missingNow(data);
    const lastWeek = record(data).filter((e) => e.kind === 'detection' && e.at > Date.now() - 7 * 86400000);
    const pending = data.allowed.filter(waiting).length;
    const counts = [
      [lastWeek.filter((e) => e.severity >= 8).length, 'high'],
      [lastWeek.filter((e) => e.severity >= 5 && e.severity < 8).length, 'medium'],
      [pending, pending === 1 ? 'request' : 'requests'],
    ].filter(([n]) => n > 0).map(([n, what]) => `${n} ${what}`).join(', ');
    const coverage = missing
      ? `Not covered: ${statusLabel(missing.status).toLowerCase()} since ${clock(missing.start)} (${duration(Date.now() - missing.start)})${onDevice(data, missing.device)}`
      : data.events.length || data.devices.length ? 'Covered' : 'Nothing recorded yet.';
    return row(nameOf(data), [coverage, counts].filter(Boolean).join(' · '), {
      tag: missing && ['gap', MISSING], onclick: () => { location.hash = `#/person/${data.uid}`; },
    });
  });
  return [
    h('h1', {}, 'People I watch'),
    suggest && card(
      h('b', {}, 'Suggested: add this to your home screen'),
      muted('So alerts reach you like any other app.'),
      button('Show me how', () => { location.hash = '#/install'; }),
      button('Not now', () => { localStorage.setItem('noInstall', '1'); render(); }, 'quiet'),
    ),
    !suggest && globalThis.Notification && Notification.permission !== 'granted'
      && button('Turn on alerts', () => attempt(registerPush()), 'outlined'),
    rows.length ? rows : [h('p', {}, 'Nobody yet.'), muted('Ask them to tap Partner, Invite a partner, then enter their 8-character code here.')],
    h('h2', {}, 'Add someone'),
    code,
    button('Link', () => attempt(link(code.value.trim().toUpperCase())), 'outlined'),
  ];
}

const back = (label, hash) => h('button', { type: 'button', class: 'back', onclick: () => { location.hash = hash; } }, `‹ ${label}`);

function weekCard(data, jump) {
  const days = week(moments(data), Date.now());
  const key = (label, style, cls = '') => h('span', {}, h('i', { class: cls, style }), label);
  return card(
    days.map((day, i) => h('div', { class: 'day' },
      h('span', {}, i === 6 ? 'Today' : new Date(day.start).toLocaleDateString([], { weekday: 'short' })),
      h('span', { class: 'bar' }, day.marks.map((mark) => h('button', {
        type: 'button',
        class: mark.severity == null ? 'spell' : `dot ${severityTag(mark.severity)[0]}`,
        style: mark.severity == null ? `left:${mark.from * 100}%;width:${(mark.to - mark.from) * 100}%` : `left:${mark.from * 100}%`,
        'aria-label': mark.severity == null ? `${MISSING} spell` : `${severityTag(mark.severity)[1]} word`,
        onclick: () => jump(mark.id),
      }))))),
    h('div', { class: 'hours' }, ['12a', '6a', '12p', '6p', '12a'].map((t) => h('span', {}, t))),
    h('div', { class: 'key' }, key('Covered', 'background:var(--covered)'), key(MISSING, '', 'spell'),
      key('High', 'background:var(--red)'), key('Medium', 'background:var(--amber)'), key('Low', 'background:var(--low)')),
    muted(`Tap a ${MISSING} spell or a dot to jump to it.`),
  );
}

function timeline(data) {
  const all = record(data);
  const flags = all.filter((e) => e.kind === 'detection' && (state.filter === 0 || (state.filter === 1 && e.severity >= 8)));
  const gaps = state.filter === 1 ? [] : breaks(moments(data));
  const help = state.filter === 0 ? all.filter((e) => e.status === 'help') : [];
  const entries = [
    ...flags.map((e) => [e.at, () => {
      const context = { likely: 'context looks explicit', harmless: 'looks harmless', unclear: 'context is unclear' }[e.context];
      const tag = severityTag(e.severity);
      return row(`${tag[1]} ${what(e)} in ${e.app}`, [clock(e.at), deviceName(data, e.deviceId), context, e.fineAt && 'marked fine'].filter(Boolean).join(', '),
        { tag, key: e.id, onclick: () => { location.hash = `#/person/${data.uid}/flag/${e.id}`; } });
    }]),
    ...gaps.map((gap) => [gap.start, () => {
      const span = gap.end == null ? `${clock(gap.start)}, still going`
        : `${clock(gap.start)} to ${dayName(gap.end) === dayName(gap.start) ? '' : `${dayName(gap.end)} `}${clock(gap.end)}`;
      return row(statusLabel(gap.status), [span, deviceName(data, gap.device)].filter(Boolean).join(', '), { tag: ['gap', MISSING], key: gap.id, onclick: () => { location.hash = `#/person/${data.uid}/missing`; } });
    }]),
    ...help.map((e) => [e.at, () => row(`${nameOf(data)} asked for help`, clock(e.at), { tag: ['ask', 'Ask'] })]),
  ].sort((a, b) => b[0] - a[0]).slice(0, 60);
  if (!entries.length) return [muted(all.length ? 'Nothing of this kind.' : 'Nothing recorded yet.')];
  let day = '';
  return entries.flatMap(([at, draw]) => {
    const name = dayName(at);
    if (name === day) return [draw()];
    day = name;
    return [h('h2', {}, name), draw()];
  });
}

function personScreen(data) {
  const name = nameOf(data);
  const missing = missingNow(data);
  const open = (page) => () => { location.hash = `#/person/${data.uid}/${page}`; };
  const jump = (id) => {
    state.filter = 0;
    render();
    const target = document.querySelector(`[data-key="${CSS.escape(id)}"]`);
    target?.classList.add('highlight');
    target?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  };
  return [
    back('People', '#/'),
    h('h1', {}, name),
    missing && h('div', { class: 'card missing' },
      h('b', { style: 'font-size:18px' }, `Not covered for ${duration(Date.now() - missing.start)}`),
      h('span', {}, `${statusLabel(missing.status)} at ${clock(missing.start)}${onDevice(data, missing.device)}.`),
      muted('You could ask: "I saw it went off. What happened?"')),
    data.phone && button(`Call ${name}`, () => { location.href = `tel:${encodeURIComponent(data.phone)}`; }, 'outlined'),
    data.phone && button(`Message ${name}`, () => { location.href = `sms:${encodeURIComponent(data.phone)}`; }, 'outlined'),
    data.allowed.some(waiting) && row(`${name} asks to skip an app`, 'Needs your yes or no', { tag: ['ask', 'Ask'], onclick: open('requests') }),
    h('h2', {}, 'Last 7 days'),
    weekCard(data, jump),
    choices(['Everything', 'Serious', MISSING], state.filter, (i) => { state.filter = i; render(); }),
    timeline(data),
    row('App use', 'Every app, with how long', { onclick: open('apps') }),
    row('Devices', data.devices.map((d) => d.name).join(', ') || 'None yet', { onclick: open('devices') }),
    row('Skip requests', 'Apps and sites not read', { onclick: open('requests') }),
    row('Words and weights', 'Change what counts', { onclick: open('words') }),
    row('Alerts to me', 'What notifies you, and when', { onclick: open('alerts') }),
    row(`What the ${MISSING} spells mean`, 'And when you are alerted', { onclick: open('missing') }),
    button(`Stop being ${name}’s partner`, async () => {
      if (!confirm(`Stop being ${name}’s partner? You will no longer see their record or get alerts.`)) return;
      const me = auth.currentUser.uid;
      await attempt(Promise.all([
        deleteDoc(doc(db, 'users', data.uid, 'partners', me)),
        deleteDoc(doc(db, 'users', me, 'watching', data.uid)),
      ]));
      location.hash = '#/';
    }, 'quiet'),
  ];
}

// Shapes where things sat, and the snippets where the flagged words were.
function sketchCard(event) {
  const sketch = sketchOf(event.sketch);
  if (!sketch) return null;
  const place = (b) => `left:${b.x / 0.64}%;top:${b.y / 1.28}%;width:${b.w / 0.64}%;height:${b.h / 1.28}%`;
  // Text is drawn as its lines. Four stands for four or more: as many as fit at the usual spacing.
  const lines = (b) => {
    const counted = Math.floor(b.kind / 3) + 1;
    const n = counted < 4 ? counted : Math.max(4, Math.round(b.h / 3.2));
    return Array.from({ length: n }, (_, i) => h('s', { style: `width:${i === n - 1 ? (b.kind % 3 + 1) * 33.4 : 100}%` }));
  };
  // Named apart from the page's own buttons and cards, whose styles would reshape them.
  const shape = { [PICTURE]: 's-picture', [BUTTON]: 's-button', [FIELD]: 's-field', [CARD]: 's-card', [PLAIN]: 's-plain' };
  const draw = (b) => h('i', { class: shape[b.kind] ?? 's-text', style: place(b) }, shape[b.kind] ? [] : lines(b));
  // A computer records no snippet, so the word itself marks the place.
  const spots = (event.items ?? [event]).map((i) => [spotOf(i.spot), i.snippet || i.word]).filter(([spot]) => spot);
  return card(
    muted('The screen at the first find. Lines are text, hills are pictures, round blocks are buttons. None of what they held is kept.'),
    h('div', { class: sketch.tall < 1 ? 'sketch wide' : 'sketch', style: `aspect-ratio:1/${sketch.tall}` },
      sketch.blocks.map(draw),
      // Narrow things, such as a button, are widened enough to read.
      spots.map(([b, text]) => h('span', { style: `left:${Math.min(b.x, 40) / 0.64}%;top:${b.y / 1.28}%;width:${Math.max(b.w, 24) / 0.64}%;height:${b.h / 1.28}%` }, text ?? ''))),
  );
}

// What made up the score and, when the server noted it, why this partner was or was not alerted.
// Words are named only once [shown].
function formulaCards(event, shown) {
  const recorded = event.items?.length ? event.items : [event];
  const parts = recorded.map((i) => ({ ...i }));
  const told = event.alerts?.[auth.currentUser.uid];
  const label = (p) => (p.context === 'picture' ? 'A picture' : shown ? `“${p.word}”` : 'A listed word');
  return [
    card(
      h('b', {}, `What made up the score: ${event.severity} of 10`),
      roles(parts).map(([p, role]) => h('p', {}, `${label(p)}: ${p.severity}, ${role}. `,
        h('span', { class: 'muted' }, `${contextName(p.context)}${p.listed != null && p.listed !== p.severity ? `, listed as ${p.listed}` : ''}.`))),
      muted(arithmetic(parts)),
      muted('High is 8 or more, Medium 5 to 7, Low under 5.'),
    ),
    told && card(h('b', {}, told.what === 'now' ? 'Why you were alerted' : 'Why you were not alerted'), muted(why(told))),
  ];
}

function flagScreen(data, id) {
  const event = record(data).find((e) => e.id === id);
  if (!event) return [muted('This entry is no longer in the record.')];
  const tag = severityTag(event.severity);
  const fine = event.fineAt ? muted('Marked as fine. It stays in the record.') : button('This was fine', () => attempt(updateDoc(
    doc(db, 'users', data.uid, event.held ? 'held' : 'events', id), { fineAt: serverTimestamp(), fineBy: auth.currentUser.uid },
  )), 'outlined');
  if (event.context === 'picture') {
    return [
      h('h1', {}, `${tag[1]} picture in ${event.app}`),
      muted(`${dayName(event.at)} at ${clock(event.at)}${onDevice(data, event.deviceId)}. The phone judged what was on screen to be revealing or explicit. Swimwear and underwear, such as in a shop, can set this off.`),
      card(muted(`No picture was saved or sent. ${event.sketch ? 'The sketch below shows only where things sat.' : 'There is nothing to show beyond the app and the time.'}`)),
      ...formulaCards(event, false),
      sketchCard(event),
      fine,
    ];
  }
  const moved = event.listed != null && severityTag(event.listed)[1] !== tag[1];
  const shown = state.revealed === id;
  return [
    h('h1', {}, `${tag[1]} ${what(event)} in ${event.app}`),
    muted(`${dayName(event.at)} at ${clock(event.at)}${onDevice(data, event.deviceId)}. A word on screen does not show intent.`),
    card(
      h('b', {}, { likely: 'Context looks explicit', harmless: 'Context may be harmless', unclear: 'Context is unclear' }[event.context] ?? 'Context was not judged'),
      muted(moved ? `Counted as ${tag[1]}, not ${severityTag(event.listed)[1]}. It still shows here.`
        : 'The phone’s own guess. It never hides a match, but it can count it higher or lower.'),
    ),
    shown ? card(...(event.items
      ? event.items.flatMap((i) => [h('b', { style: 'font-size:18px' }, `${i.word}${times(i)} · ${severityTag(i.severity)[1]}`), i.snippet && h('span', {}, i.snippet)])
      : [h('b', { style: 'font-size:18px' }, event.word), h('span', {}, event.snippet ?? '')]), event.where && muted(`On screen: ${event.where}`))
      : button(event.items?.length > 1 ? 'Tap to show what was found' : 'Tap to show the word', () => { state.revealed = id; render(); }, 'outlined'),
    ...formulaCards(event, shown),
    shown && sketchCard(event),
    fine,
    muted('At most 8 words each side. Numbers, email addresses and password-like text show as [number], [email] or [hidden]. Pictures of the screen are only checked on the device, never stored or sent.'),
  ];
}

const missingScreen = () => [
  h('h1', {}, MISSING),
  muted('What the app can know, with the words it uses.'),
  row('Screen access was turned off', 'Reported at once. You get an alert.'),
  row('Monitoring service stopped, notifications turned off, or signed out', 'Reported at once. You get an alert.'),
  row('Stopped checking in, then Checking in again', 'Alert after 3 hours of silence. Uninstalling, deep sleep, no signal or a flat battery all look like this.'),
  row('App was force-stopped, reinstalled, or monitoring interrupted', 'Known only when the app runs again, with start and end. You get an alert then.'),
  row('Phone was off, or Off or asleep', 'Listed, no alert.'),
];

function requestsScreen(data) {
  const decide = (id, approved) => attempt(updateDoc(doc(db, 'users', data.uid, 'allowed', id),
    { approved, decidedBy: auth.currentUser.uid, decidedAt: serverTimestamp() }));
  return [
    h('h1', {}, `Not read for ${nameOf(data)}`),
    !data.allowed.length && muted('No requests.'),
    [...data.allowed].sort((a, b) => waiting(b) - waiting(a)).map((r) => card(
      h('b', {}, r.name),
      r.reason && muted(`Reason: "${r.reason}".`),
      muted(requestState(r)),
      waiting(r) && button('Approve', () => decide(r.id, true)),
      waiting(r) && button('Decline', () => decide(r.id, false), 'outlined'),
      r.approved === true && !r.endedAt && button('Stop allowing', () => attempt(updateDoc(doc(db, 'users', data.uid, 'allowed', r.id), { endedAt: serverTimestamp() })), 'outlined'),
    )),
    muted('Approve: words are not read there, and anything held back is deleted. Decline: you see what was held back. You always see that it was open and for how long.'),
  ];
}

function appsScreen(data) {
  const totals = appTotals(data.usage, midnight(Date.now()));
  return [
    h('h1', {}, 'App use'),
    totals.length ? h('h2', {}, 'Today') : muted('Nothing recorded today.'),
    totals.map(([app, time]) => row(app, duration(time))),
    muted('Recorded whenever monitoring is on. App names only, not websites. Uses under 5 seconds are left out.'),
  ];
}

const devicesScreen = (data) => [
  h('h1', {}, 'Devices'),
  !data.devices.length && muted('No device has checked in.'),
  data.devices.map((d) => card(
    h('b', {}, d.name),
    muted(`${statusLabel(d.state)} · checked in ${ago(d.lastSeen)}`),
    button('Remove', () => {
      if (!confirm(`Remove ${d.name}? Do this only if it was wiped or replaced. It comes back if it checks in again.`)) return;
      attempt(updateDoc(doc(db, 'users', data.uid, 'devices', d.id), { removedAt: serverTimestamp(), removedBy: auth.currentUser.uid, silent: true }));
    }, 'quiet'),
  )),
  data.devices.length > 0 && muted('Remove a device only if it was wiped or replaced. Only a partner can, and it comes back if it checks in again.'),
];

const PICTURE_LEVELS = [
  ['high', 'Most sensitive', 'Flags most swimwear being worn and much underwear. Wrong more often.'],
  ['medium', 'Middle', 'Fewer false alarms. Misses some swimwear and revealing pictures.'],
  ['low', 'Least sensitive', 'Only what the phone is very sure of. Misses the most.'],
];

function wordsSection(data) {
  const name = nameOf(data);
  const setWord = (word, severity) => setDoc(doc(db, 'users', data.uid, 'words', word), { severity, by: auth.currentUser.uid, updatedAt: serverTimestamp() });
  const dismiss = (word) => deleteDoc(doc(db, 'users', data.uid, 'suggestions', word));
  const find = input({ id: 'find', placeholder: 'Find a word', value: state.find, oninput: (e) => { state.find = e.target.value.toLowerCase(); render(); } });
  const words = [...new Set([...data.words.keys(), ...baseWords.keys()])].filter((w) => w.includes(state.find));
  return [
    muted(`Tap a level to change it: Off, Low, Medium, High. ${name}’s suggestions wait for your yes.`),
    data.suggestions.map((s) => card(
      h('b', {}, `${name} suggests: "${s.id}" to ${LEVELS[level(s.severity)]}`),
      s.reason && muted(`"${s.reason}"`),
      button('Approve', () => attempt(setWord(s.id, s.severity).then(() => dismiss(s.id)))),
      button('Keep', () => attempt(dismiss(s.id)), 'outlined'),
    )),
    card(
      h('b', {}, 'Picture checking'),
      PICTURE_LEVELS.flatMap(([key, label, about]) => [
        button(data.pictureLevel === key ? `${label} (on)` : label, () => attempt(setDoc(doc(db, 'users', data.uid, 'settings', 'pictures'),
          { level: key, by: auth.currentUser.uid, updatedAt: serverTimestamp() })), data.pictureLevel === key ? '' : 'outlined'),
        muted(about),
      ]),
    ),
    button('Add a word', () => {
      const word = prompt('Word or short phrase')?.trim().toLowerCase();
      // A slash or a comma cannot be stored as a word.
      if (word && word.length <= 40 && !/[/,]/.test(word)) attempt(setWord(word, 5));
    }, 'outlined'),
    find,
    card(words.map((word) => {
      const now = level(data.words.get(word) ?? baseWords.get(word));
      return h('div', { class: 'word' }, h('span', {}, word), h('button', {
        type: 'button', class: `level l${now}`, onclick: () => attempt(setWord(word, LEVEL_SEVERITY[(now + 1) % 4])),
      }, LEVELS[now]));
    }), !words.length && muted('No word matches.')),
  ];
}

function alertsScreen(data) {
  const link = () => doc(db, 'users', data.uid, 'partners', auth.currentUser.uid);
  const save = (field) => attempt(updateDoc(link(), field));
  return [
    h('h1', {}, 'Alerts to you'),
    card(
      h('b', {}, 'Flags'),
      choices(PRESETS.map(([, name]) => name), PRESETS.findIndex(([key]) => key === data.preset), (i) => save({ preset: PRESETS[i][0] })),
      h('p', {}, rule(data.preset)),
      data.preset !== 'off' && muted(VISITS),
    ),
    card(
      h('b', {}, `Any ${MISSING} spell`),
      choices(['Right away', 'Daily summary', 'Never'], data.alerts.breaks, (choice) => save({ alerts: { ...data.alerts, breaks: choice } })),
    ),
    muted('Skip requests and calls for help always notify you.'),
  ];
}

function wordsTab() {
  const people = [...state.people.values()];
  const data = state.people.get(state.wordsOf) ?? people[0];
  return [
    h('h1', {}, 'Words and weights'),
    !data && muted('Once you are someone’s partner, you set what counts for them here.'),
    people.length > 1 && choices(people.map(nameOf), people.indexOf(data), (i) => { state.wordsOf = people[i].uid; render(); }),
    data && wordsSection(data),
  ];
}

function installScreen() {
  const steps = guide();
  const alertsOn = globalThis.Notification?.permission === 'granted';
  return [
    back('People', '#/'),
    h('h1', {}, 'Add to your home screen'),
    steps ? [muted(steps.why), card(h('ol', {}, steps.steps.map((step) => h('li', {}, step))))]
      : muted('You are already using it from the home screen, or on a computer where there is nothing to add.'),
    button(alertsOn ? 'Alerts are on' : 'Turn on alerts', () => attempt(registerPush())),
    alertsOn && button('Send a test alert', async () => {
      await (await worker)?.showNotification('StayAccountable', { body: 'This is how an alert looks.', icon: '/icon-192.png' });
      say('Sent. It should appear within a few seconds.');
    }, 'outlined'),
    muted('iPhone needs iOS 16.4 or later and shows alerts only from the home screen icon.'),
  ];
}

function accountScreen() {
  const phone = input({ id: 'phone', type: 'tel', placeholder: 'Phone number (optional)', value: state.typedPhone ?? state.myPhone, oninput: (e) => { state.typedPhone = e.target.value; } });
  const mine = () => doc(db, 'users', auth.currentUser.uid);
  return [
    h('h1', {}, 'Account'),
    muted(`Signed in as ${auth.currentUser.email}`),
    phone,
    muted('The people you watch can call or message you with it.'),
    button('Save number', () => attempt(setDoc(mine(), { phone: (state.typedPhone ?? state.myPhone).trim() }, { merge: true }).then(() => say('Saved.'))), 'outlined'),
    row('Alerts and home screen', 'Turn on alerts, add the app icon', { onclick: () => { location.hash = '#/install'; } }),
    card(h('b', {}, 'Partner only'), muted('Nothing on this device is monitored.')),
    button('Sign out', async () => {
      await deleteDoc(myToken()).catch(() => {});
      await signOut(auth);
    }, 'outlined'),
    button('Delete account', () => {
      if (!confirm('Delete your account? This erases it for good. Partners are told.')) return;
      // A transaction, so it fails when offline instead of erasing the account at some later time.
      attempt(runTransaction(db, async (t) => t.update(mine(), { deleteRequested: serverTimestamp() })).then(() => signOut(auth)));
    }, 'quiet'),
  ];
}

const route = () => location.hash.replace(/^#\/?/, '').split('/');

let drawn = '';
function render() {
  const [section = '', uid, page, id] = route();
  const user = auth.currentUser;
  const data = state.people.get(uid);
  let parts;
  if (!user) parts = signInScreen();
  else if (section === 'words') parts = wordsTab();
  else if (section === 'account') parts = accountScreen();
  else if (section === 'install') parts = installScreen();
  else if (section === 'person' && data) {
    markSeen(uid);
    const pages = { flag: () => flagScreen(data, id), missing: missingScreen, requests: () => requestsScreen(data), apps: () => appsScreen(data), devices: () => devicesScreen(data), words: () => [h('h1', {}, 'Words and weights'), wordsSection(data)], alerts: () => alertsScreen(data) };
    parts = pages[page] ? [back(nameOf(data), `#/person/${uid}`), pages[page]()] : personScreen(data);
  } else parts = peopleScreen();

  // A redraw must not lose what is being typed.
  const typing = document.activeElement?.tagName === 'INPUT' ? document.activeElement : null;
  const kept = [...$('page').querySelectorAll('input[id]')].map((e) => [e.id, e.value]);
  const same = drawn === location.hash;
  $('page').replaceChildren(...parts.flat(Infinity).filter(Boolean));
  if (same) {
    for (const [name, value] of kept) if ($(name)) $(name).value = value;
    if (typing?.id) {
      $(typing.id)?.focus();
      try { $(typing.id)?.setSelectionRange(typing.selectionStart, typing.selectionEnd); } catch { /* email fields have no selection */ }
    }
  } else scrollTo(0, 0);
  drawn = location.hash;

  $('tabs').hidden = !user;
  const tab = section === 'words' ? 'words' : section === 'account' ? 'account' : '';
  $('tabs').replaceChildren(...[['', 'People'], ['words', 'Words'], ['account', 'Account']].map(([key, label]) => h('button', {
    type: 'button', 'aria-current': key === tab && 'page', onclick: () => { location.hash = `#/${key}`; },
  }, label)));
}

addEventListener('hashchange', () => { state.revealed = null; render(); });
// Durations such as "not covered for" move on by themselves.
setInterval(() => { if (auth.currentUser && !document.hidden) render(); }, 60000);

onAuthStateChanged(auth, async (user) => {
  stops.forEach((stop) => stop());
  stops = [];
  state.people.forEach((p) => p.stops.forEach((stop) => stop()));
  state.people.clear();
  state.typedPhone = undefined;
  render();
  if (!user) return;
  await setDoc(doc(db, 'users', user.uid), { email: user.email, name: user.displayName || user.email }, { merge: true }).catch(failed);
  stops.push(onSnapshot(doc(db, 'users', user.uid), (s) => { state.myPhone = s.data()?.phone ?? ''; render(); }, failed));
  stops.push(onSnapshot(collection(db, 'users', user.uid, 'watching'), (people) => {
    const listed = new Set(people.docs.map((p) => p.id));
    for (const [uid, data] of state.people) {
      if (!listed.has(uid)) { data.stops.forEach((stop) => stop()); state.people.delete(uid); }
    }
    for (const p of people.docs) if (!state.people.has(p.id)) state.people.set(p.id, watchPerson(p.id, p.data().email));
    render();
  }, failed));
  if (globalThis.Notification?.permission === 'granted') registerPush().catch(() => {});
});
