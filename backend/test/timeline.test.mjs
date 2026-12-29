import test from 'node:test';
import assert from 'node:assert/strict';
import { appTotals, breaks, week } from '../web/timeline.js';

const H = 3600000;
const status = (id, s, at, from) => ({ id, at, status: s, from });

test('a break with a start and end is taken as reported', () => {
  assert.deepEqual(breaks([status('a', 'force_stopped', 6 * H, 5 * H)]), [{ id: 'a', status: 'force_stopped', start: 5 * H, end: 6 * H }]);
});

test('an instant break lasts until monitoring is seen again', () => {
  const found = breaks([status('a', 'access_lost', H), status('b', 'monitoring', 3 * H), status('c', 'access_lost', 8 * H)]);
  assert.deepEqual(found.map((b) => [b.id, b.start, b.end]), [['a', H, 3 * H], ['c', 8 * H, null]]);
  assert.equal(breaks([status('a', 'service_stopped', H), { id: 'f', at: 2 * H, severity: 8 }])[0].end, 2 * H);
});

test('checking in again replaces the open silence with the whole spell', () => {
  const found = breaks([status('a', 'no_check_in', 4 * H, H), status('b', 'checking_in', 7 * H, H)]);
  assert.deepEqual(found, [{ id: 'b', status: 'checking_in', start: H, end: 7 * H }]);
});

test('one device being active does not end another\'s spell', () => {
  const found = breaks([
    { id: 'a', at: H, status: 'access_lost', device: 'phone' },
    { id: 'f', at: 2 * H, severity: 8, device: 'pc' },
    { id: 'b', at: 3 * H, status: 'service_stopped', device: 'pc' },
    { id: 'm', at: 4 * H, status: 'monitoring', device: 'pc' },
  ]);
  assert.deepEqual(found.map((s) => [s.id, s.device, s.end]), [['a', 'phone', null], ['b', 'pc', 4 * H]]);
});

test('help and requests are not breaks', () => {
  assert.deepEqual(breaks([status('a', 'help', H), status('b', 'allow_requested', H)]), []);
});

test('the week is seven days, oldest first, with breaks cut at midnight', () => {
  const at = (day, hour) => new Date(2027, 0, day, hour).getTime();
  const days = week([status('g', 'interrupted', at(10, 2), at(9, 18)), { id: 'f', at: at(10, 12), severity: 5 }], at(10, 21));
  assert.equal(days.length, 7);
  assert.equal(days[0].start, at(4, 0));
  assert.deepEqual(days[5].marks, [{ id: 'g', from: 0.75, to: 1, severity: null }]);
  assert.deepEqual(days[6].marks, [{ id: 'g', from: 0, to: 2 / 24, severity: null }, { id: 'f', from: 0.5, to: 0.5, severity: 5 }]);
});

test('removing a device ends its open spell and leaves the others', () => {
  const found = breaks([
    { id: 'a', at: H, status: 'access_lost', device: 'old' },
    { id: 'b', at: 2 * H, status: 'access_lost', device: 'phone' },
    { id: 'r', at: 3 * H, status: 'removed', device: 'old' },
  ]);
  assert.deepEqual(found.map((s) => [s.device, s.end]), [['old', 3 * H], ['phone', null]]);
});

test('app use is one total per app since the start, longest first', () => {
  const use = (app, from, to) => ({ app, from, to });
  assert.deepEqual(appTotals([use('Maps', 10, 50), use('Chrome', 90, 130), use('Messages', 130, 170), use('Chrome', 170, 200)], 100),
    [['Chrome', 60], ['Messages', 40]]);
});

test('only time that has happened since monitoring started is covered', () => {
  const at = (day, hour) => new Date(2026, 0, day, hour).getTime();
  const days = week([status('m', 'monitoring', at(9, 12))], at(10, 18));
  assert.equal(days[4].from, days[4].to);
  assert.deepEqual([days[5].from, days[5].to], [0.5, 1]);
  assert.deepEqual([days[6].from, days[6].to], [0, 0.75]);
  assert.ok(week([], at(10, 18)).every((day) => day.from === day.to));
  assert.deepEqual([week([{ id: 'f', at: at(10, 1), severity: 9 }], at(10, 18))[0].from], [0]);
});
