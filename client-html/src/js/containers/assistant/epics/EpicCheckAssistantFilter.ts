/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { Epic, ofType } from "redux-observable";
import { from, Observable, of } from "rxjs";
import {
  catchError, groupBy, map, mergeMap, switchMap
} from "rxjs/operators";
import FetchErrorHandler from "../../../common/api/fetch-errors-handlers/FetchErrorHandler";
import { CHECK_ASSISTANT_FILTER, checkAssistantFilterFulfilled } from "../actions";
import AssistantService from "../services/AssistantService";

// only the result: the list is opened by EpicOpenAssistantFilter, once the result is known to be the card's current one
const check = (payload: any): Observable<any> => from(AssistantService.validateSearch(payload.entity, payload.search)).pipe(
  map(result => checkAssistantFilterFulfilled(payload.id, payload.key, payload.search, result?.valid
    ? []
    // an invalid search is never applied
    : result?.errors?.length ? result.errors : [{ message: $t("assistant_filter_check_failed") }])),
  catchError(response => {
    const failed = checkAssistantFilterFulfilled(payload.id, payload.key, payload.search, [{
      message: response?.data?.errorMessage || $t("assistant_filter_check_failed")
    }]);
    return response?.status === 401 ? of(failed, ...FetchErrorHandler(response)) : of(failed);
  })
);

// Not EpicUtils.Create: checking a search must not block the page with the global fetch progress, and its errors show
// under the card. Each card is checked on its own: the search a card checked last is the one applied, and checking
// another card meanwhile doesn't cancel it.
export const EpicCheckAssistantFilter: Epic<any, any> = (action$: Observable<any>): Observable<any> => action$.pipe(
  ofType(CHECK_ASSISTANT_FILTER),
  groupBy(({ payload }) => payload.key),
  mergeMap(card$ => card$.pipe(switchMap(({ payload }) => check(payload))))
);
