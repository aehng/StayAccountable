import { test } from 'node:test';
import assert from 'node:assert/strict';
import { installGuide } from '../web/install.js';

const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Version/18.0 Mobile/15E148 Safari/604.1';
const ANDROID = 'Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36';
const MAC = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/18.0 Safari/605.1.15';

test('a phone browser is walked through adding to the home screen', () => {
  assert.equal(installGuide({ userAgent: IPHONE }).platform, 'iphone');
  assert.equal(installGuide({ userAgent: ANDROID }).platform, 'android');
  assert.equal(installGuide({ userAgent: MAC, touchPoints: 5 }).platform, 'iphone');
});

test('a computer, or the site already on the home screen, gets no walkthrough', () => {
  assert.equal(installGuide({ userAgent: MAC, touchPoints: 0 }), null);
  assert.equal(installGuide({ userAgent: IPHONE, standalone: true }), null);
  assert.equal(installGuide({ userAgent: ANDROID, standalone: true }), null);
});
