/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { DataRow } from '@api/model';
import AccessService from '../../../../common/services/AccessService';
import EntityService from '../../../../common/services/EntityService';
import { ENROLMENT_LIST_ACCESS } from '../../pilot';

export const CLASS_ROSTER_PAGE_SIZE = 20;

const ROSTER_COLUMNS = 'student.contact.fullName,status,courseClass.id';
const MAX_OFFSET = 2_147_483_647;
const SEARCH_LENGTH = 80;
const LEARNER_NAME_FIELDS = ['firstName', 'middleName', 'lastName'];

// EnrolmentStatus enum names are used in AQL. The plain API projects their display names.
const NATIVE_STATUSES = [
  { code: 'SUCCESS', label: 'Active', group: 'active' },
  { code: 'NEW', label: 'Not processed', group: 'pending' },
  { code: 'QUEUED', label: 'Awaiting confirmation', group: 'pending' },
  { code: 'IN_TRANSACTION', label: 'In transaction', group: 'pending' },
  { code: 'CANCELLED', label: 'Cancelled', group: 'cancelled' },
  { code: 'REFUNDED', label: 'Credited', group: 'cancelled' },
  { code: 'FAILED', label: 'Failed', group: 'failed' },
  { code: 'FAILED_CARD_DECLINED', label: 'Card declined', group: 'failed' },
  { code: 'FAILED_NO_PLACES', label: 'Failed - no places', group: 'failed' },
  { code: 'CORRUPTED', label: '', group: 'failed' }
] as const;

type RosterStatusGroup = typeof NATIVE_STATUSES[number]['group'];
export type ClassRosterFilter = 'all' | RosterStatusGroup;
export type ClassRosterStatus = RosterStatusGroup | 'unknown';

export interface ClassRosterRow {
  id: number;
  learner?: string;
  status: ClassRosterStatus;
  statusLabel?: string;
}

export interface ClassRosterQuery {
  classId: number;
  query?: string;
  page?: number;
  status?: ClassRosterFilter;
}

export type ClassRosterResult =
  | { status: 'ready'; rows: ClassRosterRow[]; page: number; hasMore: boolean; total?: number }
  | { status: 'denied' | 'error' };

const isPositiveId = (value: number) => Number.isSafeInteger(value) && value > 0;
const isProjectedId = (value: string | undefined) => typeof value === 'string' && /^\d+$/.test(value) && isPositiveId(Number(value));

function rosterSearch(classId: number, query: string, status: ClassRosterFilter): string | undefined {
  // Like the class search, keep quotes and escapes out of quoted AQL values. Percent and underscore are LIKE wildcards.
  const name = query.trim();
  const words = name.slice(0, SEARCH_LENGTH).replace(/["\\%_,]/g, ' ').match(/\S+/g) ?? [];
  if (name && !words.length) return undefined;

  const clauses = [`courseClass.id is ${classId}`];
  if (status !== 'all') {
    const codes = NATIVE_STATUSES.filter(entry => entry.group === status).map(entry => entry.code);
    if (!codes.length) throw new Error('Invalid class roster status filter');
    clauses.push(`status in (${codes.join(',')})`);
  }
  words.forEach(word => {
    const parts = LEARNER_NAME_FIELDS.map(field => `student.contact.${field} contains "${word}"`);
    clauses.push(`(${parts.join(' or ')})`);
  });
  return clauses.join(' and ');
}

function rosterRow(row: DataRow, classId: number): ClassRosterRow {
  if (!isProjectedId(row?.id) || row.values?.length !== 3) throw new Error('Invalid class roster projection');
  const [learner, status, projectedClassId] = row.values;
  if (!isProjectedId(projectedClassId) || Number(projectedClassId) !== classId) {
    throw new Error('Class roster scope mismatch');
  }

  const native = NATIVE_STATUSES.find(entry => entry.label === status);
  return {
    id: Number(row.id),
    learner: typeof learner === 'string' ? learner.trim() || undefined : undefined,
    status: native?.group ?? 'unknown',
    statusLabel: native?.label || undefined
  };
}

export async function getClassRoster({ classId, query = '', page = 0, status = 'all' }: ClassRosterQuery): Promise<ClassRosterResult> {
  const offset = page * CLASS_ROSTER_PAGE_SIZE;
  if (!isPositiveId(classId) || !Number.isSafeInteger(page) || page < 0 || offset > MAX_OFFSET) return { status: 'error' };

  try {
    const search = rosterSearch(classId, query, status);
    const { hasAccess } = await AccessService.checkPermissions({ path: ENROLMENT_LIST_ACCESS, method: 'GET' });
    if (hasAccess !== true) return { status: 'denied' };
    if (!search) return { status: 'ready', rows: [], page, hasMore: false };

    const pageSize = CLASS_ROSTER_PAGE_SIZE + 1;
    const { rows, filteredCount } = await EntityService.getPlainRecords('Enrolment', ROSTER_COLUMNS, search, pageSize, offset, 'id', true);
    if (!Array.isArray(rows) || rows.length > pageSize) return { status: 'error' };

    const records = rows.map(row => rosterRow(row, classId));
    return {
      status: 'ready',
      rows: records.slice(0, CLASS_ROSTER_PAGE_SIZE),
      page,
      hasMore: records.length > CLASS_ROSTER_PAGE_SIZE,
      total: Number.isSafeInteger(filteredCount) && filteredCount >= 0 ? filteredCount : undefined
    };
  } catch (error) {
    return { status: error?.status === 401 || error?.status === 403 ? 'denied' : 'error' };
  }
}
