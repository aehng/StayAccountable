import assert from 'node:assert/strict';
import { test } from 'node:test';
import { sketchOf, spotOf } from '../web/sketch.js';

const CODE = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';
// Five characters as engine/Sketch.kt packs them.
const block = (x, y, w, h, kind) => {
  const value = (((x * 128 + y) * 64 + w - 1) * 128 + h - 1) * 16 + kind;
  return [24, 18, 12, 6, 0].map((shift) => CODE[Math.floor(value / 2 ** shift) % 64]).join('');
};

test('a sketch decodes as the phone encodes it', () => {
  const sketch = `~g${block(10, 20, 20, 6, 12)}${block(63, 127, 1, 1, 15)}${block(0, 0, 64, 9, 7)}`;
  assert.deepEqual(sketchOf(sketch), {
    tall: 2,
    blocks: [{ x: 10, y: 20, w: 20, h: 6, kind: 12 }, { x: 63, y: 127, w: 1, h: 1, kind: 15 }, { x: 0, y: 0, w: 64, h: 9, kind: 7 }],
  });
});

test('sketches saved before kinds still draw, and a spot sits on the same grid', () => {
  assert.deepEqual(sketchOf('gKKTC'), { tall: 2, blocks: [{ x: 10, y: 20, w: 20, h: 6, kind: -1 }] });
  assert.deepEqual(spotOf('KKTC'), { x: 10, y: 20, w: 20, h: 6 });
});

test('a missing or broken sketch draws nothing', () => {
  assert.equal(sketchOf(undefined), null);
  assert.equal(sketchOf(''), null);
  assert.equal(spotOf('!!!!'), null);
  assert.equal(spotOf(undefined), null);
  assert.deepEqual(sketchOf('~g!!!!!').blocks, []);
});
