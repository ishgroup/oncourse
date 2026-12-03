/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import EntityService from '../../js/common/services/EntityService';
import { GET_TODAY_NEEDS_YOU_FULFILLED, getTodayNeedsYou } from '../../js/containers/dashboard/actions';
import { getNeedsYouClasses } from '../../js/containers/dashboard/needsYou';
import { dashboardReducer } from '../../js/containers/dashboard/reducers';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';

jest.mock('../../js/common/services/EntityService', () => ({
  __esModule: true,
  default: { getPlainRecords: jest.fn() }
}));

const getPlainRecords = jest.mocked(EntityService.getPlainRecords);
const later = '2027-02-04T03:00:00.000Z';
const earlier = '2027-02-03T03:00:00.000Z';
const row = (id: number, booked: string, minimum = '5', start = later) => ({
  id: String(id), values: [`Class ${id}`, `DEMO-${id}`, start, minimum, booked, 'Australia/Melbourne']
});

beforeEach(() => { getPlainRecords.mockReset(); });

it('compares the native enrolment count to the configured minimum within the saved scope', async () => {
  getPlainRecords.mockResolvedValueOnce({ rows: [row(3, '0'), row(4, '5'), row(5, '9'), row(6, '3', '5', earlier)] });
  const classes = await getNeedsYouClasses([34, 12], () => true);

  expect(classes.map(item => item.id)).toEqual([6, 3]);
  expect(classes[1]).toMatchObject({ booked: 0, minimum: 5, start: later, zone: 'Australia/Melbourne' });
  expect(getPlainRecords).toHaveBeenCalledWith(
    'CourseClass', 'course.name,uniqueCode,startDateTime,minimumPlaces,validEnrolmentCount,clientTimeZoneId',
    'isCancelled is false and isActive is true and minimumPlaces > 0 and startDateTime >= now and startDateTime < now + 14 days'
      + ' and course.taggingRelations.tag.id in (12,34) and id > 0',
    50, 0, 'id', true
  );
});

it('keeps paging across classes that meet the minimum before reporting the blockers', async () => {
  getPlainRecords
    .mockResolvedValueOnce({ rows: Array.from({ length: 50 }, (_, index) => row(index + 1, '5')) })
    .mockResolvedValueOnce({ rows: [row(51, '2')] });

  const classes = await getNeedsYouClasses([], () => true);

  expect(classes.map(item => item.id)).toEqual([51]);
  expect(getPlainRecords).toHaveBeenCalledTimes(2);
  expect(getPlainRecords.mock.calls[1][2]).toMatch(/id > 50$/);
});

it('does not treat a missing enrolment count as zero', async () => {
  getPlainRecords.mockResolvedValueOnce({ rows: [row(1, '')] });

  await expect(getNeedsYouClasses([], () => true)).rejects.toThrow('Invalid class count');
});

it('counts a class just once across overlapping category matches', async () => {
  getPlainRecords.mockResolvedValueOnce({ rows: [row(1, '2'), row(1, '2'), row(2, '1')] });

  const classes = await getNeedsYouClasses([12, 34], () => true);

  expect(classes.map(item => item.id)).toEqual([1, 2]);
});

it('stops an in-flight request after the permission, view or session is no longer current', async () => {
  let current = true;
  getPlainRecords.mockImplementationOnce(async () => {
    current = false;
    return { rows: Array.from({ length: 50 }, (_, index) => row(index + 1, '3')) };
  });

  await expect(getNeedsYouClasses([12], () => current)).resolves.toEqual([]);
  expect(getPlainRecords).toHaveBeenCalledTimes(1);
  await expect(getNeedsYouClasses([], () => false)).resolves.toEqual([]);
  expect(getPlainRecords).toHaveBeenCalledTimes(1);
});

it('does not display a response from an earlier view or signed-in session', () => {
  const first = getTodayNeedsYou([12], 1);
  const second = getTodayNeedsYou([34], 1);
  const current = dashboardReducer(dashboardReducer(undefined, first), second);
  const firstResult = {
    type: GET_TODAY_NEEDS_YOU_FULFILLED, payload: { ...first.payload, status: 'ready', rows: [] }
  };
  const secondResult = {
    type: GET_TODAY_NEEDS_YOU_FULFILLED, payload: { ...second.payload, status: 'ready', rows: [] }
  };
  const signedOut = dashboardReducer(current, { type: GET_IS_LOGGED_FULFILLED, payload: false });

  expect(dashboardReducer(current, firstResult)).toBe(current);
  expect(dashboardReducer(current, secondResult).needsYou?.status).toBe('ready');
  expect(dashboardReducer(signedOut, secondResult).needsYou).toBeUndefined();
});
