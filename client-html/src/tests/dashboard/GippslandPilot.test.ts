/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { getPilotClasses, GET_PILOT_CLASSES_FULFILLED } from '../../js/containers/dashboard/actions';
import { pilotClassQuery } from '../../js/containers/dashboard/pilot';
import { dashboardReducer } from '../../js/containers/dashboard/reducers';

it('looks up active classes by full code using the separate course and class code fields', () => {
  const query = pilotClassQuery('ACM20121-DEMO15', new Date('2026-12-02T18:00:00Z'));

  expect(query).toContain('endDateTime > 2026-12-03 05:00');
  expect(query).toContain('isCancelled is false and isActive is true');
  expect(query).toContain('(course.code contains "ACM20121" and code contains "DEMO15")');
});

it('keeps an ordinary search term inside its quoted AQL value', () => {
  const query = pilotClassQuery('"Animal Care"', new Date('2026-12-02T18:00:00Z'));

  expect(query).toContain('course.name contains "Animal Care"');
  expect(query).not.toContain('""');
});

it('ignores late class search results after the user has entered another search', () => {
  const first = getPilotClasses('animal', [], 1);
  const second = getPilotClasses('traffic', [], 1);
  const current = dashboardReducer(dashboardReducer(undefined, first), second);

  const stale = dashboardReducer(current, {
    type: GET_PILOT_CLASSES_FULFILLED,
    payload: { ...first.payload, status: 'ready', rows: [{ id: 1, name: 'Animal Care' }] }
  });

  expect(stale).toBe(current);
  expect(stale.pilotClasses.query).toBe('traffic');
});
