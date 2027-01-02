export const SILENCE_MS = 3 * 60 * 60 * 1000;

const STOPPED = {
  paused: 'paused monitoring',
  access_lost: 'turned off the screen access that monitoring needs',
  signed_out: 'signed out',
  watch_only: 'stopped monitoring their phone',
  service_stopped: 'stopped the monitoring service',
  notifications_off: 'turned off notifications',
  // Breaks the phone notices only when it starts again.
  force_stopped: 'force-stopped the app',
  interrupted: 'had monitoring interrupted',
  reinstalled: 'reinstalled the app',
};

const duration = (ms) => (ms < 2 * 60 * 60 * 1000 ? `${Math.round(ms / 60000)} minutes` : `${Math.round(ms / 3600000)} hours`);

/** The notification for an event that means monitoring stopped, or null. */
export function statusAlert(event, person, deviceName) {
  if (event.kind === 'status' && event.status === 'allow_requested') {
    return {
      title: `${person} asks to leave ${event.site ? 'a website' : 'an app'} unread`,
      body: `${event.app}. Reason: ${event.reason || 'none given'}. Open StayAccountable to approve or decline.`,
    };
  }
  if (event.kind === 'status' && event.status === 'help') {
    // The message stays out of the notification, which can show on a locked screen.
    return { title: `${person} is asking for help`, body: 'Open StayAccountable to read it, and get in touch.' };
  }
  const what = event.kind === 'status' ? STOPPED[event.status] : undefined;
  if (!what) return null;
  const down = event.from ? `Monitoring was down for ${duration(event.at - event.from)}. ` : '';
  return { title: `${person} ${what}`, body: `${down}On ${deviceName}.` };
}

export const severityName = (severity) => (severity >= 8 ? 'High' : severity >= 5 ? 'Medium' : 'Low');

/** Never names the word: the partner reveals it in the app if they want to. */
export const detectionAlert = (event, person, deviceName) => ({
  title: `${person}: ${event.context === 'picture' ? 'revealing or explicit picture flagged' : event.context === 'site' ? 'adult website opened' : event.picture ? 'flagged words and a picture recorded' : 'flagged word recorded'}`,
  body: `Scored ${event.severity} of 10 (${severityName(event.severity)}) in ${event.app || 'an app'}${deviceName ? ` on ${deviceName}` : ''}. Open StayAccountable to review.`,
});

export const reminderAlert = (request, person) => ({
  title: `${person} is still waiting for your answer`,
  body: `They asked to leave ${request.name || 'something'} unread. Open StayAccountable to approve or decline.`,
});

/** What else was flagged in a visit after its alert, sent once when the visit ends. */
export const followUpAlert = (person, app, more, highest) => ({
  title: `${person}: ${more} more since then`,
  body: `Same app (${app || 'an app'}), highest ${highest} of 10. Open StayAccountable to see ${more === 1 ? 'it' : 'them'}.`,
});

/** One notification for everything saved up since yesterday. */
export function digestAlert(counts, person) {
  const part = (n, one) => (n ? `${n} ${one}${n === 1 ? '' : 's'}` : null);
  // Summaries saved before visits counted each level on its own.
  const flags = (counts.flags ?? 0) + (counts.high ?? 0) + (counts.medium ?? 0) + (counts.low ?? 0);
  const highest = counts.highest ? `, highest ${counts.highest} of 10` : '';
  const parts = [flags ? `${part(flags, 'flag')} that did not alert you${highest}` : null, part(counts.breaks, 'Missing spell')];
  return { title: `${person}: daily summary`, body: `${parts.filter(Boolean).join(', ')}. Open StayAccountable to review.` };
}

/** Being quiet is normal in these states. A signed-out person was already reported. */
export const isExpectedQuiet = (state) => state === 'signed_out' || state === 'shut_down' || state === 'watch_only';

export const silentAlert = (person, deviceName, since) => ({
  title: `No check-in from ${person}`,
  body: `${deviceName} has been quiet since ${since.toISOString().slice(0, 16).replace('T', ' ')} UTC. ` +
    'It may be off or offline, or the app may have been removed or stopped.',
});

export const returnedAlert = (person, deviceName) => ({
  title: `${person} is checking in again`,
  body: `${deviceName} is checking in again.`,
});

export const removedAlert = (person) => ({
  title: `You are no longer ${person}'s partner`,
  body: 'The partner link was removed. You will not get further alerts.',
});

export const deletedAlert = (person) => ({
  title: `${person} deleted their account`,
  body: 'Monitoring has ended.',
});
