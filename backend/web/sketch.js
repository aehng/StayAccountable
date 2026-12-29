// Reads the phone's drawing of a screen (engine/Sketch.kt): `~`, the screen's height over its width in sixteenths,
// then five characters to a block on a grid of 64 by 128: left, top, width, height and what sat there.
const CODE = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';
export const PICTURE = 12, BUTTON = 13, FIELD = 14, CARD = 15, PLAIN = -1;

/** Where a word sat: four characters on a grid of 64 by 64, returned on the grid of the blocks. */
export function spotOf(four) {
  if (four?.length !== 4) return null;
  const [x, y, w, h] = [...four].map((c) => CODE.indexOf(c));
  return Math.min(x, y, w, h) < 0 ? null : { x, y: y * 2, w: w + 1, h: (h + 1) * 2 };
}

function blockOf(five) {
  const digits = [...five].map((c) => CODE.indexOf(c));
  if (digits.includes(-1)) return null;
  let value = digits.reduce((sum, d) => sum * 64 + d, 0);
  const take = (size) => { const part = value % size; value = Math.floor(value / size); return part; };
  const kind = take(16), h = take(128) + 1, w = take(64) + 1, y = take(128);
  return { x: value, y, w, h, kind };
}

export function sketchOf(sketch) {
  if (!sketch) return null;
  if (sketch[0] === '~') {
    const blocks = (sketch.slice(2).match(/.{5}/g) ?? []).map(blockOf).filter(Boolean);
    return { tall: CODE.indexOf(sketch[1]) / 16, blocks };
  }
  // Saved before blocks had kinds.
  const blocks = (sketch.slice(1).match(/.{4}/g) ?? []).map(spotOf).filter(Boolean);
  return { tall: CODE.indexOf(sketch[0]) / 16, blocks: blocks.map((b) => ({ ...b, kind: PLAIN })) };
}
