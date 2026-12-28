export const SILENCE_MS = 3 * 60 * 60 * 1000;

const STOPPED = {
  paused: 'paused monitoring',
  access_lost: 'turned off the screen access that monitoring needs',
  signed_out: 'signed out',
  service_stopped: 'stopped the monitoring service',
  notifications_off: 'turned off notifications',
};

/** The notification for an event that means monitoring stopped, or null. */
export function statusAlert(event, person, deviceName) {
  const what = event.kind === 'status' ? STOPPED[event.status] : undefined;
  if (!what) return null;
  return { title: `${person} ${what}`, body: `On ${deviceName}.` };
}

/** Being quiet is normal in these states. A signed-out person was already reported. */
export const isExpectedQuiet = (state) => state === 'signed_out' || state === 'shut_down';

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
