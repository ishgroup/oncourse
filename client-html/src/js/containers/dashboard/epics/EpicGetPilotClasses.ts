/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { DataResponse } from '@api/model';
import * as EpicUtils from '../../../common/epics/EpicUtils';
import EntityService from '../../../common/services/EntityService';
import { GET_PILOT_CLASSES, GET_PILOT_CLASSES_FULFILLED } from '../actions';
import { CLASS_LIST_ACCESS, isGippslandPilot, pilotClassQuery } from '../pilot';
import { todayCategoryPredicate } from '../todayView';

type Query = { requestId: number; query: string; categoryIds: number[]; sessionEpoch: number; scopeKey: string };

const request: EpicUtils.Request<DataResponse, Query> = {
  type: GET_PILOT_CLASSES,
  hideLoadIndicator: true,
  getData: async ({ query, categoryIds, sessionEpoch }, state) => {
    if (!isGippslandPilot() || state.preferences.isLogged !== true
      || state.access[CLASS_LIST_ACCESS]?.['GET'] !== true || sessionEpoch !== state.dashboard.sessionEpoch) {
      throw new Error('Class list access required');
    }
    const search = pilotClassQuery(query, new Date(), todayCategoryPredicate('course', categoryIds));
    return EntityService.getPlainRecords('CourseClass', 'course.name,uniqueCode,startDateTime', search, 8, 0, 'startDateTime', true);
  },
  processData: ({ rows = [] }, _state, payload) => [{
    type: GET_PILOT_CLASSES_FULFILLED,
    payload: {
      ...payload,
      status: 'ready',
      rows: rows.filter(({ id, values }) => Number.isSafeInteger(Number(id)) && Number(id) > 0 && values?.[0])
        .map(({ id, values: [name, code, start] }) => ({ id: Number(id), name, code, start }))
    }
  }],
  processError: (_error, payload) => [{ type: GET_PILOT_CLASSES_FULFILLED, payload: { ...payload, status: 'error', rows: [] } }]
};

export const EpicGetPilotClasses = EpicUtils.Create(request);
