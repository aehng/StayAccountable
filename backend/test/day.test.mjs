import test from 'node:test';
import assert from 'node:assert/strict';
import { sessions, shotsOf } from '../web/day.js';

const M = 60000;

test('screens under 10 minutes apart are one session, whatever the app', () => {
  const shots = [{ at: 0, app: 'Chrome' }, { at: 9 * M, app: 'Reddit' }, { at: 19 * M, app: 'Chrome' }, { at: 20 * M, app: 'Chrome' }];
  assert.deepEqual(sessions(shots).map((s) => s.map((x) => x.at / M)), [[0, 9], [19, 20]]);
  assert.deepEqual(sessions([]), []);
});

test('an entry saved with one sketch is one screen at its own score', () => {
  const [shot, more] = shotsOf({ id: 'a', at: 5, severity: 7, word: 'w', snippet: 's', spot: 'ABCD', sketch: '~x' });
  assert.equal(more, undefined);
  assert.deepEqual([shot.id, shot.at, shot.sketch, shot.severity, shot.picture], ['a:0', 5, '~x', 7, false]);
  assert.deepEqual(shot.items.map((i) => [i.word, i.snippet, i.spot]), [['w', 's', 'ABCD']]);
});

test('later screens take their own words, sketch and level', () => {
  const items = [{ word: 'a', severity: 9 }, { word: 'b', severity: 5 }, { word: 'picture', severity: 2 }];
  const shots = shotsOf({ id: 'e', at: 1, severity: 10, sketch: '~1', items, screens: [{ at: 2, sketch: '~2', words: ['b'] }, { at: 3, sketch: '~3', words: ['picture'] }] });
  assert.deepEqual(shots.map((s) => [s.id, s.at, s.sketch, s.severity, s.picture, s.items.map((i) => i.word)]),
    [['e:0', 1, '~1', 9, false, ['a']], ['e:1', 2, '~2', 5, false, ['b']], ['e:2', 3, '~3', 2, true, ['picture']]]);
});

test('a picture alone is a picture screen', () => {
  assert.equal(shotsOf({ id: 'p', at: 1, severity: 5, word: 'picture', context: 'picture' })[0].picture, true);
});
