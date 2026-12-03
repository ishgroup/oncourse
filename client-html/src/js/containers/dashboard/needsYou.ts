/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { DataRow } from '@api/model';
import EntityService from '../../common/services/EntityService';
import { todayCategoryPredicate } from './todayView';

const PAGE_SIZE = 50;
const COLUMNS = 'course.name,uniqueCode,startDateTime,minimumPlaces,validEnrolmentCount,clientTimeZoneId';

export interface NeedsYouClassRow {
  id: number;
  name: string;
  code: string;
  start: string;
  zone?: string;
  booked: number;
  minimum: number;
}

interface NeedsYouRequest {
  requestId: number;
  scopeKey: string;
  sessionEpoch: number;
}

export interface NeedsYouState extends NeedsYouRequest {
  status: 'loading' | 'ready' | 'error';
  rows: NeedsYouClassRow[];
}

const readCount = (value: string) => {
  const count = /^\d+$/.test(value ?? '') ? Number(value) : NaN;
  if (!Number.isSafeInteger(count)) throw new Error('Invalid class count');
  return count;
};

const projectedClass = (row: DataRow): NeedsYouClassRow => {
  if (row.values?.length !== 6) throw new Error('Invalid class projection');
  const [name, code, start, minimum, booked, zone] = row.values;
  if (!name || !code || !Number.isFinite(Date.parse(start))) throw new Error('Invalid class details');
  return { id: readCount(row.id), name, code, start, zone, booked: readCount(booked), minimum: readCount(minimum) };
};

export const getNeedsYouClasses = async (categoryIds: readonly number[], isCurrent: () => boolean): Promise<NeedsYouClassRow[]> => {
  const search = [
    'isCancelled is false',
    'isActive is true',
    'minimumPlaces > 0',
    'startDateTime >= now',
    'startDateTime < now + 14 days',
    todayCategoryPredicate('course', categoryIds)
  ].filter(Boolean).join(' and ');
  const flagged: NeedsYouClassRow[] = [];
  let lastId = 0;

  while (isCurrent()) {
    const pageStart = lastId;
    const { rows } = await EntityService.getPlainRecords('CourseClass', COLUMNS, `${search} and id > ${lastId}`, PAGE_SIZE, 0, 'id', true);
    if (!isCurrent()) return [];
    if (!Array.isArray(rows)) throw new Error('Missing class rows');

    for (const row of rows) {
      const courseClass = projectedClass(row);
      if (courseClass.id <= pageStart || courseClass.id < lastId) throw new Error('Class page did not advance');
      if (courseClass.id === lastId) continue;
      lastId = courseClass.id;
      // Use the native valid enrolment count used by class management.
      if (courseClass.booked < courseClass.minimum) flagged.push(courseClass);
    }

    if (rows.length < PAGE_SIZE) {
      return flagged.sort((first, second) => Date.parse(first.start) - Date.parse(second.start) || first.id - second.id);
    }
  }

  return [];
};
