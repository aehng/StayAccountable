/** How to add this site to a phone's home screen, or null when that does not apply. */
export function installGuide({ userAgent, standalone = false, touchPoints = 0 }) {
  if (standalone) return null;
  // iPad Safari says it is a Mac; a Mac has no touch screen.
  if (/iPhone|iPad|iPod/.test(userAgent) || (/Macintosh/.test(userAgent) && touchPoints > 1)) {
    return {
      platform: 'iphone',
      why: 'iPhone only delivers notifications to sites on the home screen (iOS 16.4 or later).',
      steps: ['Tap the Share button.', 'Choose Add to Home Screen, then Add.', 'Open StayAccountable from the new icon and turn on notifications.'],
    };
  }
  if (/Android/.test(userAgent)) {
    return {
      platform: 'android',
      why: 'On the home screen it opens like an app.',
      steps: ['Open the browser menu (three dots).', 'Choose Add to Home screen or Install app.', 'Open StayAccountable from the new icon and turn on notifications.'],
    };
  }
  return null;
}
