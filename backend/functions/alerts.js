'use strict';

const SILENCE_MS = 3 * 60 * 60 * 1000;

const STOPPED = {
  paused: 'paused monitoring',
  access_lost: 'turned off the screen access that monitoring needs',
  signed_out: 'signed out',
  service_stopped: 'stopped the monitoring service',
  notifications_off: 'turned off notifications',
};

/** The message for an event that means monitoring stopped, or null. */
function statusAlert(event, person, deviceName) {
  const what = event.kind === 'status' ? STOPPED[event.status] : undefined;
  if (!what) return null;
  return {
    subject: `StayAccountable: ${person} ${what}`,
    text: `${person} ${what} on ${deviceName}.`,
  };
}

/** What a sweep should do about one device: 'silent', 'returned' or nothing. */
function silenceAction(device, serverState, now) {
  const alerted = serverState?.alertedLastSeen;
  const quiet = now - device.lastSeen > SILENCE_MS;
  if (alerted !== undefined && device.lastSeen > alerted) return quiet ? 'silent' : 'returned';
  if (!quiet || alerted === device.lastSeen || device.state === 'signed_out') return null;
  return 'silent';
}

module.exports = { statusAlert, silenceAction, SILENCE_MS };
