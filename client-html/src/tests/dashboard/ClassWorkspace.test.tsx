/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { fireEvent, render, screen, within } from '@testing-library/react';
import { createMemoryHistory } from 'history';
import React from 'react';
import { Router } from 'react-router-dom';
import { getClassRoster } from '../../js/containers/dashboard/components/pilot/classRosterRecords';
import ClassWorkspace from '../../js/containers/dashboard/components/pilot/ClassWorkspace';
import CourseClassTimetableService from '../../js/containers/entities/courseClasses/components/timetable/services/CourseClassTimetableService';
import CourseClassService from '../../js/containers/entities/courseClasses/services/CourseClassService';

const mockDispatch = jest.fn();
let mockCanEditClass = true;
let mockCanViewEnrolments = true;

jest.mock('../../js/common/actions', () => ({
  checkPermissions: payload => ({ type: 'CHECK_PERMISSIONS', payload })
}));
jest.mock('../../js/common/utils/hooks', () => ({
  useAppDispatch: () => mockDispatch,
  useAppSelector: select => select({
    access: {
      ENROLMENT_CREATE: true,
      '/a/v1/list/entity/courseClass/42': { PUT: mockCanEditClass },
      '/a/v1/list/plain?entity=Enrolment': { GET: mockCanViewEnrolments }
    },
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
jest.mock('../../js/containers/dashboard/components/pilot/classRosterRecords', () => ({
  getClassRoster: jest.fn()
}));
jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return {
    __esModule: true,
    default: (key, parameters = []) => translations[key]?.replace(/\{\{.+?}}/g, parameters[0])
  };
});

const getClass = jest.mocked(CourseClassService.getCourseClass);
const getSessions = jest.mocked(CourseClassTimetableService.findTimetableSessionsForCourseClasses);
const getRoster = jest.mocked(getClassRoster);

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

const renderClass = ({ managesClass = false, search = '' } = {}) => {
  const history = createMemoryHistory({
    initialEntries: [`${managesClass ? '/workspace/class-record/42' : '/workspace/class/42'}${search}`]
  });
  render(<Router history={history}><ClassWorkspace classId={42} managesClass={managesClass} /></Router>);
  return history;
};

beforeEach(() => {
  mockDispatch.mockClear();
  getClass.mockReset();
  getSessions.mockReset();
  getRoster.mockReset();
  mockCanEditClass = true;
  mockCanViewEnrolments = true;
  getRoster.mockResolvedValue({ status: 'ready', rows: [], page: 0, hasMore: false });
});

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

  renderClass();

  await screen.findByRole('heading', { name: 'Certificate II in Animal Care' });
  expect(screen.getByText('ACM20121-DEMO15')).toBeTruthy();
  expect(screen.getByText('$0.00')).toBeTruthy();
  expect(await screen.findByText('Warragul · Demo training room')).toBeTruthy();
  expect(screen.getByRole('link', { name: 'Home' }).getAttribute('href')).toBe('/');
  expect(screen.queryByRole('link', { name: 'Back to dashboard' })).toBeNull();
  expect(screen.getByRole('link', { name: 'Book this class' }).getAttribute('href')).toBe('/checkout?guided=1&courseClassId=42');
  expect(screen.getByRole('link', { name: 'Open class record' }).getAttribute('href')).toBe('/workspace/class-record/42');
  expect(screen.getByRole('link', { name: 'Open timetable' }).getAttribute('href')).toBe('/timetable?selectedDate=28-Jan-2027');
  expect(mockDispatch).toHaveBeenCalledWith({ type: 'CHECK_PERMISSIONS', payload: { keyCode: 'ENROLMENT_CREATE' } });
});

it('keeps a viewable class available when timetable access is denied and hides booking for cancelled classes', async () => {
  getClass.mockResolvedValue({ ...classRecord, isCancelled: true });
  getSessions.mockRejectedValue({ status: 403 });

  renderClass();

  expect(await screen.findByText('Cancelled')).toBeTruthy();
  expect(await screen.findByText(/permission to view the timetable/)).toBeTruthy();
  expect(screen.queryByRole('link', { name: 'Open timetable' })).toBeNull();
  expect(screen.queryByRole('link', { name: 'Book this class' })).toBeNull();
});

it('distinguishes a missing record from a loading error and does not request its timetable', async () => {
  getClass.mockRejectedValue({ status: 400, data: { propertyName: 'id', id: '42' } });

  renderClass();

  expect((await screen.findByRole('alert')).textContent).toBe('This class could not be found.');
  expect(getSessions).not.toHaveBeenCalled();
});

it('organises the detailed record into navigable sections with permission-gated native links', async () => {
  getClass.mockResolvedValue({ ...classRecord, allEnrolmentsCount: 3, feeExcludeGST: 99, deposit: 10 });
  getSessions.mockResolvedValue([]);

  const history = renderClass({ managesClass: true });

  const tabs = await screen.findByRole('tablist', { name: 'Class record sections' });
  const breadcrumbs = screen.getByRole('navigation', { name: 'Class workspace' });
  expect(screen.getByRole('link', { name: 'Home' }).getAttribute('href')).toBe('/');
  expect(within(breadcrumbs).getByRole('link', { name: 'Back to class overview' }).getAttribute('href')).toBe('/workspace/class/42');
  expect(within(breadcrumbs).getByText('Class record').getAttribute('aria-current')).toBe('page');
  expect(screen.getByRole('link', { name: 'Edit class settings' }).getAttribute('href')).toBe('/class/42');
  expect(screen.getByRole('link', { name: 'Book this class' }).getAttribute('href')).toBe('/checkout?guided=1&courseClassId=42');
  expect(within(tabs).getByRole('tab', { name: 'Overview' }).getAttribute('aria-selected')).toBe('true');

  const enrolmentsTab = within(tabs).getByRole('tab', { name: 'Enrolments' });
  expect(enrolmentsTab.textContent).toBe('Enrolments (3)');
  fireEvent.click(enrolmentsTab);
  const enrolments = within(screen.getByRole('tabpanel', { name: 'Enrolments' }));
  fireEvent.click(enrolments.getByRole('button', { name: 'Enrolment totals' }));
  expect(enrolments.getByText('3')).toBeTruthy();
  expect(enrolments.getByRole('link', { name: 'View class enrolments' }).getAttribute('href')).toBe('/enrolment?search=courseClass.id%20is%2042');
  expect(new URLSearchParams(history.location.search).get('section')).toBe('enrolments');

  fireEvent.click(within(tabs).getByRole('tab', { name: 'Pricing' }));
  const pricing = within(screen.getByRole('tabpanel', { name: 'Pricing' }));
  expect(pricing.getByText('$99.00')).toBeTruthy();
  expect(pricing.getByText('$10.00')).toBeTruthy();
  expect(mockDispatch).toHaveBeenCalledWith({ type: 'CHECK_PERMISSIONS', payload: { path: '/a/v1/list/entity/courseClass/42', method: 'PUT' } });
});

it('preserves access to the full class record for viewers without showing edit or enrolment actions', async () => {
  getClass.mockResolvedValue({ ...classRecord, allEnrolmentsCount: 3 });
  getSessions.mockResolvedValue([]);
  mockCanEditClass = false;
  mockCanViewEnrolments = false;

  renderClass({ managesClass: true });

  const enrolmentsTab = await screen.findByRole('tab', { name: 'Enrolments' });
  expect(enrolmentsTab.textContent).toBe('Enrolments');
  expect(screen.queryByRole('link', { name: 'Edit class settings' })).toBeNull();
  expect(screen.getByRole('link', { name: 'View full class record' }).getAttribute('href')).toBe('/class/42');
  fireEvent.click(enrolmentsTab);
  expect(screen.getByText(/permission to open the enrolment list/)).toBeTruthy();
  expect(screen.queryByRole('link', { name: 'View class enrolments' })).toBeNull();
  expect(screen.queryByRole('searchbox', { name: 'Search by learner name' })).toBeNull();
  expect(getRoster).not.toHaveBeenCalled();
});

it('opens the learner enrolment and filters the roster within the current class', async () => {
  getClass.mockResolvedValue(classRecord);
  getSessions.mockResolvedValue([]);
  getRoster.mockImplementation(async ({ query, page }) => ({
    status: 'ready',
    rows: query ? [] : [{ id: 71, learner: 'Example Learner', status: 'active', statusLabel: 'Active' }],
    page,
    hasMore: false
  }));

  renderClass({ managesClass: true, search: '?section=enrolments' });

  const learner = await screen.findByRole('link', { name: 'Example Learner' });
  expect(learner.getAttribute('href')).toBe('/enrolment/71');
  fireEvent.change(screen.getByRole('searchbox', { name: 'Search by learner name' }), { target: { value: 'Different' } });
  expect(screen.queryByRole('link', { name: 'Example Learner' })).toBeNull();
  expect(await screen.findByText('No enrolments match these filters.')).toBeTruthy();
  expect(getRoster).toHaveBeenLastCalledWith({ classId: 42, query: 'Different', page: 0, status: 'all' });
});

it('opens a shared section and retains the class context while moving between sections', async () => {
  getClass.mockResolvedValue({ ...classRecord, successAndQueuedEnrolmentsCount: 7 });
  getSessions.mockResolvedValue([]);

  const history = renderClass({ managesClass: true, search: '?section=pricing&workspace=preview' });

  expect(await screen.findByRole('tabpanel', { name: 'Pricing' })).toBeTruthy();
  expect(screen.getByText('7 of 15 places booked')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'See enrolments' }));

  expect(screen.getByRole('tabpanel', { name: 'Enrolments' })).toBeTruthy();
  expect(screen.getByRole('tab', { name: 'Enrolments' })).toBe(document.activeElement);
  expect(new URLSearchParams(history.location.search).get('workspace')).toBe('preview');
  expect(screen.getByText('7 of 15 places booked')).toBeTruthy();
});

it('links to the next session and scopes the native timetable to this class', async () => {
  getClass.mockResolvedValue(classRecord);
  getSessions.mockResolvedValue([
    { id: 1, start: '2001-01-01T00:00:00Z', end: '2001-01-01T01:00:00Z', site: 'Past campus' },
    { id: 2, start: '2099-01-28T00:00:00Z', end: '2099-01-28T01:00:00Z', site: 'Future campus', siteTimezone: 'Australia/Melbourne' }
  ]);

  renderClass({ managesClass: true });

  const overview = await screen.findByRole('tabpanel', { name: 'Overview' });
  const nextSession = within(overview).getByRole('region', { name: 'Next session' });
  expect(await within(nextSession).findByText('Future campus')).toBeTruthy();
  expect(within(nextSession).queryByText('Past campus')).toBeNull();
  fireEvent.click(within(nextSession).getByRole('button', { name: 'View sessions' }));
  const timetable = screen.getByRole('tabpanel', { name: 'Timetable' });
  const timetableLink = within(timetable).getByRole('link', { name: 'Open timetable' });
  const url = new URL(timetableLink.getAttribute('href'), 'https://example.test');
  expect(url.searchParams.get('search')).toBe('courseClass.id is 42');
  expect(url.searchParams.get('selectedDate')).toBe('28-Jan-2099');
});
