import assert from 'node:assert/strict';
import test from 'node:test';
import { rejudge } from '../web/rejudge.js';
import { shotsOf } from '../web/day.js';

const alone = { id: 'a', kind: 'detection', context: 'picture', word: 'picture', severity: 5, score: 0.25, supported: true };
const mixed = {
  id: 'b', kind: 'detection', severity: 10, picture: true, sketch: 'x',
  items: [{ word: 'one', severity: 9 }, { word: 'picture', context: 'picture', severity: 5, score: 0.5 }],
  screens: [{ at: 2, sketch: 'y', words: ['picture'] }],
};

test('a picture under the level no longer counts, and comes back at a more sensitive one', () => {
  assert.equal(rejudge(alone, 'high'), alone);
  assert.equal(rejudge(alone, 'medium'), null);
  assert.equal(rejudge(alone, 'low'), null);
});

test('words stay when their picture drops out', () => {
  const judged = rejudge(mixed, 'low');
  assert.equal(judged.severity, 9);
  assert.equal(judged.picture, false);
  assert.deepEqual(judged.items.map((i) => i.word), ['one']);
  assert.equal(shotsOf(judged).length, 1);
  assert.equal(rejudge(mixed, 'medium'), mixed);
});

test('a first screen that held only the dropped picture is left off the bar', () => {
  const later = { ...mixed, screens: [{ at: 2, sketch: 'y', words: ['one'] }] };
  const shots = shotsOf(rejudge(later, 'low'));
  assert.deepEqual(shots.map((s) => s.sketch), ['y']);
});

test('a picture saved under the level comes back at a more sensitive one', () => {
  const quiet = { ...alone, quiet: true };
  assert.equal(rejudge(quiet, 'low'), null);
  assert.equal(rejudge(quiet, 'medium'), null);
  assert.equal(rejudge(quiet, 'high').severity, 5);
  const words = { id: 'c', kind: 'detection', word: 'one', severity: 9, items: [{ word: 'one', severity: 9 }, { word: 'picture', context: 'picture', severity: 5, score: 0.25, quiet: true }] };
  assert.equal(rejudge(words, 'low').severity, 9);
  const back = rejudge(words, 'high');
  assert.equal(back.severity, 10);
  assert.equal(back.picture, true);
});

test('an entry with no score is left as it was', () => {
  const old = { ...alone, score: undefined };
  assert.equal(rejudge(old, 'low'), old);
  assert.equal(rejudge({ kind: 'status' }, 'low').kind, 'status');
});

test('a faint picture with no words to back it up counts at no level, old records included', () => {
  for (const level of ['high', 'medium', 'low']) {
    assert.equal(rejudge({ ...alone, supported: false }, level), null);
    assert.equal(rejudge({ ...alone, supported: undefined }, level), null);
  }
  const mild = { ...mixed, items: [{ word: 'romance', severity: 2 }, { word: 'picture', context: 'picture', severity: 5, score: 0.5 }] };
  assert.deepEqual(rejudge(mild, 'high').items.map((i) => i.word), ['romance']);
  assert.equal(rejudge({ ...alone, supported: false, score: 0.95 }, 'low').severity, 9);
});
