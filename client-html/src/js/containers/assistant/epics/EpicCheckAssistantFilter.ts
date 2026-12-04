/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { Epic, ofType } from "redux-observable";
import { from, Observable, of } from "rxjs";
import { catchError, map, switchMap } from "rxjs/operators";
import FetchErrorHandler from "../../../common/api/fetch-errors-handlers/FetchErrorHandler";
import { CHECK_ASSISTANT_FILTER, checkAssistantFilterFulfilled } from "../actions";
import AssistantService from "../services/AssistantService";
import { openFilteredList } from "../utils/filters";

const check = (payload: any): Observable<any> => from(AssistantService.validateSearch(payload.entity, payload.search)).pipe(
  map(result => {
    if (result?.valid) {
      openFilteredList(payload.route, payload.search);
      return checkAssistantFilterFulfilled(payload.key, []);
    }
    // an invalid search is never applied
    return checkAssistantFilterFulfilled(payload.key, result?.errors?.length
      ? result.errors
      : [{ message: $t("assistant_filter_check_failed") }]);
  }),
  catchError(response => {
    const failed = checkAssistantFilterFulfilled(payload.key, [{
      message: response?.data?.errorMessage || $t("assistant_filter_check_failed")
    }]);
    return response?.status === 401 ? of(failed, ...FetchErrorHandler(response)) : of(failed);
  })
);

// Not EpicUtils.Create: checking a search must not block the page with the global fetch progress, and its errors show
// under the card. The search checked last is the one applied.
export const EpicCheckAssistantFilter: Epic<any, any> = (action$: Observable<any>): Observable<any> => action$.pipe(
  ofType(CHECK_ASSISTANT_FILTER),
  switchMap(({ payload }) => check(payload))
);
