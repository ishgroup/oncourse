/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Session } from '@api/model';
import { parseISO } from 'date-fns';

const ISO_SESSION_TIME = /^(\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?)(Z|[+-](?:[01]\d|2[0-3]):?[0-5]\d)?$/i;

export const classSessionTimestamp = (value: string | undefined): number | undefined => {
  if (typeof value !== 'string') return undefined;
  const parts = ISO_SESSION_TIME.exec(value);
  if (!parts) return undefined;

  // The timetable API describes its timestamps as UTC, including older values without an offset.
  const timestamp = parseISO(`${parts[1]}${parts[2] || 'Z'}`.toUpperCase()).getTime();
  return Number.isFinite(timestamp) ? timestamp : undefined;
};

interface ClassSession {
  session: Session;
  status: 'inProgress' | 'upcoming';
}

export const selectClassSession = (sessions: readonly Session[] | undefined, now: Date | number = Date.now()): ClassSession | undefined => {
  const current = typeof now === 'number' ? now : now.getTime();
  if (!Number.isFinite(current)) return undefined;

  let selected: ClassSession | undefined;
  let earliestStart = Infinity;
  (sessions ?? []).forEach(session => {
    const start = classSessionTimestamp(session?.start);
    if (start === undefined || start >= earliestStart) return;

    const end = classSessionTimestamp(session.end);
    const hasEnd = session.end !== undefined && session.end !== null;
    if (hasEnd && (end === undefined || end <= start)) return;
    if (start <= current && (end === undefined || end <= current)) return;

    selected = { session, status: start <= current ? 'inProgress' : 'upcoming' };
    earliestStart = start;
  });
  return selected;
};

interface ClassCapacity {
  booked?: number;
  maximum?: number;
  percent?: number;
  status: 'unknown' | 'noCapacity' | 'available' | 'full' | 'overbooked';
}

const placeCount = (value: number | undefined) => Number.isSafeInteger(value) && value >= 0 ? value : undefined;

export const classCapacity = (bookedValue?: number, maximumValue?: number): ClassCapacity => {
  const booked = placeCount(bookedValue);
  const maximum = placeCount(maximumValue);
  if (booked === undefined || maximum === undefined) return { booked, maximum, status: 'unknown' };
  if (maximum === 0) return { booked, maximum, status: booked > 0 ? 'overbooked' : 'noCapacity' };

  const status = booked > maximum ? 'overbooked' : booked === maximum ? 'full' : 'available';
  return { booked, maximum, status, percent: Math.min(100, booked / maximum * 100) };
};

export const formatClassCapacityLabel = (template: string, booked: number, maximum: number) => (
  template.replace(/\{[01]\}/g, token => String(token === '{0}' ? booked : maximum))
);
