// The day's flagged screens, for a partner to move through. Kept the same as engine/Sessions.kt.

/** Flagged screens closer together than this are one session, whatever app they were in. */
export const GAP_MS = 10 * 60000;

/** [shots], oldest first, split where there is a gap of [GAP_MS] or more. */
export function sessions(shots) {
  const found = [];
  for (const shot of shots) {
    const last = found.at(-1);
    if (last && shot.at - last.at(-1).at < GAP_MS) last.push(shot);
    else found.push([shot]);
  }
  return found;
}

/**
 * The screens one entry holds. The first is the entry's own sketch; `screens` lists any later ones that
 * turned up something new, each with its sketch and the words first seen there.
 */
export function shotsOf(event) {
  const items = event.items?.length ? event.items : [{
    word: event.word, severity: event.severity, snippet: event.snippet, spot: event.spot, context: event.context, nearby: event.nearby, count: 1,
  }];
  const later = event.screens ?? [];
  const moved = new Set(later.flatMap((screen) => screen.words));
  const screens = [
    { at: event.at, sketch: event.sketch, items: items.filter((i) => !moved.has(i.word)) },
    ...later.map((screen) => ({ at: screen.at, sketch: screen.sketch, items: items.filter((i) => screen.words.includes(i.word)) })),
  ];
  // A screen left with nothing on it, its picture no longer counting, is not shown.
  const found = screens.filter((screen) => screen.items.length);
  const shown = found.length ? found : screens;
  return shown.map((screen, n) => ({
    ...screen,
    id: `${event.id}:${n}`,
    event,
    app: event.app,
    // An entry with one screen shows the score it was given, which counts everything on it.
    severity: shown.length === 1 ? event.severity : Math.max(0, ...screen.items.map((i) => i.severity)),
    picture: screen.items.length > 0 && screen.items.every((i) => i.word === 'picture' || i.context === 'picture'),
  }));
}
