import { test } from 'node:test';
import assert from 'node:assert/strict';
import { FEEDBACK, answerOf, pressed } from '../web/feedback.js';
import { rejudge } from '../web/rejudge.js';

test('asking about flags is off unless turned on', () => assert.equal(FEEDBACK, false));

test('each partner reads only their own answer', () => {
  const event = { labels: { pat: { right: false } } };
  assert.equal(answerOf(event, 'pat'), false);
  assert.equal(answerOf(event, 'lee'), null);
  assert.equal(answerOf({}, 'pat'), null);
});

test('an answer can be given, changed and cleared', () => {
  assert.equal(pressed(null, true), true);
  assert.equal(pressed(true, false), false);
  assert.equal(pressed(false, false), null);
});

test('an answer stays on a flag whose picture level is judged again', () => {
  const event = { kind: 'detection', context: 'picture', score: 0.95, severity: 5, labels: { pat: { right: true } } };
  assert.equal(answerOf(rejudge(event, 'high'), 'pat'), true);
});
