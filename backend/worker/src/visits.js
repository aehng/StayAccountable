// Flagged screens in the same app (and website, where the phone knows it) on one device, less than
// five minutes apart, are one visit. Each partner's preset says when a visit is worth an alert.
export const GAP_MS = 5 * 60 * 1000;

// single: one screen scoring this much. count: this many screens scoring at least floor.
export const PRESETS = {
  strict: { single: 5, count: 3, floor: 0 },
  balanced: { single: 9, count: 3, floor: 5 },
  relaxed: { single: null, count: 2, floor: 9 },
};
// A screen that did not alert anyone is in the daily summary from this score.
export const SUMMARY_FROM = 5;

/** A partner who had every level set to never, before presets, keeps flag alerts off. */
export function presetOf(partner) {
  if (partner?.preset === 'off' || PRESETS[partner?.preset]) return partner.preset;
  const old = partner?.alerts;
  return old && old.high === 2 && old.medium === 2 && old.low === 2 ? 'off' : 'balanced';
}

/** Why a visit with these screen scores is worth an alert: 'single', 'count' or null. */
export function qualifies(preset, scores) {
  const rule = PRESETS[preset];
  if (rule.single !== null && scores.some((s) => s >= rule.single)) return 'single';
  return scores.filter((s) => s >= rule.floor).length >= rule.count ? 'count' : null;
}

/**
 * What one new screen means for one partner. [scores] are the visit's screens including this one, and
 * [told] what this partner has been told about the visit, or nothing. Returns what to do ('now' to
 * alert, 'more' for the follow-up, 'day' for the daily summary, 'none' to only record, 'off'), why an
 * alert was due, and what has now been told.
 */
export function decide(preset, scores, told) {
  const score = scores.at(-1);
  if (preset === 'off') return { what: 'off', told };
  if (told) {
    if (score > told.top) return { what: 'now', why: 'higher', told: { ...told, top: score } };
    return { what: 'more', told: { ...told, more: told.more + 1, moreTop: Math.max(told.moreTop, score) } };
  }
  const why = qualifies(preset, scores);
  if (why) return { what: 'now', why, told: { top: score, more: 0, moreTop: 0 } };
  return { what: score >= SUMMARY_FROM ? 'day' : 'none', told };
}
