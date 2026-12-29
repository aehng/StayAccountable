import { test } from 'node:test';
import assert from 'node:assert/strict';
import { statusAlert, detectionAlert, isExpectedQuiet, SILENCE_MS } from '../src/alerts.js';

test('each way monitoring stops produces a message naming the person and device', () => {
  for (const status of ['paused', 'access_lost', 'signed_out', 'service_stopped', 'notifications_off']) {
    const message = statusAlert({ kind: 'status', status }, 'sam@example.com', 'Phone');
    assert.match(message.title, /sam@example\.com/);
    assert.match(message.body, /Phone/);
  }
});

test('detections and healthy status changes do not send an alert', () => {
  assert.equal(statusAlert({ kind: 'detection', word: 'cat' }, 'sam', 'Phone'), null);
  assert.equal(statusAlert({ kind: 'status', status: 'monitoring' }, 'sam', 'Phone'), null);
});

test('silence is three hours', () => assert.equal(SILENCE_MS, 3 * 3600e3));

test('being quiet is expected after signing out or a normal shutdown', () => {
  assert.equal(isExpectedQuiet('signed_out'), true);
  assert.equal(isExpectedQuiet('shut_down'), true);
  assert.equal(isExpectedQuiet('ok'), false);
});

test('a picture flag is not called a word', () => {
  const picture = detectionAlert({ severity: 9, app: 'Chrome', context: 'picture' }, 'sam', 'Phone');
  assert.equal(picture.title, 'sam: revealing or explicit picture flagged');
  assert.match(picture.body, /in Chrome on Phone/);
  assert.equal(detectionAlert({ severity: 9, app: 'Chrome' }, 'sam').title, 'sam: flagged word recorded');
  assert.equal(detectionAlert({ severity: 9, app: 'Chrome', picture: true }, 'sam').title, 'sam: flagged words and a picture recorded');
});
