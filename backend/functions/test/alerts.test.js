const { test } = require('node:test');
const assert = require('node:assert/strict');
const { statusAlert, silenceAction, SILENCE_MS } = require('../alerts');

const H = 3600e3;

test('each way monitoring stops produces a message naming the person and device', () => {
  for (const status of ['paused', 'access_lost', 'signed_out', 'service_stopped', 'notifications_off']) {
    const mail = statusAlert({ kind: 'status', status }, 'sam@example.com', 'Phone');
    assert.match(mail.subject, /sam@example\.com/);
    assert.match(mail.text, /Phone/);
  }
});

test('detections and healthy status changes do not send an alert', () => {
  assert.equal(statusAlert({ kind: 'detection', word: 'cat' }, 'sam', 'Phone'), null);
  assert.equal(statusAlert({ kind: 'status', status: 'monitoring' }, 'sam', 'Phone'), null);
});

test('silence is three hours', () => assert.equal(SILENCE_MS, 3 * H));

test('a quiet device is alerted once, then announced when it returns', () => {
  const now = 100 * H;
  assert.equal(silenceAction({ lastSeen: now - 2 * H }, undefined, now), null);
  assert.equal(silenceAction({ lastSeen: now - 4 * H }, undefined, now), 'silent');
  assert.equal(silenceAction({ lastSeen: now - 5 * H }, { alertedLastSeen: now - 5 * H }, now), null);
  assert.equal(silenceAction({ lastSeen: now - H }, { alertedLastSeen: now - 9 * H }, now), 'returned');
});

test('a device that was signed out on purpose is not also reported as silent', () => {
  assert.equal(silenceAction({ lastSeen: 0, state: 'signed_out' }, undefined, 100 * H), null);
});

test('a computer that was shut down normally is not reported as silent', () => {
  assert.equal(silenceAction({ lastSeen: 0, state: 'shut_down' }, undefined, 100 * H), null);
});
