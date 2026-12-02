/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { getTodayView, saveTodayView, TODAY_VIEW_RESULT } from '../../js/containers/dashboard/actions';
import { pilotClassQuery } from '../../js/containers/dashboard/pilot';
import { dashboardReducer } from '../../js/containers/dashboard/reducers';
import { readTodayCategoryIds, resolveTodayCategories, todayCategoryPredicate } from '../../js/containers/dashboard/todayView';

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

it('ignores a saved view response from a previous user', () => {
  const janice = getTodayView(51);
  const otherUser = getTodayView(65);
  const state = dashboardReducer(dashboardReducer(undefined, janice), otherUser);
  expect(dashboardReducer(state, {
    type: TODAY_VIEW_RESULT, payload: { ...janice.payload, status: 'ready', selectedIds: [11] }
  })).toBe(state);
  expect(state.todayView.ownerId).toBe(65);
});

it('keeps the current selection active until a verified save result arrives', () => {
  const load = getTodayView(51);
  const loaded = dashboardReducer(dashboardReducer(undefined, load), {
    type: TODAY_VIEW_RESULT, payload: { ...load.payload, status: 'ready', categories, selectedIds: [11] }
  });
  const save = saveTodayView(51, [21]);
  const pending = dashboardReducer(loaded, save);
  expect(pending.todayView.selectedIds).toEqual([11]);
  expect(dashboardReducer(pending, {
    type: TODAY_VIEW_RESULT, payload: { ...save.payload, saveStatus: 'saved' }
  }).todayView.selectedIds).toEqual([21]);
});
