// The same rules as engine/.../Timeline.kt, so the web and the app draw the same week.
const BREAKS = new Set(['paused', 'access_lost', 'signed_out', 'service_stopped', 'notifications_off', 'force_stopped',
  'interrupted', 'reinstalled', 'phone_off', 'no_check_in', 'watch_only']);
const BACK = new Set(['monitoring', 'ok', 'checking_in', 'removed']);

/** Time in each app from `since` on, longest first. Same as engine/.../AppTotals.kt. */
export function appTotals(uses, since) {
  const totals = new Map();
  for (const { app, from, to } of uses) {
    if (to > since) totals.set(app, (totals.get(app) ?? 0) + to - Math.max(from, since));
  }
  return [...totals].sort((a, b) => b[1] - a[1]);
}

/** Spells without monitoring. `end` is null while one is still going on. */
export function breaks(moments) {
  // Each device has its own spells: activity on one says nothing about another.
  const devices = [...new Set(moments.map((m) => m.device ?? ''))];
  return devices.flatMap((device) => deviceBreaks(moments.filter((m) => (m.device ?? '') === device))
    .map((gap) => (device ? { ...gap, device } : gap))).sort((a, b) => a.start - b.start);
}

function deviceBreaks(moments) {
  const done = [];
  let open = null;
  const close = (at) => {
    if (open) done.push({ ...open, end: at });
    open = null;
  };
  for (const { id, at, severity, status, from } of [...moments].sort((a, b) => a.at - b.at)) {
    if (severity != null) close(at);
    else if (status === 'checking_in' && from != null) {
      // The whole quiet spell, so the open entry for it is dropped.
      if (open?.status === 'no_check_in') open = null;
      done.push({ id, status, start: from, end: at });
    } else if (BACK.has(status)) close(at);
    else if (!BREAKS.has(status)) continue;
    else if (status === 'no_check_in') open = { id, status, start: from ?? at, end: null };
    else if (from != null) done.push({ id, status, start: from, end: at });
    else if (!open) open = { id, status, start: at, end: null };
  }
  if (open) done.push(open);
  return done;
}

/** Seven days in local time, oldest first, with each mark as fractions of its day. */
export function week(moments, now) {
  const gaps = breaks(moments);
  // Known only when the oldest entry is monitoring starting: otherwise older ones may have been cleared away.
  const oldest = moments.reduce((a, b) => (a == null || b.at < a.at ? b : a), null);
  const since = oldest && oldest.severity == null && oldest.status === 'monitoring' ? oldest.at : null;
  const today = new Date(now);
  const midnight = (back) => new Date(today.getFullYear(), today.getMonth(), today.getDate() - back).getTime();
  return [6, 5, 4, 3, 2, 1, 0].map((back) => {
    const start = midnight(back);
    const end = midnight(back - 1);
    const part = (time) => (time - start) / (end - start);
    const marks = gaps.flatMap((gap) => {
      const from = Math.max(gap.start, start);
      const to = Math.min(gap.end ?? now, end);
      return from < to ? [{ id: gap.id, from: part(from), to: part(to), severity: null }] : [];
    });
    const flags = moments.filter((m) => m.severity != null && m.at >= start && m.at < end)
      .map((m) => ({ id: m.id, from: part(m.at), to: part(m.at), severity: m.severity }))
      .sort((a, b) => a.from - b.from);
    // Covered only between `from` and `to`: not before the record starts, nor in time still to come.
    const clamp = (value, max) => Math.min(Math.max(value, 0), max);
    const to = clamp(part(now), 1);
    const from = !moments.length ? to : since == null ? 0 : clamp(part(since), to);
    return { start, marks: [...marks, ...flags], from, to };
  });
}
