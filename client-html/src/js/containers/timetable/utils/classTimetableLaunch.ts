/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { isGippslandPilot } from '../../dashboard/pilot';

export const getGippslandClassTimetableSearch = (pathname: string, params: URLSearchParams) => {
  const search = params.get('search');
  return isGippslandPilot() && pathname === '/timetable' && /^courseClass\.id is [1-9]\d*$/.test(search)
    ? search
    : undefined;
};
