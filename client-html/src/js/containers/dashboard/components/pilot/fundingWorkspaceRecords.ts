/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { DataRow } from '@api/model';
import AccessService from '../../../../common/services/AccessService';
import EntityService from '../../../../common/services/EntityService';
import { todayCategoryPredicate } from '../../todayView';

const ENROLMENT_LIMIT = 25;
export const FUNDING_INVOICE_LIMIT = 10;

const ENROLMENT_COLUMNS = [
  'student.contact.fullName',
  'courseClass.course.name',
  'courseClass.course.code',
  'courseClass.code',
  'displayStatus',
  'relatedFundingSource.name',
  'vetFundingSourceStateID',
  'vetPurchasingContractID',
  'vetPurchasingContractScheduleID',
  'vetTrainingContractID',
  'vetClientID'
];

const FUNDED_ENROLMENT_SEARCH = [
  'relatedFundingSource not is null',
  'vetPurchasingContractID not is null',
  'vetPurchasingContractScheduleID not is null',
  'vetTrainingContractID not is null',
  'vetClientID not is null'
].join(' or ');

export interface FundingEnrolment {
  id: number;
  learner: string;
  course: string;
  classCode: string;
  status: string;
  contract: string;
  stateFundingSource: string;
  purchasingContract: string;
  purchasingSchedule: string;
  trainingContract: string;
  clientIdentifier: string;
}

export interface FundingInvoice {
  id: number;
  invoiceNumber: string;
}

export type FundingResult<T> = { status: 'ready'; records: T[] } | { status: 'denied' | 'error' };

const isRecordId = (id: number) => Number.isSafeInteger(id) && id > 0;

async function getProjectedRows(entity: 'Enrolment' | 'Invoice', columns: string, search: string, pageSize: number) {
  const { hasAccess } = await AccessService.checkPermissions({ path: `/a/v1/list/plain?entity=${entity}`, method: 'GET' });
  if (!hasAccess) return null;

  const { rows } = await EntityService.getPlainRecords(entity, columns, search, pageSize, 0, 'id', false);
  if (!Array.isArray(rows)) throw new Error('Missing projected rows');
  return rows.slice(0, pageSize);
}

function recordId(row: DataRow): number {
  const id = Number(row.id);
  if (!/^\d+$/.test(row.id) || !isRecordId(id)) throw new Error('Invalid projected record ID');
  return id;
}

function projectedEnrolment(row: DataRow): FundingEnrolment {
  if (row.values?.length !== ENROLMENT_COLUMNS.length) throw new Error('Invalid enrolment projection');

  const [
    learner, course, courseCode, classCode, status, contract,
    stateFundingSource, purchasingContract, purchasingSchedule, trainingContract, clientIdentifier
  ] = row.values;

  return {
    id: recordId(row),
    learner,
    course,
    classCode: [courseCode, classCode].filter(Boolean).join('-'),
    status,
    contract,
    stateFundingSource,
    purchasingContract,
    purchasingSchedule,
    trainingContract,
    clientIdentifier
  };
}

function hasRecordedFunding(record: FundingEnrolment): boolean {
  return [record.contract, record.purchasingContract, record.purchasingSchedule, record.trainingContract, record.clientIdentifier]
    .some(value => Boolean(value?.trim()));
}

function failureStatus(error: { status?: number }): 'denied' | 'error' {
  return error?.status === 401 || error?.status === 403 ? 'denied' : 'error';
}

export async function getFundingEnrolments(enrolmentId?: number, categoryIds?: number[]): Promise<FundingResult<FundingEnrolment>> {
  if (enrolmentId != null && !isRecordId(enrolmentId)) return { status: 'ready', records: [] };

  const search = enrolmentId == null ? FUNDED_ENROLMENT_SEARCH : `id is ${enrolmentId}`;
  const categoryPredicate = categoryIds == null ? undefined : todayCategoryPredicate('courseClass.course', categoryIds);
  if (categoryIds != null && !categoryPredicate) return { status: 'ready', records: [] };

  try {
    const rows = await getProjectedRows(
      'Enrolment',
      ENROLMENT_COLUMNS.join(','),
      categoryPredicate ? `(${search}) and (${categoryPredicate})` : search,
      enrolmentId == null ? ENROLMENT_LIMIT : 1
    );
    if (rows === null) return { status: 'denied' };

    const records = rows.map(projectedEnrolment);
    return {
      status: 'ready',
      records: enrolmentId == null ? records.filter(hasRecordedFunding) : records.filter(record => record.id === enrolmentId)
    };
  } catch (error) {
    return { status: failureStatus(error) };
  }
}

export async function getFundingInvoices(enrolmentId: number): Promise<FundingResult<FundingInvoice>> {
  if (!isRecordId(enrolmentId)) return { status: 'ready', records: [] };

  try {
    const rows = await getProjectedRows(
      'Invoice',
      'invoiceNumber',
      `invoiceLines.enrolment.id is ${enrolmentId}`,
      FUNDING_INVOICE_LIMIT + 1
    );
    return rows === null
      ? { status: 'denied' }
      : { status: 'ready', records: rows.map(row => ({ id: recordId(row), invoiceNumber: row.values[0] })) };
  } catch (error) {
    return { status: failureStatus(error) };
  }
}
