import { test } from 'node:test';
import assert from 'node:assert/strict';
import { statusAlert, isExpectedQuiet, SILENCE_MS } from '../src/alerts.js';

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
