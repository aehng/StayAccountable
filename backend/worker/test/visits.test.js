import { test } from 'node:test';
import assert from 'node:assert/strict';
import { PRESETS, decide, presetOf, qualifies } from '../src/visits.js';

test('every level boundary of each preset', () => {
  assert.equal(qualifies('strict', [4]), null);
  assert.equal(qualifies('strict', [5]), 'single');
  assert.equal(qualifies('strict', [1, 1]), null);
  assert.equal(qualifies('strict', [1, 1, 1]), 'count');
  assert.equal(qualifies('balanced', [7]), null);
  assert.equal(qualifies('balanced', [8]), 'single');
  assert.equal(qualifies('balanced', [5, 5]), null);
  assert.equal(qualifies('balanced', [5, 5, 4, 4]), null);
  assert.equal(qualifies('balanced', [5, 7, 5]), 'count');
  assert.equal(qualifies('relaxed', [8, 8, 8, 8]), null);
  assert.equal(qualifies('relaxed', [9]), 'single');
  assert.deepEqual(Object.keys(PRESETS), ['strict', 'balanced', 'relaxed']);
});

test('the daily summary takes screens that did not alert, on Low only high ones', () => {
  assert.equal(decide('balanced', [4]).what, 'none');
  assert.equal(decide('balanced', [5]).what, 'day');
  assert.equal(decide('relaxed', [8]).what, 'day');
  assert.equal(decide('relaxed', [7]).what, 'none');
  assert.equal(decide('off', [10]).what, 'off');
});

test('after an alert only a higher score alerts again, and the rest are counted', () => {
  const first = decide('balanced', [9]);
  assert.equal(first.what, 'now');
  const same = decide('balanced', [9, 9], first.told);
  assert.equal(same.what, 'more');
  const low = decide('balanced', [9, 9, 2], same.told);
  assert.deepEqual(low.told, { top: 9, more: 2, moreTop: 9 });
  const higher = decide('balanced', [9, 9, 2, 10], low.told);
  assert.deepEqual([higher.what, higher.why, higher.told.top, higher.told.more], ['now', 'higher', 10, 2]);
});

test('a partner with no preset gets only the most explicit, unless every level was set to never', () => {
  assert.equal(presetOf({}), 'relaxed');
  assert.equal(presetOf({ alerts: { high: 0, medium: 2, low: 2 } }), 'relaxed');
  assert.equal(presetOf({ alerts: { high: 2, medium: 2, low: 2 } }), 'off');
  assert.equal(presetOf({ preset: 'strict', alerts: { high: 2, medium: 2, low: 2 } }), 'strict');
});

// The sample day on the mockup: [minute, app, score].
const DAY = [[485, 'Messages', 2], [552, 'News', 7], [750, 'Shop', 9], [751, 'Shop', 8], [754, 'Shop', 8], [900, 'Photos', 5],
  [1040, 'Forum', 4], [1360, 'Browser', 10], [1361, 'Browser', 10], [1363, 'Browser', 9]];

function replay(preset) {
  const visits = new Map();
  return DAY.map(([minute, app, score]) => {
    let visit = visits.get(app);
    if (!visit || minute - visit.last >= 5) visits.set(app, visit = { scores: [], told: undefined });
    visit.last = minute;
    visit.scores.push(score);
    const next = decide(preset, visit.scores, visit.told);
    visit.told = next.told;
    return next.what;
  });
}

test('the sample day alerts 4 times when strict, and twice when balanced or relaxed', () => {
  const alerts = (preset) => replay(preset).filter((what) => what === 'now').length;
  assert.deepEqual([alerts('strict'), alerts('balanced'), alerts('relaxed')], [4, 2, 2]);
  assert.deepEqual(replay('balanced'), ['none', 'day', 'now', 'more', 'more', 'day', 'none', 'now', 'more', 'more']);
});
