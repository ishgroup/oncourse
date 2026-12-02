/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import * as EpicUtils from '../../../common/epics/EpicUtils';
import UserPreferenceService from '../../../common/services/UserPreferenceService';
import { State } from '../../../reducers/state';
import TagsService from '../../tags/services/TagsService';
import { GET_TODAY_VIEW, SAVE_TODAY_VIEW, TODAY_VIEW_RESULT } from '../actions';
import { isGippslandPilot } from '../pilot';
import { courseCategories, normaliseCategoryIds, readTodayCategoryIds, resolveTodayCategories, TODAY_VIEW_KEY } from '../todayView';

type RequestId = { ownerId: number; requestId: number };
type SaveRequest = RequestId & { selectedIds: number[] };

const requireCurrentUser = (state: State, ownerId: number) => {
  if (!isGippslandPilot() || !ownerId || !state.preferences.isLogged || state.systemUser.id !== ownerId) {
    throw new Error('Today view account required');
  }
};

const result = ({ ownerId, requestId }: RequestId, changes) => [{
  type: TODAY_VIEW_RESULT,
  payload: { ownerId, requestId, ...changes }
}];

const readSaved = async () => {
  const values = await UserPreferenceService.getUserPreferencesByKeys([TODAY_VIEW_KEY]);
  return readTodayCategoryIds(values[TODAY_VIEW_KEY]);
};

export const EpicGetTodayView = EpicUtils.Create({
  type: GET_TODAY_VIEW,
  hideLoadIndicator: true,
  getData: async ({ ownerId }: RequestId, state) => {
    requireCurrentUser(state, ownerId);
    const [selectedIds, tags] = await Promise.all([readSaved(), TagsService.getTags('Course')]);
    return { selectedIds, categories: courseCategories(tags) };
  },
  processData: (data, _state, payload) => result(payload, { status: 'ready', ...data }),
  processError: (_error, payload) => result(payload, { status: 'error' })
});

export const EpicSaveTodayView = EpicUtils.Create({
  type: SAVE_TODAY_VIEW,
  hideLoadIndicator: true,
  getData: async ({ ownerId, selectedIds }: SaveRequest, state) => {
    requireCurrentUser(state, ownerId);
    const view = state.dashboard.todayView;
    if (view?.ownerId !== ownerId || view.status !== 'ready') throw new Error('Today view unavailable');
    const ids = normaliseCategoryIds(selectedIds);
    if (resolveTodayCategories(view.categories, ids).missingIds.length) throw new Error('Today category unavailable');
    await UserPreferenceService.setUserPreferenceByKey({ key: TODAY_VIEW_KEY, value: JSON.stringify(ids) });
    const saved = await readSaved();
    if (saved.join(',') !== ids.join(',')) throw new Error('Today view did not persist');
    return saved;
  },
  processData: (selectedIds, _state, payload) => result(payload, { saveStatus: 'saved', selectedIds }),
  processError: (_error, payload) => result(payload, { saveStatus: 'error' })
});
