/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen } from '@testing-library/react';
import React from 'react';
import ClassWorkspace from '../../js/containers/dashboard/components/pilot/ClassWorkspace';
import CourseClassTimetableService from '../../js/containers/entities/courseClasses/components/timetable/services/CourseClassTimetableService';
import CourseClassService from '../../js/containers/entities/courseClasses/services/CourseClassService';

const mockDispatch = jest.fn();

jest.mock('../../js/common/actions', () => ({
  checkPermissions: payload => ({ type: 'CHECK_PERMISSIONS', payload })
}));
jest.mock('../../js/common/utils/hooks', () => ({
  useAppDispatch: () => mockDispatch,
  useAppSelector: select => select({
    access: { ENROLMENT_CREATE: true },
    location: { currency: { shortCurrencySymbol: '$' } }
  })
}));
jest.mock('../../js/containers/entities/courseClasses/services/CourseClassService', () => ({
  __esModule: true,
  default: { getCourseClass: jest.fn() }
}));
jest.mock('../../js/containers/entities/courseClasses/components/timetable/services/CourseClassTimetableService', () => ({
  __esModule: true,
  default: { findTimetableSessionsForCourseClasses: jest.fn() }
}));
jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return { __esModule: true, default: key => translations[key] };
});

const getClass = jest.mocked(CourseClassService.getCourseClass);
const getSessions = jest.mocked(CourseClassTimetableService.findTimetableSessionsForCourseClasses);

const classRecord = {
  id: 42,
  code: 'DEMO15',
  courseCode: 'ACM20121',
  courseName: 'Certificate II in Animal Care',
  isActive: true,
  isCancelled: false,
  successAndQueuedEnrolmentsCount: 0,
  maximumPlaces: 15,
  feeExcludeGST: 0
};

beforeEach(() => jest.resetAllMocks());

it('shows the native class and timetable, preserving the selected class in Quick Enrol', async () => {
  getClass.mockResolvedValue(classRecord);
  getSessions.mockResolvedValue([{
    id: 12,
    start: '2027-01-27T22:00:00Z',
    end: '2027-01-28T04:00:00Z',
    siteTimezone: 'Australia/Melbourne',
    site: 'Warragul',
    room: 'Demo training room'
  }]);

  render(<ClassWorkspace classId={42} />);

  await screen.findByRole('heading', { name: 'Certificate II in Animal Care' });
  expect(screen.getByText('ACM20121-DEMO15')).toBeTruthy();
  expect(screen.getByText('$0.00')).toBeTruthy();
  expect(await screen.findByText('Warragul · Demo training room')).toBeTruthy();
  expect(screen.getByRole('link', { name: 'Book this class' }).getAttribute('href')).toBe('/checkout?guided=1&courseClassId=42');
  expect(screen.getByRole('link', { name: 'Open timetable' }).getAttribute('href')).toBe('/timetable?selectedDate=28-Jan-2027');
  expect(mockDispatch).toHaveBeenCalledWith({ type: 'CHECK_PERMISSIONS', payload: { keyCode: 'ENROLMENT_CREATE' } });
});

it('keeps a viewable class available when timetable access is denied and hides booking for cancelled classes', async () => {
  getClass.mockResolvedValue({ ...classRecord, isCancelled: true });
  getSessions.mockRejectedValue({ status: 403 });

  render(<ClassWorkspace classId={42} />);

  expect(await screen.findByText('Cancelled')).toBeTruthy();
  expect(await screen.findByText(/permission to view the timetable/)).toBeTruthy();
  expect(screen.queryByRole('link', { name: 'Open timetable' })).toBeNull();
  expect(screen.queryByRole('link', { name: 'Book this class' })).toBeNull();
});

it('distinguishes a missing record from a loading error and does not request its timetable', async () => {
  getClass.mockRejectedValue({ status: 400, data: { propertyName: 'id', id: '42' } });

  render(<ClassWorkspace classId={42} />);

  expect((await screen.findByRole('alert')).textContent).toBe('This class could not be found.');
  expect(getSessions).not.toHaveBeenCalled();
});
