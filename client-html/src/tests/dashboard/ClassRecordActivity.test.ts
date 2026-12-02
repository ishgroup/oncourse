/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  classCapacity,
  classSessionTimestamp,
  formatClassCapacityLabel,
  selectClassSession
} from '../../js/containers/dashboard/components/pilot/classRecordActivity';

const now = new Date('2026-12-04T02:00:00Z');

it('finds an in-progress session before an unsorted future session', () => {
  const future = { id: 1, start: '2026-12-04T14:30:00+11:00' };
  const running = { id: 2, start: '2026-12-04T01:30:00', end: '2026-12-04T03:00:00' };
  const completed = { id: 3, start: '2026-12-04T00:00:00Z', end: '2026-12-04T02:00:00Z' };

  expect(selectClassSession([future, completed, running], now)).toEqual({ session: running, status: 'inProgress' });
});

it('finds the first reliable future instant and interprets times without offsets as UTC', () => {
  const later = { id: 1, start: '2026-12-04T14:00:00+11:00' };
  const earlier = { id: 2, start: '2026-12-04T02:30:00' };
  const reversed = { id: 3, start: '2026-12-04T02:15:00Z', end: '2026-12-04T02:00:00Z' };
  const malformedEnd = { id: 4, start: '2026-12-04T02:10:00Z', end: 'unknown' };
  const invalidDate = { id: 5, start: '2026-12-04T02:01:00+99:99' };

  expect(selectClassSession([later, reversed, malformedEnd, invalidDate, earlier], now.getTime())).toEqual({
    session: earlier,
    status: 'upcoming'
  });
  expect(classSessionTimestamp(earlier.start)).toBe(Date.parse('2026-12-04T02:30:00Z'));
  expect(classSessionTimestamp('2026-02-30T02:00:00Z')).toBeUndefined();
  expect(classSessionTimestamp('2026-12-04')).toBeUndefined();
});

it('returns no session if the schedule has ended or has no reliable activity', () => {
  expect(selectClassSession([
    { start: '2026-12-03T02:00:00Z' },
    { start: '2026-12-04T02:00:00Z', end: '2026-12-04T02:00:00Z' },
    { start: 'invalid' }
  ], now)).toBeUndefined();
  expect(selectClassSession(undefined, now)).toBeUndefined();
});

it('retains actual counts when the class is overbooked and clamps its meter', () => {
  expect(classCapacity(0, 20)).toEqual({ booked: 0, maximum: 20, status: 'available', percent: 0 });
  expect(classCapacity(5, 20)).toEqual({ booked: 5, maximum: 20, status: 'available', percent: 25 });
  expect(classCapacity(20, 20)).toEqual({ booked: 20, maximum: 20, status: 'full', percent: 100 });
  expect(classCapacity(22, 20)).toEqual({ booked: 22, maximum: 20, status: 'overbooked', percent: 100 });
});

it('distinguishes zero capacity from unavailable and invalid counts', () => {
  expect(classCapacity(0, 0)).toEqual({ booked: 0, maximum: 0, status: 'noCapacity' });
  expect(classCapacity(3, 0)).toEqual({ booked: 3, maximum: 0, status: 'overbooked' });
  expect(classCapacity(undefined, 20)).toEqual({ maximum: 20, status: 'unknown' });
  expect(classCapacity(4, undefined)).toEqual({ booked: 4, status: 'unknown' });
  expect(classCapacity(Infinity, -1)).toEqual({ status: 'unknown' });
  expect(classCapacity(1.5, NaN)).toEqual({ status: 'unknown' });
});

it('formats the booked and maximum as independent locale placeholders', () => {
  expect(formatClassCapacityLabel('{0} of {1} places booked', 11, 20)).toBe('11 of 20 places booked');
  expect(formatClassCapacityLabel('{1} places, {0} booked', 11, 20)).toBe('20 places, 11 booked');
});
