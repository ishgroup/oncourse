/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { DataResponse } from '@api/model';
import * as EpicUtils from '../../../common/epics/EpicUtils';
import EntityService from '../../../common/services/EntityService';
import { GET_PILOT_CLASSES, GET_PILOT_CLASSES_FULFILLED } from '../actions';
import { CLASS_LIST_ACCESS, isGippslandPilot, pilotClassQuery } from '../pilot';

type Query = { requestId: number; query: string };

const request: EpicUtils.Request<DataResponse, Query> = {
  type: GET_PILOT_CLASSES,
  hideLoadIndicator: true,
  getData: ({ query }, state) => {
    if (!isGippslandPilot() || state.access[CLASS_LIST_ACCESS]?.['GET'] !== true) {
      return Promise.reject(new Error('Class list access required'));
    }
    return EntityService.getPlainRecords('CourseClass', 'course.name,uniqueCode,startDateTime', pilotClassQuery(query), 8, 0, 'startDateTime', true);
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
