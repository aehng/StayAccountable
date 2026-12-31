import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { PRESETS, arithmetic, presetOf, rule, score, why } from '../web/formula.js';
import { presetOf as workerPresetOf } from '../worker/src/visits.js';

const cases = readFileSync(new URL('../../spec/formula-cases.tsv', import.meta.url), 'utf8').split(/\r?\n/).filter(Boolean).map((line) => {
  const [items, words] = line.split('\t');
  return [items.split(',').map((i) => ({ severity: parseInt(i, 10), context: i.endsWith('h') ? 'harmless' : undefined, health: i.endsWith('m') })), words];
});

test('the arithmetic shown matches every case', () => {
  for (const [parts, words] of cases) assert.equal(arithmetic(parts), words);
  assert.equal(score(cases[4][0]), 7);
});

test('each result is explained', () => {
  for (const what of ['now', 'more', 'day', 'none', 'off']) assert.ok(why({ what, preset: 'balanced' }).length > 20, what);
  assert.match(why({ what: 'now', preset: 'strict', why: 'single' }), /5 or more/);
  for (const [preset] of PRESETS) assert.ok(rule(preset));
});

test('the web reads a partner preset as the server does', () => {
  for (const link of [{}, { preset: 'strict' }, { preset: 'x' }, { alerts: { high: 2, medium: 2, low: 2 } }, { alerts: { high: 0 } }]) {
    assert.equal(presetOf(link), workerPresetOf(link), JSON.stringify(link));
  }
});
