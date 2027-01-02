// Puts a screen's score, and why a partner was or was not alerted, into words. The phone app has the same
// (engine/Formula.kt), and both pass spec/formula-cases.tsv.
export const PRESETS = [['relaxed', 'Low'], ['balanced', 'Medium'], ['strict', 'High'], ['off', 'Off']];

/** A partner who had every level set to never, before presets, has flag alerts off. As the server reads it. */
export function presetOf(link) {
  if (PRESETS.some(([key]) => key === link?.preset)) return link.preset;
  const old = link?.alerts;
  return old && old.high === 2 && old.medium === 2 && old.low === 2 ? 'off' : 'relaxed';
}

const strongest = (parts) => [...parts].sort((a, b) => b.severity - a.severity);
const counted = (ranked) => [ranked[0], ...ranked.slice(1).filter((p) => p.context !== 'harmless').slice(0, 2)];

/** The items strongest first, each with what it added to the score. */
export function roles(parts) {
  let n = 0;
  return strongest(parts).map((part, i) => {
    if (i === 0) return [part, 'strongest, counts in full'];
    if (part.context === 'harmless') return [part, 'adds nothing, it looks harmless'];
    n += 1;
    return [part, n === 1 ? 'second, counts half' : n === 2 ? 'third, counts a quarter' : 'adds nothing, only three count'];
  });
}

/** The most a screen can score when this is the strongest thing on it: the top of its level. As engine/Severity.kt. */
const ceiling = (strongest) => (strongest >= 8 ? 10 : strongest >= 5 ? 7 : 4);

// Words that do not make a suspicious picture High: health words, clothes and affection. As engine Severity.backsPicture.
const NOT_BACKING = new Set(['picture', 'kiss', 'flirt', 'romance', 'swimsuit', 'bikini', 'beachwear', 'lingerie', 'underwear', 'panties', 'bra', 'bras',
  'breast', 'breasts', 'nipple', 'nipples', 'vagina', 'vulva', 'clitoris', 'clit', 'penis', 'testicles', 'scrotum', 'anus', 'buttocks', 'sex',
  'intercourse', 'orgasm', 'orgasms', 'climax', 'erection', 'aroused', 'masturbation', 'masturbate', 'masturbating', 'vibrator', 'sex toys']);

const plain = (parts) => (parts.length
  ? Math.min(Math.floor(counted(strongest(parts)).reduce((sum, p, i) => sum + p.severity * (4 >> i), 0) / 4), parts.some((p) => p.health) ? 7 : ceiling(strongest(parts)[0].severity)) : 0);

/** A medium word and a suspicious picture on a screen that would otherwise be Medium. */
const together = (parts) => plain(parts) >= 5 && plain(parts) <= 7
  && parts.some((p) => p.context === 'picture' && p.severity >= 5)
  && parts.some((p) => p.severity >= 5 && p.severity <= 7 && p.context !== 'harmless' && p.word && !NOT_BACKING.has(p.word));

export function arithmetic(parts) {
  if (!parts.length) return '';
  const added = counted(strongest(parts));
  const top = added[0].severity;
  const quarters = added.reduce((sum, p, i) => sum + p.severity * (4 >> i), 0);
  const terms = added.map((p, i) => `${p.severity}${['', '÷2', '÷4'][i]}`).join(' + ');
  if (added.length === 1) return terms;
  const whole = Math.floor(quarters / 4);
  const held = parts.some((p) => p.health);
  const end = together(parts) ? ', raised to 8 because the words and the picture agree' : held && quarters > 28 ? ', held at 7 on a health or anatomy page' : quarters > 40 ? ', capped at 10'
    : quarters > ceiling(top) * 4 ? `, held at ${ceiling(top)} because nothing here is ${top < 5 ? 'Medium' : 'High'} by itself` : quarters % 4 ? `, rounded down to ${whole}` : '';
  return `${terms} = ${quarters / 4}${end}`;
}

export const score = (parts) => (together(parts) ? 8 : plain(parts));

export const context = (label) => ({
  likely: 'context looks explicit', harmless: 'context looks harmless', unclear: 'context is unclear', picture: 'picture check', site: 'known adult website',
}[label] ?? 'context not checked');

export const rule = (preset) => ({
  strict: 'Alert for anything worth a look: a screen scoring 5 or more, or 3 flagged screens of any score in one visit.',
  balanced: 'Alert for explicit screens, scoring 8 or more, and when a visit has 3 screens scoring 5 or more.',
  off: 'No alerts and no daily summary for flags. Everything is still in the record.',
}[preset] ?? 'Alert only for the most explicit screens, scoring 9 or more.');

export const VISITS = 'Screens in the same app, less than 5 minutes apart, are one visit. You get one alert for a visit, '
  + 'another only if it scores higher, and one follow-up when it ends. Other screens scoring 5 or more (8 or more on Low) go in the daily summary.';

/** What the server recorded on a flag, in words. */
export function why({ what, preset, why: reason }) {
  const name = PRESETS.find(([key]) => key === preset)?.[1] ?? 'Low';
  if (what === 'now') {
    if (reason === 'higher') return 'Alerted again: it scored higher than what you had already been alerted about.';
    if (reason === 'single') return `Alerted: a screen scored ${{ strict: 5, balanced: 8 }[preset] ?? 9} or more (${name}).`;
    return `Alerted: enough screens in one visit (${name}). ${rule(preset)}`;
  }
  if (what === 'more') return 'No alert of its own: you had already been alerted about this visit. It is counted in the follow-up when the visit ends.';
  if (what === 'day') return `No alert: it did not meet your ${name} rule. ${rule(preset)} It is in your daily summary.`;
  if (what === 'none') return `No alert: it did not meet your ${name} rule, so it is only recorded. ${rule(preset)}`;
  return 'No alert: your flag alerts were off.';
}
