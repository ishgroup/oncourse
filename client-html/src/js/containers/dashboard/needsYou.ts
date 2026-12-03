/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import EntityService from '../../common/services/EntityService';
import { todayCategoryPredicate } from './todayView';

const PAGE_SIZE = 50;
const CLASS_COLUMNS = 'course.name,uniqueCode,startDateTime,minimumPlaces,validEnrolmentCount,clientTimeZoneId';
const SESSION_COLUMNS = 'courseClass.course.name,courseClass.uniqueCode,startDatetime,courseClass.id,tutors.empty,room.site.localTimezone';

interface NeedsYouRow {
  id: number;
  name: string;
  code: string;
  start: string;
  zone?: string;
}

export interface NeedsYouClassRow extends NeedsYouRow {
  booked: number;
  minimum: number;
}

export interface NeedsYouMissingTutorRow extends NeedsYouRow {
  classId: number;
  reason: 'missingTutor';
}

interface NeedsYouRequest {
  requestId: number;
  scopeKey: string;
  sessionEpoch: number;
}

export interface NeedsYouState<Row = NeedsYouClassRow> extends NeedsYouRequest {
  status: 'loading' | 'ready' | 'error';
  rows: Row[];
}

const readCount = (value: string) => {
  const count = /^\d+$/.test(value ?? '') ? Number(value) : NaN;
  if (!Number.isSafeInteger(count)) throw new Error('Invalid class count');
  return count;
};

const readId = (value: string) => {
  const id = /^[1-9]\d*$/.test(value ?? '') ? Number(value) : NaN;
  if (!Number.isSafeInteger(id)) throw new Error('Invalid record ID');
  return id;
};

const upcoming = (date: 'startDateTime' | 'startDatetime') => `${date} >= now and ${date} < now + 14 days`;

interface NeedsYouQuery<Row> {
  entity: 'CourseClass' | 'Session';
  columns: string;
  predicates: string[];
  project: (row: NeedsYouRow, first: string, second: string) => Row | undefined;
}

const getNeedsYouRows = async <Row extends NeedsYouRow>(
  { entity, columns, predicates, project }: NeedsYouQuery<Row>, isCurrent: () => boolean
): Promise<Row[]> => {
  const search = predicates.filter(Boolean).join(' and ');
  const flagged: Row[] = [];
  let lastId = 0;

  while (isCurrent()) {
    const pageStart = lastId;
    const { rows } = await EntityService.getPlainRecords(entity, columns, `${search} and id > ${lastId}`, PAGE_SIZE, 0, 'id', true);
    if (!isCurrent()) return [];
    if (!Array.isArray(rows)) throw new Error('Missing queue rows');

    for (const row of rows) {
      const id = readId(row.id);
      if (id <= pageStart || id < lastId) throw new Error('Queue page did not advance');
      if (id === lastId) continue;
      lastId = id;

      if (row.values?.length !== 6) throw new Error('Invalid queue projection');
      const [name, code, start, first, second, zone] = row.values;
      if (!name || !code || !Number.isFinite(Date.parse(start))) throw new Error('Invalid queue record');
      const match = project({ id, name, code, start, zone }, first, second);
      if (match) flagged.push(match);
    }

    if (rows.length < PAGE_SIZE) {
      return flagged.sort((first, second) => Date.parse(first.start) - Date.parse(second.start) || first.id - second.id);
    }
  }

  return [];
};

export const getNeedsYouClasses = (categoryIds: readonly number[], isCurrent: () => boolean) => getNeedsYouRows<NeedsYouClassRow>({
  entity: 'CourseClass',
  columns: CLASS_COLUMNS,
  predicates: [
    'isCancelled is false',
    'isActive is true',
    'minimumPlaces > 0',
    upcoming('startDateTime'),
    todayCategoryPredicate('course', categoryIds)
  ],
  project: (row, minimumValue, bookedValue) => {
    const minimum = readCount(minimumValue);
    const booked = readCount(bookedValue);
    return booked < minimum ? { ...row, booked, minimum } : undefined;
  }
}, isCurrent);

export const getNeedsYouMissingTutors = (categoryIds: readonly number[], isCurrent: () => boolean) => (
  getNeedsYouRows<NeedsYouMissingTutorRow>({
    entity: 'Session',
    columns: SESSION_COLUMNS,
    predicates: [
      'courseClass.isCancelled is false',
      upcoming('startDatetime'),
      todayCategoryPredicate('courseClass.course', categoryIds)
    ],
    project: (row, classIdValue, tutorsEmpty) => {
      const classId = readId(classIdValue);
      if (tutorsEmpty === 'true') return { ...row, classId, reason: 'missingTutor' };
      if (tutorsEmpty !== 'false') throw new Error('Invalid session tutor assignment');
      return undefined;
    }
  }, isCurrent)
);
