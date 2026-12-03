/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Epic } from 'redux-observable';
import * as EpicUtils from '../../../common/epics/EpicUtils';
import { State } from '../../../reducers/state';
import { GET_TODAY_NEEDS_YOU, GET_TODAY_NEEDS_YOU_FULFILLED, getTodayNeedsYou } from '../actions';
import { getNeedsYouClasses, NeedsYouClassRow } from '../needsYou';
import { CLASS_LIST_ACCESS, isGippslandPilot } from '../pilot';

type Query = ReturnType<typeof getTodayNeedsYou>['payload'];

export const EpicGetTodayNeedsYou: Epic<any, any, State> = (action$, state$, dependencies) => {
  const request: EpicUtils.Request<NeedsYouClassRow[], Query> = {
    type: GET_TODAY_NEEDS_YOU,
    hideLoadIndicator: true,
    getData: ({ categoryIds, requestId, sessionEpoch }) => {
      const isCurrent = () => {
        const state = state$.value;
        return state.preferences.isLogged === true && state.access[CLASS_LIST_ACCESS]?.['GET'] === true
          && state.dashboard.sessionEpoch === sessionEpoch && state.dashboard.needsYou?.requestId === requestId;
      };

      return isGippslandPilot() ? getNeedsYouClasses(categoryIds, isCurrent) : Promise.resolve([]);
    },
    processData: (rows, _state, payload) => [{
      type: GET_TODAY_NEEDS_YOU_FULFILLED,
      payload: { ...payload, status: 'ready', rows }
    }],
    processError: (_error, payload) => [{
      type: GET_TODAY_NEEDS_YOU_FULFILLED,
      payload: { ...payload, status: 'error', rows: [] }
    }]
  };

  return EpicUtils.Create(request)(action$, state$, dependencies);
};
