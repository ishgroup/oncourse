/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  GET_PILOT_CLASSES_FULFILLED,
  getPilotClasses,
  getTodayView,
  saveTodayView,
  TODAY_VIEW_RESULT
} from '../../js/containers/dashboard/actions';
import { pilotClassQuery } from '../../js/containers/dashboard/pilot';
import { dashboardReducer } from '../../js/containers/dashboard/reducers';
import { readTodayCategoryIds, resolveTodayCategories, todayCategoryPredicate } from '../../js/containers/dashboard/todayView';
import { POST_AUTHENTICATION_FULFILLED } from '../../js/containers/login/actions';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';

const categories = [
  { id: 10, name: 'Trades', children: [{ id: 11, name: 'Introductory' }, { id: 12, name: 'Advanced' }] },
  { id: 20, name: 'Community', children: [{ id: 21, name: 'Introductory' }] }
];

it('keeps the scope on stable IDs when subject labels overlap and a saved category disappears', () => {
  const scope = resolveTodayCategories(categories, [11, 20, 333]);
  expect(scope).toEqual({ ids: [11, 20, 21], labels: ['Trades › Introductory', 'Community'], missingIds: [333] });
  const filter = todayCategoryPredicate('course', scope.ids);
  expect(filter).toBe('course.taggingRelations.tag.id in (11,20,21)');
  expect(pilotClassQuery('Animal', new Date('2026-12-03T01:00:00Z'), filter)).toContain(`and ${filter} and (`);
});

it('can distinguish a cleared preference from a malformed or unavailable response', () => {
  expect(readTodayCategoryIds('')).toEqual([]);
  expect(readTodayCategoryIds('[]')).toEqual([]);
  expect(readTodayCategoryIds('[21,11,21]')).toEqual([11,21]);
  expect(() => readTodayCategoryIds(undefined)).toThrow();
  expect(() => readTodayCategoryIds('["21"]')).toThrow();
});

it('discards saved-view and class results from before an authentication change', () => {
  const savedView = getTodayView(1);
  const classes = getPilotClasses('animal', [11], 1);
  const oldSession = dashboardReducer(dashboardReducer(undefined, savedView), classes);
  const newSession = dashboardReducer(oldSession, { type: POST_AUTHENTICATION_FULFILLED, payload: true });
  expect(newSession.sessionEpoch).toBe(2);
  expect(newSession.todayView).toBeUndefined();
  expect(newSession.pilotClasses).toBeUndefined();
  expect(dashboardReducer(newSession, savedView)).toBe(newSession);
  expect(dashboardReducer(newSession, classes)).toBe(newSession);

  const freshView = getTodayView(newSession.sessionEpoch);
  const freshClasses = getPilotClasses('animal', [11], newSession.sessionEpoch);
  const current = dashboardReducer(dashboardReducer(newSession, freshView), freshClasses);
  expect(dashboardReducer(current, {
    type: TODAY_VIEW_RESULT, payload: { ...savedView.payload, status: 'ready', selectedIds: [11] }
  })).toBe(current);
  expect(dashboardReducer(current, {
    type: GET_PILOT_CLASSES_FULFILLED, payload: { ...classes.payload, status: 'ready', rows: [] }
  })).toBe(current);

  expect(dashboardReducer(current, {
    type: TODAY_VIEW_RESULT, payload: { ...freshView.payload, status: 'ready', categories, selectedIds: [21] }
  }).todayView.selectedIds).toEqual([21]);
});

it('clears the session on logout and retains it after a successful login check', () => {
  const state = dashboardReducer(undefined, getTodayView(1));
  expect(dashboardReducer(state, { type: GET_IS_LOGGED_FULFILLED, payload: true })).toBe(state);
  const expired = dashboardReducer(state, { type: GET_IS_LOGGED_FULFILLED, payload: false });
  expect(expired.sessionEpoch).toBe(2);
  expect(expired.todayView).toBeUndefined();
});

it('keeps the current selection active until a verified save result arrives', () => {
  const load = getTodayView(1);
  const loaded = dashboardReducer(dashboardReducer(undefined, load), {
    type: TODAY_VIEW_RESULT, payload: { ...load.payload, status: 'ready', categories, selectedIds: [11] }
  });
  const save = saveTodayView(1, [21]);
  const pending = dashboardReducer(loaded, save);
  expect(pending.todayView.selectedIds).toEqual([11]);
  expect(dashboardReducer(pending, {
    type: TODAY_VIEW_RESULT, payload: { ...save.payload, saveStatus: 'saved' }
  }).todayView.selectedIds).toEqual([21]);
});
