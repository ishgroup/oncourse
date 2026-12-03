/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import AccessService from '../../js/common/services/AccessService';
import EntityService from '../../js/common/services/EntityService';
import { CLASS_ROSTER_PAGE_SIZE, ClassRosterFilter, getClassRoster } from '../../js/containers/dashboard/components/pilot/classRosterRecords';

jest.mock('../../js/common/services/AccessService', () => ({
  __esModule: true,
  default: { checkPermissions: jest.fn() }
}));
jest.mock('../../js/common/services/EntityService', () => ({
  __esModule: true,
  default: { getPlainRecords: jest.fn() }
}));

const checkPermissions = jest.mocked(AccessService.checkPermissions);
const getPlainRecords = jest.mocked(EntityService.getPlainRecords);
const columns = 'student.contact.fullName,status,courseClass.id';
const rosterRow = (id: number, learner: string, status: string, classId = '42') => ({
  id: String(id),
  values: [learner, status, classId]
});

beforeEach(() => {
  jest.resetAllMocks();
  checkPermissions.mockResolvedValue({ hasAccess: true });
});

it('returns a bounded page with a sentinel and no invented total', async () => {
  const rows = Array.from({ length: CLASS_ROSTER_PAGE_SIZE + 1 }, (_, index) => rosterRow(200 + index, 'Demo learner', 'Active'));
  getPlainRecords.mockResolvedValue({ rows });

  const result = await getClassRoster({ classId: 42, page: 1 });
  expect(checkPermissions).toHaveBeenCalledWith({ path: '/a/v1/list/plain?entity=Enrolment', method: 'GET' });
  expect(getPlainRecords).toHaveBeenCalledWith('Enrolment', columns, 'courseClass.id is 42', 21, 20, 'id', true);
  expect(result.status).toBe('ready');
  if (result.status !== 'ready') throw new Error('Roster unavailable');
  expect(result.rows).toHaveLength(CLASS_ROSTER_PAGE_SIZE);
  expect(result.rows[0]).toEqual({ id: 200, learner: 'Demo learner', status: 'active', statusLabel: 'Active' });
  expect(result.rows.at(-1)?.id).toBe(219);
  expect(result.hasMore).toBe(true);
  expect(result.total).toBeUndefined();
});

it('searches learner name components server-side while preserving class, status and page filters', async () => {
  getPlainRecords.mockResolvedValue({ rows: [] });
  await getClassRoster({ classId: 42, query: '  O\'Connor, "Nia"  ', page: 2, status: 'pending' });

  expect(getPlainRecords).toHaveBeenCalledWith(
    'Enrolment',
    columns,
    'courseClass.id is 42 and status in (NEW,QUEUED,IN_TRANSACTION)'
      + ' and (student.contact.firstName contains "O\'Connor" or student.contact.middleName contains "O\'Connor" or student.contact.lastName contains "O\'Connor")'
      + ' and (student.contact.firstName contains "Nia" or student.contact.middleName contains "Nia" or student.contact.lastName contains "Nia")',
    21,
    40,
    'id',
    true
  );
});

it('keeps each native enrolment label while normalising its category', async () => {
  getPlainRecords.mockResolvedValue({
    rows: [
      rosterRow(1, 'Demo pending', 'Awaiting confirmation'),
      rosterRow(2, 'Demo refunded', 'Credited'),
      rosterRow(3, 'Demo failed', 'Card declined'),
      rosterRow(4, 'Demo unknown', null)
    ],
    filteredCount: 4
  });
  await expect(getClassRoster({ classId: 42 })).resolves.toEqual({
    status: 'ready',
    rows: [
      { id: 1, learner: 'Demo pending', status: 'pending', statusLabel: 'Awaiting confirmation' },
      { id: 2, learner: 'Demo refunded', status: 'cancelled', statusLabel: 'Credited' },
      { id: 3, learner: 'Demo failed', status: 'failed', statusLabel: 'Card declined' },
      { id: 4, learner: 'Demo unknown', status: 'unknown' }
    ],
    page: 0,
    hasMore: false,
    total: 4
  });
});

it('withholds all rows if the projection returns another class or a malformed record', async () => {
  getPlainRecords.mockResolvedValueOnce({ rows: [rosterRow(1, 'Demo learner', 'Active'), rosterRow(2, 'Demo learner', 'Active', '43')] });
  await expect(getClassRoster({ classId: 42 })).resolves.toEqual({ status: 'error' });
  getPlainRecords.mockResolvedValueOnce({ rows: [{ id: 'invalid', values: ['Demo learner', 'Active', '42'] }] });
  await expect(getClassRoster({ classId: 42 })).resolves.toEqual({ status: 'error' });
  expect(getPlainRecords).toHaveBeenCalledTimes(2);
});

it('withholds data from unauthorised requests and keeps denied, error and empty separate', async () => {
  checkPermissions.mockResolvedValueOnce({ hasAccess: false });
  await expect(getClassRoster({ classId: 42 })).resolves.toEqual({ status: 'denied' });
  expect(getPlainRecords).not.toHaveBeenCalled();

  getPlainRecords.mockRejectedValueOnce({ status: 403 });
  await expect(getClassRoster({ classId: 42 })).resolves.toEqual({ status: 'denied' });
  getPlainRecords.mockRejectedValueOnce({ status: 500 });
  await expect(getClassRoster({ classId: 42 })).resolves.toEqual({ status: 'error' });
  getPlainRecords.mockResolvedValueOnce({ rows: [] });
  await expect(getClassRoster({ classId: 42 })).resolves.toEqual({ status: 'ready', rows: [], page: 0, hasMore: false });
});

it('does not turn invalid class, status, page or wildcard-only input into a default search', async () => {
  await expect(getClassRoster({ classId: -1 })).resolves.toEqual({ status: 'error' });
  await expect(getClassRoster({ classId: 42, page: 1.1 })).resolves.toEqual({ status: 'error' });
  await expect(getClassRoster({ classId: 42, page: Number.MAX_SAFE_INTEGER })).resolves.toEqual({ status: 'error' });
  await expect(getClassRoster({ classId: 42, status: 'invalid' as ClassRosterFilter })).resolves.toEqual({ status: 'error' });
  await expect(getClassRoster({ classId: 42, query: '%_"' })).resolves.toEqual({ status: 'ready', rows: [], page: 0, hasMore: false });
  expect(getPlainRecords).not.toHaveBeenCalled();
});
