import { initializeApp } from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-app.js';
import {
  getAuth, connectAuthEmulator, onAuthStateChanged, signInWithEmailAndPassword, createUserWithEmailAndPassword,
  signInWithPopup, GoogleAuthProvider, signOut,
} from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-auth.js';
import {
  getFirestore, connectFirestoreEmulator, doc, collection, query, where, orderBy, limit, getDoc, setDoc, updateDoc,
  deleteDoc, onSnapshot, serverTimestamp, runTransaction, deleteField, FieldPath,
} from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-firestore.js';
import { getMessaging, getToken, isSupported } from 'https://www.gstatic.com/firebasejs/13.5.1/firebase-messaging.js';
import { installGuide } from './install.js';
import { appTotals, breaks, week } from './timeline.js';
import { PRESETS, VISITS, arithmetic, context as contextName, presetOf, roles, rule, why } from './formula.js';
import { sessions, shotsOf } from './day.js';
import { FEEDBACK, answerOf, pressed } from './feedback.js';
import { rejudge } from './rejudge.js';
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
// Right or wrong on one flag, saved on the flag itself. Nothing at all while the feature is off.
function feedback(data, event) {
  if (!FEEDBACK) return null;
  const me = auth.currentUser.uid;
  const now = answerOf(event, me);
  const answer = (right) => {
    const next = pressed(now, right);
    attempt(updateDoc(doc(db, 'users', data.uid, event.held ? 'held' : 'events', event.id),
      new FieldPath('labels', me), next === null ? deleteField() : { right: next, at: serverTimestamp() }));
  };
  return h('div', { class: 'feedback', role: 'group', 'aria-label': 'Was this flag right?' },
    h('span', { class: 'muted' }, 'Was this flag right?'),
    [[true, 'Right'], [false, 'Wrong']].map(([right, label]) => h('button',
      { type: 'button', 'aria-pressed': String(now === right), onclick: () => answer(right) }, label)));
}
// The app, and the website when it was a browser.
const inApp = (e) => (e.site ? `${e.app} · ${e.site}` : e.app);
const what = (e) => (e.context === 'picture' ? 'picture' : e.context === 'site' ? 'adult website' : e.picture ? 'words and picture' : e.items?.length > 1 ? 'words' : 'word');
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
const state = { people: new Map(), partners: [], myPhone: '', filter: 0, find: '', group: null, choice: null, saved: null, from: '', shot: null, open: new Set(), creating: false };
let stops = [];

function watchPerson(uid, email) {
  const data = { uid, email, events: [], held: new Map(), devices: [], allDevices: [], allowed: [], usage: [], words: new Map(), suggestions: [], preset: 'relaxed', pictureLevel: 'high', name: '', phone: '', alerts: ALERT_DEFAULTS, stops: [] };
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
const record = (data) => [...data.events, ...[...data.held.values()].flat()]
  .flatMap((e) => rejudge(e, data.pictureLevel) ?? []).sort((a, b) => b.at - a.at);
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

// What this partner has opened or cleared, kept in this browser only. It has nothing to do with
// when records are deleted.
const stored = (key, fallback) => { try { return JSON.parse(localStorage.getItem(key)) ?? fallback; } catch { return fallback; } };
const lookedAt = (uid) => stored(`looked-${uid}`, Date.now() - 7 * 86400000);
const opened = () => stored('opened', []);
const noteOpened = (id) => { if (!opened().includes(id)) localStorage.setItem('opened', JSON.stringify([...opened(), id].slice(-200))); };
const go = (hash) => () => { location.hash = hash; };

/** The spells still going on, and how many devices they are on. */
const down = (data) => breaks(moments(data)).filter((gap) => gap.end == null);
function status(data) {
  const gaps = down(data);
  if (gaps.length) {
    const devices = Math.max(data.devices.length, gaps.length);
    return devices > 1 ? `${gaps.length} of ${devices} devices ${MISSING}` : MISSING;
  }
  if (!data.devices.length) return data.events.length ? 'Checking in' : 'No check-in yet';
  return data.devices.length > 1 ? `${data.devices.length === 2 ? 'Both' : `All ${data.devices.length}`} devices checking in` : 'Checking in';
}
const newFlags = (data) => record(data).filter((e) => e.kind === 'detection' && e.at > lookedAt(data.uid) && !e.fineAt && !opened().includes(e.id));
const flagTitle = (e) => `${what(e)} in ${inApp(e)}`;

function needsYou(data) {
  const name = nameOf(data);
  const page = `#/person/${data.uid}`;
  return [
    ...record(data).filter((e) => e.status === 'help' && e.at > Date.now() - 86400000 && !opened().includes(e.id))
      .map((e) => row(`${name} asked for help`, ago(e.at), { tag: ['ask', 'Ask'], onclick: go(`${page}/help/${e.id}`) })),
    data.allowed.some(waiting) && row(`${name} wants to skip ${data.allowed.filter(waiting).length > 1 ? 'some apps' : 'an app or site'}`, 'Waiting for your yes or no', { tag: ['ask', 'Ask'], onclick: go(`${page}/requests`) }),
    ...down(data).map((gap) => row(`${name}: ${data.allDevices.find((d) => d.id === gap.device)?.name ?? 'a device'} is ${MISSING}`, `${statusLabel(gap.status)} at ${clock(gap.start)}`, { tag: ['gap', MISSING], onclick: go(page) })),
  ].filter(Boolean);
}

function alertPrompts() {
  const suggest = guide() && !localStorage.getItem('noInstall');
  return [
    suggest && card(
      h('b', {}, 'Suggested: add this to your home screen'),
      muted('So alerts reach you like any other app.'),
      button('Show me how', go('#/install')),
      button('Not now', () => { localStorage.setItem('noInstall', '1'); render(); }, 'quiet'),
    ),
    !suggest && globalThis.Notification && Notification.permission !== 'granted' && h('div', { class: 'card alert' },
      h('b', {}, 'Alerts are off here'),
      muted(`You will not hear about flags or ${MISSING} until you turn them on.`),
      button('Turn on alerts', () => attempt(registerPush()))),
  ];
}

const nobody = () => card(
  h('b', {}, 'You are not watching anyone yet'),
  muted('Ask them to invite you from their phone, then enter their 8-character code.'),
  button('Enter a code to watch someone', go('#/sharing')),
);

function homeScreen() {
  const people = [...state.people.values()];
  const needs = people.flatMap(needsYou);
  const fresh = people.flatMap((data) => newFlags(data).map((e) => [data, e])).sort((a, b) => b[1].at - a[1].at);
  return [
    h('h1', {}, 'Home'),
    alertPrompts(),
    !people.length && nobody(),
    needs.length > 0 && [h('h2', {}, 'Needs you'), needs],
    people.length > 0 && [
      h('h2', {}, 'New since you last looked'),
      !fresh.length && muted('All caught up.'),
      fresh.slice(0, 30).map(([data, e]) => [row(`${nameOf(data)} · ${flagTitle(e)}`, `${dayName(e.at)} ${clock(e.at)}${onDevice(data, e.deviceId)}`,
        { tag: severityTag(e.severity), onclick: go(`#/person/${data.uid}/flag/${e.id}`) }), feedback(data, e)]),
      fresh.length > 0 && button('Mark all caught up', () => {
        for (const data of people) localStorage.setItem(`looked-${data.uid}`, String(Date.now()));
        render();
      }, 'quiet'),
    ],
  ];
}

function peopleScreen() {
  const rows = [...state.people.values()].map((data) => {
    const today = record(data).filter((e) => e.kind === 'detection' && e.at >= midnight(Date.now()));
    const counts = ['High', 'Medium', 'Low'].map((name) => [today.filter((e) => severityTag(e.severity)[1] === name).length, name])
      .filter(([n]) => n).map(([n, name]) => `${n} ${name}`).join(', ');
    const fresh = newFlags(data).length;
    return h('button', { type: 'button', class: 'row', onclick: go(`#/person/${data.uid}`) },
      h('span', { class: 'avatar', 'aria-hidden': 'true' }, nameOf(data).slice(0, 1)),
      h('span', { class: 'words' }, h('b', {}, nameOf(data)),
        h('span', { class: down(data).length ? 'gone' : 'muted' }, status(data)),
        h('span', { class: 'muted' }, counts ? `Today: ${counts}` : 'Nothing flagged today')),
      fresh ? h('span', { class: 'badge' }, `${fresh} new`) : h('span', { class: 'muted' }, '›'));
  });
  return [
    h('div', { class: 'title' }, h('h1', {}, 'People you watch'), h('button', { type: 'button', class: 'back', onclick: go('#/sharing') }, '+ Add')),
    rows.length ? rows : nobody(),
  ];
}

function sharingScreen() {
  const code = input({ id: 'code', maxlength: '8', placeholder: 'Their 8-character code', autocapitalize: 'characters' });
  const me = auth.currentUser.uid;
  return [
    back('Account', '#/account'),
    h('h1', {}, 'People and sharing'),
    h('h2', {}, 'People I watch'),
    [...state.people.values()].map((data) => row(nameOf(data), '', { onclick: go(`#/person/${data.uid}`) })),
    !state.people.size && muted('Nobody yet.'),
    muted('Enter the code from their phone. You will see their flags, app use and when monitoring is Missing.'),
    code,
    button('Watch them', () => attempt(link(code.value.trim().toUpperCase())), 'outlined'),
    h('h2', {}, 'People who can see my record'),
    state.partners.map((p) => card(h('b', {}, personName(p.email)), muted(p.email), button('Remove', () => {
      if (!confirm(`Remove ${personName(p.email)}? They are told, and stop seeing your record at once.`)) return;
      attempt(updateDoc(doc(db, 'users', me, 'partners', p.id), { removedAt: serverTimestamp() }));
    }, 'quiet'))),
    !state.partners.length && muted('Nobody.'),
    muted('To invite someone to watch you, use StayAccountable on the phone or computer that is monitored.'),
  ];
}

const back = (label, hash) => h('button', { type: 'button', class: 'back', onclick: () => { location.hash = hash; } }, `‹ ${label}`);

function weekCard(data, jump) {
  const days = week(moments(data), Date.now());
  const key = (label, style, cls = '') => h('span', {}, h('i', { class: cls, style }), label);
  return card(
    days.map((day, i) => h('div', { class: 'day' },
      h('span', {}, i === 6 ? 'Today' : new Date(day.start).toLocaleDateString([], { weekday: 'short' })),
      h('span', { class: 'bar' },
        h('i', { class: 'covered', style: `left:${day.from * 100}%;width:${(day.to - day.from) * 100}%` }),
        day.marks.map((mark) => h('button', {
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
      return [row(`${tag[1]} ${what(e)} in ${inApp(e)}`, [clock(e.at), deviceName(data, e.deviceId), context, e.fineAt && 'marked fine'].filter(Boolean).join(', '),
        { tag, key: e.id, onclick: () => { location.hash = `#/person/${data.uid}/flag/${e.id}`; } }), feedback(data, e)];
    }]),
    ...gaps.map((gap) => [gap.start, () => {
      const span = gap.end == null ? `${clock(gap.start)}, still going`
        : `${clock(gap.start)} to ${dayName(gap.end) === dayName(gap.start) ? '' : `${dayName(gap.end)} `}${clock(gap.end)}`;
      return row(statusLabel(gap.status), [span, deviceName(data, gap.device)].filter(Boolean).join(', '), { tag: ['gap', MISSING], key: gap.id, onclick: () => { location.hash = `#/person/${data.uid}/missing`; } });
    }]),
    ...help.map((e) => [e.at, () => row(`${nameOf(data)} asked for help`, clock(e.at), { tag: ['ask', 'Ask'], key: e.id, onclick: go(`#/person/${data.uid}/help/${e.id}`) })]),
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

const TABS = [['', 'Activity'], ['apps', 'App use'], ['settings', 'Settings']];

function personScreen(data, tab) {
  const name = nameOf(data);
  const gaps = down(data);
  return [
    state.from === 'people' ? back('People', '#/people') : back('Home', '#/'),
    h('h1', {}, name),
    h('p', { class: gaps.length ? 'gone' : 'muted' }, [status(data), ...data.devices.map((d) => `${d.name} ${ago(d.lastSeen)}`)].join(' · ')),
    gaps.map((gap) => h('div', { class: 'card missing' },
      h('b', { style: 'font-size:18px' }, `${MISSING} for ${duration(Date.now() - gap.start)}`),
      h('span', {}, `${statusLabel(gap.status)} at ${clock(gap.start)}${onDevice(data, gap.device)}.`),
      muted('You could ask: "I saw it went off. What happened?"'))),
    data.phone && h('div', { class: 'pair' },
      button(`Call ${name}`, () => { location.href = `tel:${encodeURIComponent(data.phone)}`; }, 'outlined'),
      button(`Message ${name}`, () => { location.href = `sms:${encodeURIComponent(data.phone)}`; }, 'outlined')),
    data.allowed.some(waiting) && row(`${name} asks to skip an app`, 'Needs your yes or no', { tag: ['ask', 'Ask'], onclick: go(`#/person/${data.uid}/requests`) }),
    h('div', { class: 'choices tabs' }, TABS.map(([key, label]) => h('button', {
      type: 'button', 'aria-pressed': String(key === tab), onclick: () => { history.replaceState(null, '', `#/person/${data.uid}${key && `/${key}`}`); render(); },
    }, label))),
    tab === 'apps' ? appUse(data) : tab === 'settings' ? settings(data) : activity(data),
  ];
}

function swipeRow(data) {
  const shots = shotsOn(data, midnight(Date.now()));
  if (shots.length < 2) return null;
  const worst = worstOf(shots);
  return row('Swipe through today', `${shots.length} flagged screens, opens on the worst`, { onclick: go(`#/person/${data.uid}/flag/${worst.event.id}`) });
}

function activity(data) {
  const jump = (id) => {
    state.filter = 0;
    render();
    const target = document.querySelector(`[data-key="${CSS.escape(id)}"]`);
    target?.classList.add('highlight');
    target?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  };
  return [
    weekCard(data, jump),
    swipeRow(data),
    choices(['Everything', 'High', MISSING], state.filter, (i) => { state.filter = i; render(); }),
    timeline(data),
  ];
}

function appUse(data) {
  const totals = appTotals(data.usage, midnight(Date.now()));
  const longest = totals[0]?.[1] ?? 1;
  return [
    totals.length ? card(h('b', {}, 'Today'), totals.map(([app, time]) => h('div', { class: 'use' },
      h('div', {}, h('span', {}, app), h('span', { class: 'muted' }, duration(time))),
      h('span', { class: 'meter' }, h('i', { style: `width:${Math.max(2, (time / longest) * 100)}%` }))))) : muted('Nothing recorded today.'),
    muted('Recorded whenever monitoring is on. App names only, not websites. Uses under 5 seconds are left out.'),
  ];
}

function settings(data) {
  const name = nameOf(data);
  const open = (page) => go(`#/person/${data.uid}/${page}`);
  const count = data.suggestions.length;
  return [
    row('Words and weights', count ? `${count} suggestion${count === 1 ? '' : 's'} waiting` : 'Change what counts', { onclick: open('words') }),
    pictureCard(data),
    row('Alerts to me', 'What notifies you, and when', { onclick: open('alerts') }),
    row('Skipped apps and sites', data.allowed.some(waiting) ? 'Waiting for you' : 'Apps and sites not read', { onclick: open('requests') }),
    row('Devices', data.devices.map((d) => d.name).join(', ') || 'None yet', { onclick: open('devices') }),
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

function helpScreen(data, id) {
  const event = record(data).find((e) => e.id === id);
  if (!event) return [muted('This entry is no longer in the record.')];
  noteOpened(id);
  const name = nameOf(data);
  return [
    h('h1', {}, `${name} asked for help`),
    card(h('b', { style: 'font-size:18px' }, event.message || 'No message.'), muted(`${dayName(event.at)} at ${clock(event.at)}`)),
    data.phone && button(`Call ${name}`, () => { location.href = `tel:${encodeURIComponent(data.phone)}`; }),
    data.phone && button(`Message ${name}`, () => { location.href = `sms:${encodeURIComponent(data.phone)}`; }, 'outlined'),
    !data.phone && muted(`${name} has not added a phone number. Reach them the way you usually would.`),
  ];
}

// Shapes where things sat, and the snippets where the flagged words were.
function sketchView(shot) {
  const sketch = sketchOf(shot.sketch);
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
  const spots = shot.items.map((i) => [spotOf(i.spot), i.snippet || i.word]).filter(([spot]) => spot);
  // Wide enough to read, however narrow the thing the words were on.
  const notes = spots.map(([b, text]) => {
    const width = Math.max(b.w / 0.64, 84);
    return h('span', { style: `left:${Math.min(b.x / 0.64, 100 - width)}%;width:${width}%`, 'data-top': String(b.y / 128) }, text);
  });
  const view = h('div', { class: sketch.tall < 1 ? 'sketch wide' : 'sketch', style: `aspect-ratio:1/${sketch.tall}` }, sketch.blocks.map(draw), notes);
  new ResizeObserver(() => spread(view, notes)).observe(view);
  return view;
}

// Each note sits where its words were, moved down (or up, at the bottom) just enough not to cover another.
function spread(view, notes) {
  const height = view.clientHeight;
  if (!height) return;
  const placed = [];
  const clash = (top, size) => placed.find((p) => top < p.bottom && top + size > p.top);
  for (const note of [...notes].sort((a, b) => a.dataset.top - b.dataset.top)) {
    const size = note.offsetHeight;
    let top = Math.min(Number(note.dataset.top) * height, height - size);
    for (let hit = clash(top, size); hit; hit = clash(top, size)) top = hit.bottom + 1;
    if (top > height - size) {
      top = height - size;
      for (let hit = clash(top, size); hit; hit = clash(top, size)) top = hit.top - size - 1;
    }
    note.style.top = `${Math.max(0, top)}px`;
    placed.push({ top, bottom: top + size });
  }
}

// What made up the score and, when the server noted it, why this partner was or was not alerted.
// Words are named only once [shown].
function formulaCards(event, shown) {
  const recorded = event.items?.length ? event.items : [event];
  const parts = recorded.map((i) => ({ ...i }));
  const told = event.alerts?.[auth.currentUser.uid];
  const label = (p) => (p.context === 'picture' ? 'A picture' : p.context === 'site' ? 'An adult website' : shown ? `“${p.word}”` : 'A listed word');
  return [
    card(
      h('b', {}, `What made up the score: ${event.severity} of 10`),
      roles(parts).map(([p, role]) => h('p', {}, `${label(p)}: ${p.severity}, ${role}. `,
        h('span', { class: 'muted' }, `${contextName(p.context)}${p.listed != null && p.listed !== p.severity ? `, listed as ${p.listed}` : ''}.`))),
      parts.length > 1 && muted(arithmetic(parts)),
      muted('High is 8 or more, Medium 5 to 7, Low under 5.'),
    ),
    told && card(h('b', {}, told.what === 'now' ? 'Why you were alerted' : 'Why you were not alerted'), muted(why(told))),
  ];
}

const flagsOn = (data, day) => record(data).filter((e) => e.kind === 'detection' && midnight(e.at) === day);
const shotsOn = (data, day) => flagsOn(data, day).flatMap(shotsOf).sort((a, b) => a.at - b.at);
// The one a day opens on: the worst, and the earliest of those.
const worstOf = (shots) => shots.reduce((worst, shot) => (shot.severity > worst.severity ? shot : worst), shots[0]);

// One screen of the bar. Its words and sketch stay out of the page until the middle is tapped.
function screenCard(data, shot, open, toggle, sited) {
  const tag = severityTag(shot.severity);
  return card(
    h('div', { class: 'what' }, h('span', { class: `tag ${tag[0]}` }, tag[1]),
      // The time first, so a long app name is what gets cut short.
      h('div', {}, h('b', {}, `${clock(shot.at)} · ${shot.app}${onDevice(data, shot.event.deviceId)}`),
        // Kept on every screen of a day that has any site, so the bar below does not move.
        sited && h('b', { class: 'site' }, shot.event.site || '\u00a0'))),
    !open ? h('button', { type: 'button', class: 'veil', onclick: toggle }, 'Tap to show')
      : h('button', { type: 'button', class: 'revealed', 'aria-label': 'Hide this day', onclick: toggle },
        sketchView(shot) ?? h('span', { class: 'muted' }, shot.picture ? 'No picture was saved or sent, and there is no sketch.' : 'No sketch of this screen.'),
        h('span', { class: 'muted' }, 'Tap to hide')),
  );
}

// What was found on it, under the bar so that the bar stays put.
function wordsCard(shot) {
  const words = shot.items.filter((i) => i.word !== 'picture' && i.context !== 'picture');
  return card(
    words.flatMap((i) => [h('b', { style: 'font-size:18px' }, `${i.word}${times(i)} · ${severityTag(i.severity)[1]}`), i.snippet && h('span', {}, i.snippet)]),
    !words.length && h('span', {}, 'A picture was flagged here. The phone judged it revealing or explicit. No picture was saved or sent.'),
    // A line of the screen's own text, so a picture flag has some context.
    shot.items.filter((i) => i.nearby).map((i) => h('span', {}, `Text near the picture: ${i.nearby}`)),
  );
}

// About the whole entry the screen belongs to: what the phone made of it, and its score.
function aboutEntry(data, event, open) {
  const tag = severityTag(event.severity);
  const picture = event.context === 'picture';
  const moved = event.listed != null && severityTag(event.listed)[1] !== tag[1];
  return [
    picture ? muted('Swimwear and underwear, such as in a shop, can set off a picture flag.')
      : card(
        h('b', {}, { likely: 'Context looks explicit', harmless: 'Context may be harmless', unclear: 'Context is unclear', site: 'The website is a known adult site' }[event.context] ?? 'Context was not judged'),
        muted(moved ? `Counted as ${tag[1]}, not ${severityTag(event.listed)[1]}. It still shows here.`
          : 'The phone’s own guess. It never hides a match, but it can count it higher or lower.'),
        open && event.where && muted(`On screen: ${event.where}`)),
    event.screens?.length && muted(`The score below covers all ${event.screens.length + 1} screens recorded together, so it can be higher than this one.`),
    ...formulaCards(event, open),
    muted('A word on screen does not show intent. At most 8 words each side. Numbers, email addresses and password-like text show as [number], [email] or [hidden]. Pictures of the screen are only checked on the device, never stored or sent. A flagged picture keeps one short line of text from its screen.'),
  ];
}

function markFine(data, events) {
  const fine = { fineAt: serverTimestamp(), fineBy: auth.currentUser.uid };
  return attempt(Promise.all(events.map((e) => updateDoc(doc(db, 'users', data.uid, e.held ? 'held' : 'events', e.id), fine))));
}

// Every flagged screen of one day on one bar, opened on the flag that was tapped.
function flagScreen(data, id) {
  const tapped = record(data).find((e) => e.id === id);
  if (!tapped) return [muted('This entry is no longer in the record.')];
  noteOpened(id);
  const shots = shotsOn(data, midnight(tapped.at));
  const groups = sessions(shots);
  const sessionOf = (shot) => groups.find((group) => group.includes(shot));
  let at = shots.findIndex((s) => s.id === state.shot);
  if (at < 0) at = shots.indexOf(worstOf(shots.filter((s) => s.event.id === id)));

  const preview = h('div', { class: 'group' });
  const found = h('div', { class: 'group' });
  const rate = FEEDBACK ? h('div', { class: 'group' }) : null;
  const fine = h('div', { class: 'group' });
  const about = h('div', { class: 'group' });
  const marks = shots.map((s, i) => h('i', { class: `mark ${severityTag(s.severity)[0]}`, style: `left:${shots.length > 1 ? (i / (shots.length - 1)) * 100 : 50}%` }));
  const place = (i) => (shots.length > 1 ? (i / (shots.length - 1)) * 100 : 50);
  const bands = groups.map((group) => {
    const first = shots.indexOf(group[0]);
    const half = shots.length > 1 ? 45 / (shots.length - 1) : 50;
    const from = Math.max(0, place(first) - half);
    return h('i', { class: 'band', style: `left:${from}%;width:${Math.min(100, place(first + group.length - 1) + half) - from}%` });
  });
  const labels = h('div', { class: 'labels' });
  const count = h('b', { 'aria-live': 'polite' });
  // The marks can be tapped or dragged; the slider below does the same for keyboards and screen readers.
  const scrub = (event) => {
    const box = slider.getBoundingClientRect();
    const share = Math.min(1, Math.max(0, (event.clientX - box.left) / box.width));
    show(Math.round(share * (shots.length - 1)));
  };
  const slider = input({ type: 'range', min: '0', max: String(shots.length - 1), step: '1', 'aria-label': 'Move through the flagged screens', oninput: (event) => show(Number(event.target.value)) });

  function show(next) {
    at = Math.max(0, Math.min(shots.length - 1, next));
    const shot = shots[at];
    const group = sessionOf(shot);
    // One tap shows the whole day, so each session does not need its own.
    const key = midnight(shot.at);
    const open = state.open.has(key);
    state.shot = shot.id;
    noteOpened(shot.event.id);
    slider.value = String(at);
    slider.setAttribute('aria-valuetext', `${severityTag(shot.severity)[1]}, ${inApp(shot.event)}, ${clock(shot.at)}`);
    count.textContent = `${at + 1} of ${shots.length}`;
    marks.forEach((mark, i) => mark.classList.toggle('on', i === at));
    bands.forEach((band, i) => band.classList.toggle('on', groups[i] === group));
    // Session times along the bar, the current one first, leaving out any that would overlap it.
    const taken = [];
    const focused = [...labels.children].find((b) => b === document.activeElement)?.textContent;
    labels.replaceChildren(...[group, ...groups.filter((g) => g !== group)].map((g) => {
      const x = (place(shots.indexOf(g[0])) + place(shots.indexOf(g.at(-1)))) / 2;
      if (taken.some((other) => Math.abs(other - x) < 22)) return null;
      taken.push(x);
      return h('button', { type: 'button', class: g === group ? 'on' : '', style: `left:${x}%;transform:translateX(-${x}%)`, onclick: () => show(shots.indexOf(worstOf(g))) }, clock(g[0].at));
    }).filter(Boolean));
    preview.replaceChildren(screenCard(data, shot, open, () => {
      if (open) state.open.delete(key); else state.open.add(key);
      show(at);
      preview.querySelector('button')?.focus();
    }, shots.some((x) => x.event.site)));
    [...labels.children].find((b) => b.textContent === focused)?.focus();
    found.replaceChildren(...(open ? [wordsCard(shot)] : []));
    rate?.replaceChildren(feedback(data, shot.event));
    about.replaceChildren(...aboutEntry(data, shot.event, open).filter(Boolean));
    const flagged = [...new Set(group.map((s) => s.event))];
    const unmarked = flagged.filter((e) => !e.fineAt);
    const single = flagged.length === 1;
    fine.replaceChildren(!unmarked.length ? muted('Marked as fine. It stays in the record.')
      : button(single ? 'This was fine' : `The ${clock(group[0].at)} session was fine (${group.length} screens)`, () => {
        if (!single && !confirm(`Mark all ${group.length} screens from the ${clock(group[0].at)} session as fine? This cannot be undone.`)) return;
        markFine(data, unmarked);
      }, 'outlined'));
  }
  show(at);

  const day = dayName(tapped.at);
  return [
    h('h1', {}, `Flagged ${day === 'Today' || day === 'Yesterday' ? day.toLowerCase() : day}`),
    muted(`${shots.length} flagged screen${shots.length === 1 ? '' : 's'} in ${groups.length} session${groups.length === 1 ? '' : 's'}.`
      + (shots.length > 1 ? ' Screens less than 10 minutes apart are one session.' : '')),
    preview,
    shots.length > 1 && card(
      h('div', { class: 'scrub', onpointerdown: scrub, onpointermove: (event) => { if (event.buttons) scrub(event); } }, bands, marks),
      slider,
      labels,
      h('div', { class: 'steps' },
        h('button', { type: 'button', class: 'step', 'aria-label': 'Earlier screen', onclick: () => show(at - 1) }, '‹'),
        count,
        h('button', { type: 'button', class: 'step', 'aria-label': 'Later screen', onclick: () => show(at + 1) }, '›'))),
    found,
    rate,
    fine,
    about,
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
  ['high', 'High', 'Also flags swimwear and underwear being worn, as Medium, when the screen has a word from the list. Wrong more often.'],
  ['medium', 'Medium', 'As High, but skips the faintest matches. Misses some swimwear and revealing pictures.'],
  ['low', 'Low', 'Only pictures that both checks on the device find explicit.'],
];

function pictureCard(data) {
  return card(
    h('b', {}, 'Picture checking'),
    PICTURE_LEVELS.map(([key, label, about]) => h('label', { class: 'option' },
      h('input', {
        type: 'radio', name: 'pictures', checked: data.pictureLevel === key && 'checked',
        onchange: () => attempt(setDoc(doc(db, 'users', data.uid, 'settings', 'pictures'),
          { level: key, by: auth.currentUser.uid, updatedAt: serverTimestamp() })),
      }),
      h('span', {}, h('b', {}, label), h('span', { class: 'muted' }, about)))),
    muted('A picture on a screen with no word from the list counts only when the phone is very sure. Also re-judges picture flags already recorded. It cannot add ones that were never saved, and alerts already sent stay sent.'),
  );
}

const severityOf = (data, word) => data.words.get(word) ?? baseWords.get(word) ?? 0;
const setWord = (data, word, severity) => setDoc(doc(db, 'users', data.uid, 'words', word), { severity, by: auth.currentUser.uid, updatedAt: serverTimestamp() });
const dismiss = (data, word) => deleteDoc(doc(db, 'users', data.uid, 'suggestions', word));
const wordPage = (data, word) => go(`#/person/${data.uid}/word/${encodeURIComponent(word)}`);
const levelTag = (n) => h('span', { class: `tag ${['off', 'low', 'medium', 'high'][n]}` }, LEVELS[n]);
const wordRow = (data, word) => h('button', { type: 'button', class: 'row', onclick: wordPage(data, word) },
  levelTag(level(severityOf(data, word))), h('span', { class: 'words' }, h('b', {}, word)), h('span', { class: 'muted' }, '›'));

// The list is explicit, so no word shows until the partner searches for it or opens its group.
function wordsScreen(data) {
  const name = nameOf(data);
  const find = input({ id: 'find', placeholder: 'Find a word', value: state.find, oninput: (e) => { state.find = e.target.value.toLowerCase(); render(); } });
  const words = [...new Set([...data.words.keys(), ...baseWords.keys()])];
  const found = state.find ? words.filter((w) => w.includes(state.find)) : [];
  const saved = state.saved?.uid === data.uid && state.saved;
  return [
    h('h1', {}, 'Words and weights'),
    saved && card(h('b', {}, 'Saved'), button('Undo', () => { state.saved = null; attempt(setWord(data, saved.word, saved.before)); render(); }, 'quiet')),
    data.suggestions.map((s, i) => card(
      h('b', {}, `${name} suggests a change${data.suggestions.length > 1 ? ` (${i + 1} of ${data.suggestions.length})` : ''}`),
      muted('The word stays hidden until you open it.'),
      button('Review', wordPage(data, s.id)),
    )),
    find,
    state.find ? [found.map((w) => wordRow(data, w)), !found.length && muted('No word matches.')] : [
      muted('Words stay hidden until you open a group.'),
      [3, 2, 1, 0].map((n) => {
        const group = words.filter((w) => level(severityOf(data, w)) === n);
        if (!group.length) return null;
        const shown = state.group === n;
        return [h('button', { type: 'button', class: 'row', 'aria-expanded': String(shown), onclick: () => { state.group = shown ? null : n; render(); } },
          levelTag(n), h('span', { class: 'words' }, h('b', {}, `${group.length} word${group.length === 1 ? '' : 's'}`)), h('span', { class: 'muted' }, shown ? 'Hide' : 'Show')),
        shown && group.map((w) => wordRow(data, w))];
      }),
    ],
    button('Add a word', () => {
      const word = prompt('Word or short phrase')?.trim().toLowerCase();
      if (!word) return;
      // A slash or a comma cannot be stored as a word.
      if (word.length > 40 || /[/,]/.test(word)) return say('Enter a word or short phrase.');
      location.hash = `#/person/${data.uid}/word/${encodeURIComponent(word)}`;
    }, 'outlined'),
  ];
}

// One word. Nothing changes until it is saved.
function wordScreen(data, word) {
  const name = nameOf(data);
  const suggestion = data.suggestions.find((s) => s.id === word);
  const known = data.words.has(word) || baseWords.has(word);
  const before = severityOf(data, word);
  const now = known ? level(before) : null;
  const chosen = state.choice?.word === word ? state.choice.level : suggestion ? level(suggestion.severity) : now ?? 2;
  const done = () => { state.choice = null; location.hash = `#/person/${data.uid}/words`; };
  return [
    h('h1', {}, known ? 'Change a word' : 'Add a word'),
    card(h('b', { style: 'font-size:18px' }, word),
      muted([now != null && `Now: ${LEVELS[now]}.`, suggestion && `${name} suggests: ${LEVELS[level(suggestion.severity)]}.`].filter(Boolean).join(' ')),
      suggestion?.reason && muted(`"${suggestion.reason}"`)),
    card([3, 2, 1, 0].map((n) => h('label', { class: 'option' },
      h('input', { type: 'radio', name: 'level', checked: n === chosen && 'checked', onchange: () => { state.choice = { word, level: n }; } }),
      h('span', {}, h('b', {}, LEVELS[n]))))),
    muted('Nothing changes until you save.'),
    button('Save', () => {
      const picked = state.choice?.word === word ? state.choice.level : chosen;
      // The same level keeps the exact weight it had.
      const severity = known && picked === now ? before : LEVEL_SEVERITY[picked];
      state.saved = known ? { uid: data.uid, word, before } : null;
      attempt(setWord(data, word, severity).then(() => suggestion && dismiss(data, word)));
      done();
    }),
    suggestion && button('Keep it as it is', () => { attempt(dismiss(data, word)); done(); }, 'outlined'),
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

function installScreen() {
  const steps = guide();
  const alertsOn = globalThis.Notification?.permission === 'granted';
  return [
    back('Account', '#/account'),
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
    row('People and sharing', 'Who sees whom', { onclick: go('#/sharing') }),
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
  const [section = '', uid, page = '', id] = route();
  const user = auth.currentUser;
  const data = state.people.get(uid);
  if (section === '' || section === 'people') state.from = section;
  let parts;
  if (!user) parts = signInScreen();
  else if (section === 'people') parts = peopleScreen();
  else if (section === 'sharing') parts = sharingScreen();
  else if (section === 'account') parts = accountScreen();
  else if (section === 'install') parts = installScreen();
  else if (section === 'person' && data) {
    markSeen(uid);
    const pages = {
      flag: () => flagScreen(data, id), help: () => helpScreen(data, id), missing: missingScreen, requests: () => requestsScreen(data),
      devices: () => devicesScreen(data), words: () => wordsScreen(data), word: () => wordScreen(data, decodeURIComponent(id)), alerts: () => alertsScreen(data),
    };
    const parent = page === 'word' ? 'words' : ['missing', 'devices', 'words', 'alerts'].includes(page) ? 'settings' : '';
    parts = pages[page]
      ? [back(parent === 'words' ? 'Words' : nameOf(data), `#/person/${uid}${parent && `/${parent}`}`), pages[page]()]
      : personScreen(data, page);
  } else parts = homeScreen();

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
  const tab = section === 'people' ? 'people' : ['account', 'sharing', 'install'].includes(section) ? 'account'
    : section === 'person' && state.from === 'people' ? 'people' : '';
  $('tabs').replaceChildren(...[['', 'Home'], ['people', 'People'], ['account', 'Account']].map(([key, label]) => h('button', {
    type: 'button', 'aria-current': key === tab && 'page', onclick: () => { location.hash = `#/${key}`; },
  }, label)));
}

addEventListener('hashchange', () => { state.shot = null; state.open.clear(); state.choice = null; if (!location.hash.endsWith('/words')) state.saved = null; render(); });
// Durations such as "not covered for" move on by themselves.
setInterval(() => { if (auth.currentUser && !document.hidden) render(); }, 60000);

onAuthStateChanged(auth, async (user) => {
  stops.forEach((stop) => stop());
  stops = [];
  state.people.forEach((p) => p.stops.forEach((stop) => stop()));
  state.people.clear();
  state.partners = [];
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
  stops.push(onSnapshot(collection(db, 'users', user.uid, 'partners'), (partners) => {
    state.partners = partners.docs.filter((p) => !p.data().removedAt).map((p) => ({ id: p.id, email: p.data().email }));
    render();
  }, failed));
  if (globalThis.Notification?.permission === 'granted') registerPush().catch(() => {});
});
