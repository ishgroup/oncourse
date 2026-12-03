/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { formatInTimeZone } from 'date-fns-tz';

export const isGippslandPilot = () => typeof window !== 'undefined' && window.location.hostname === 'tafevic.cloud.oncourse.cc';
export const COMPACT_DASHBOARD_QUERY = '(max-width: 700px)';

export const CLASS_LIST_ACCESS = '/a/v1/list/plain?entity=CourseClass';
export const SESSION_LIST_ACCESS = '/a/v1/list/plain?entity=Session';
export const ENROLMENT_LIST_ACCESS = '/a/v1/list/plain?entity=Enrolment';
export const FUNDING_WORKSPACE_PATH = '/workspace/funding';
export const classWorkspacePath = (id: number) => `/workspace/class/${id}`;

export interface PilotClassRow {
  id: number;
  name: string;
  code: string;
  start: string;
}

export interface PilotClassList {
  requestId: number;
  query: string;
  sessionEpoch: number;
  scopeKey: string;
  status: 'loading' | 'ready' | 'error';
  rows: PilotClassRow[];
}

export const pilotClassQuery = (search: string, date = new Date(), categoryPredicate = '') => {
  const query = search.replace(/["\\]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 80);
  const currentDateTime = formatInTimeZone(date, 'Australia/Sydney', 'yyyy-MM-dd HH:mm');
  const closesAfterNow = `endDateTime > ${currentDateTime}`;
  const open = query ? `(${closesAfterNow} or (type is DISTANT_LEARNING and endDateTime is null))` : closesAfterNow;
  const upcoming = ['isCancelled is false', 'isActive is true', open, categoryPredicate].filter(Boolean).join(' and ');
  if (!query) return `${upcoming} and startDateTime >= ${currentDateTime.slice(0, 10)} 00:00`;

  const terms = [`course.name contains "${query}"`, `course.code contains "${query}"`, `code contains "${query}"`];
  const divider = query.lastIndexOf('-');
  if (divider > 0 && divider < query.length - 1) {
    terms.push(`(course.code contains "${query.slice(0, divider)}" and code contains "${query.slice(divider + 1)}")`);
  }
  return `${upcoming} and (${terms.join(' or ')})`;
};
