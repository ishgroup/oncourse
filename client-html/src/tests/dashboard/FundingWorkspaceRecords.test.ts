/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import AccessService from '../../js/common/services/AccessService';
import EntityService from '../../js/common/services/EntityService';
import { getFundingEnrolments, getFundingInvoices } from '../../js/containers/dashboard/components/pilot/fundingWorkspaceRecords';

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

beforeEach(() => {
  jest.resetAllMocks();
  checkPermissions.mockResolvedValue({ hasAccess: true });
});

it('uses the enrolment view permission and projects only bounded funding records', async () => {
  getPlainRecords.mockResolvedValue({
    rows: [{
      id: '49',
      values: [
        'Alex Morgan', 'Community Skills', 'CS', 'NOV01', 'Success', 'Example Training',
        'STATE', 'PURCHASING', '003', 'TRAINING', 'CLIENT'
      ]
    }]
  });

  await expect(getFundingEnrolments()).resolves.toMatchObject({
    status: 'ready',
    records: [{
      id: 49,
      learner: 'Alex Morgan',
      course: 'Community Skills',
      classCode: 'CS-NOV01',
      contract: 'Example Training',
      purchasingContract: 'PURCHASING',
      purchasingSchedule: '003',
      trainingContract: 'TRAINING',
      clientIdentifier: 'CLIENT'
    }]
  });
  expect(checkPermissions).toHaveBeenCalledWith({ path: '/a/v1/list/plain?entity=Enrolment', method: 'GET' });
  expect(getPlainRecords).toHaveBeenCalledWith(
    'Enrolment',
    expect.stringContaining('vetPurchasingContractID'),
    expect.stringContaining('relatedFundingSource not is null'),
    25,
    0,
    'id',
    false
  );
});

it('keeps the direct enrolment lookup exact and ignores an invalid identifier', async () => {
  getPlainRecords.mockResolvedValue({ rows: [] });

  await expect(getFundingEnrolments(49)).resolves.toEqual({ status: 'ready', records: [] });
  expect(getPlainRecords).toHaveBeenCalledWith('Enrolment', expect.any(String), 'id is 49', 1, 0, 'id', false);

  await expect(getFundingEnrolments(-1)).resolves.toEqual({ status: 'ready', records: [] });
  expect(getPlainRecords).toHaveBeenCalledTimes(1);
});

it('applies the same exact course tag IDs to the funded list and the direct enrolment lookup', async () => {
  getPlainRecords.mockResolvedValue({ rows: [] });

  await getFundingEnrolments(undefined, [12, 35]);
  const listSearch = getPlainRecords.mock.calls[0][2];
  expect(listSearch).toMatch(/^\(relatedFundingSource not is null or .+\) and \(courseClass\.course\.taggingRelations\.tag\.id in \(12,\s*35\)\)$/);

  await getFundingEnrolments(49, [12, 35]);
  const directSearch = getPlainRecords.mock.calls[1][2];
  expect(directSearch).toMatch(/^\(id is 49\) and \(courseClass\.course\.taggingRelations\.tag\.id in \(12,\s*35\)\)$/);
});

it('issues no query for an unresolved supplied selection', async () => {
  await expect(getFundingEnrolments(49, [])).resolves.toEqual({ status: 'ready', records: [] });
  expect(checkPermissions).not.toHaveBeenCalled();
  expect(getPlainRecords).not.toHaveBeenCalled();
});

it('excludes blank legacy funding fields from the list but keeps the exact record available', async () => {
  getPlainRecords.mockResolvedValue({
    rows: [{ id: '49', values: ['Alex Morgan', 'Skills', 'CS', '001', 'Success', null, 'STATE', '', ' ', null, null] }]
  });

  await expect(getFundingEnrolments()).resolves.toEqual({ status: 'ready', records: [] });
  await expect(getFundingEnrolments(49)).resolves.toMatchObject({ status: 'ready', records: [{ id: 49 }] });
});

it('checks invoice access independently and fetches invoice numbers for just one enrolment', async () => {
  checkPermissions.mockResolvedValueOnce({ hasAccess: false });
  await expect(getFundingInvoices(49)).resolves.toEqual({ status: 'denied' });
  expect(getPlainRecords).not.toHaveBeenCalled();

  getPlainRecords.mockResolvedValue({ rows: [{ id: '501', values: ['2038'] }] });
  await expect(getFundingInvoices(49)).resolves.toEqual({
    status: 'ready',
    records: [{ id: 501, invoiceNumber: '2038' }]
  });
  expect(checkPermissions).toHaveBeenCalledWith({ path: '/a/v1/list/plain?entity=Invoice', method: 'GET' });
  expect(getPlainRecords).toHaveBeenCalledWith('Invoice', 'invoiceNumber', 'invoiceLines.enrolment.id is 49', 11, 0, 'id', false);
});

it('keeps denied reads, request errors and empty results distinct', async () => {
  getPlainRecords.mockRejectedValueOnce({ status: 403 });
  await expect(getFundingEnrolments()).resolves.toEqual({ status: 'denied' });

  getPlainRecords.mockRejectedValueOnce({ status: 500 });
  await expect(getFundingEnrolments()).resolves.toEqual({ status: 'error' });

  getPlainRecords.mockResolvedValueOnce({ rows: [] });
  await expect(getFundingEnrolments()).resolves.toEqual({ status: 'ready', records: [] });
});
