import assert from 'node:assert/strict';
import { test } from 'node:test';
import { sketchOf, spotOf } from '../web/sketch.js';

test('a sketch decodes as the phone encodes it', () => {
  // Height over width of 2, then one block at cell 10,10 that is 20 wide and 3 tall.
  assert.deepEqual(sketchOf('gKKTC'), { tall: 2, blocks: [{ x: 10, y: 10, w: 20, h: 3 }] });
  assert.deepEqual(spotOf('KKTC'), { x: 10, y: 10, w: 20, h: 3 });
});

test('a missing or broken sketch draws nothing', () => {
  assert.equal(sketchOf(undefined), null);
  assert.equal(sketchOf(''), null);
  assert.equal(spotOf('!!!!'), null);
  assert.equal(spotOf(undefined), null);
});
