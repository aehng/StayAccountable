// Reads the phone's rough drawing of a screen (engine/Sketch.kt): a 64 by 64 grid, four characters to a block,
// led by one for the screen's height over its width in sixteenths.
const CODE = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';

export function spotOf(four) {
  if (four?.length !== 4) return null;
  const [x, y, w, h] = [...four].map((c) => CODE.indexOf(c));
  return Math.min(x, y, w, h) < 0 ? null : { x, y, w: w + 1, h: h + 1 };
}

export function sketchOf(sketch) {
  if (!sketch) return null;
  const blocks = (sketch.slice(1).match(/.{4}/g) ?? []).map(spotOf).filter(Boolean);
  return { tall: CODE.indexOf(sketch[0]) / 16, blocks };
}
