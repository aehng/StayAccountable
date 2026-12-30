// A partner's picture level applies to flags already recorded, from the score each one kept. Pictures that
// scored under the level in use at the time were never recorded. The phone app does the same (ui/Rejudge.kt).
import { score } from './formula.js';

const FROM = { high: 0.2, medium: 0.3, low: 0.9 };
// Affection words alone say nothing about a picture. Kept the same as ImageCheck.supports.
const AFFECTION = new Set(['kiss', 'flirt', 'romance']);

// A faint picture counts only when words backed it up. Older records do not say, so their own words decide.
const backed = (event, items, picture) => picture.supported ?? (items?.some((i) => i !== picture && !AFFECTION.has(i.word)) ?? false);

/** The flag as it counts at [level], or null if nothing on it counts any more. The record itself is not changed. */
export function rejudge(event, level) {
  if (event.kind !== 'detection') return event;
  const items = event.items?.length ? event.items : null;
  const picture = items ? items.find((i) => i.context === 'picture') : event.context === 'picture' ? event : null;
  if (typeof picture?.score !== 'number') return event;
  const faint = picture.score < 0.9;
  const out = picture.score < (FROM[level] ?? FROM.high) || (faint && !backed(event, items, picture));
  const severity = out ? null : faint ? 5 : 9;
  // A quiet one was saved while under the level: it counts for nothing until a level takes it in.
  if (severity === picture.severity && !picture.quiet) return event;
  if (!items) return severity === null ? null : { ...event, severity, quiet: false };
  const left = items.flatMap((i) => (i !== picture ? [i] : severity === null ? [] : [{ ...i, severity, quiet: false }]));
  if (!left.length) return null;
  const judged = { ...event, items: left, severity: score(left) };
  if (severity !== null) return { ...judged, quiet: false, picture: judged.word !== 'picture' };
  const screens = event.screens?.map((s) => ({ ...s, words: s.words.filter((w) => w !== 'picture') })).filter((s) => s.words.length);
  return { ...judged, picture: false, ...(screens && { screens }) };
}
