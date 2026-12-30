/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Epic, ofType, StateObservable } from "redux-observable";
import { Observable } from "rxjs";
import { filter, ignoreElements, tap } from "rxjs/operators";
import { State } from "../../../reducers/state";
import { CHECK_ASSISTANT_FILTER_FULFILLED } from "../actions";
import { AssistantFilterCheck } from "../model";
import { openFilteredList } from "../utils/filters";

/**
 * @return the card's check, if the result is of it and the search is valid: a result that came after the card was
 * checked again, its check was cancelled as the user changed the search, or the conversation was cleared, isn't
 */
export const validCurrentFilterCheck = (state: State, payload: any): AssistantFilterCheck => {
  const check = state?.assistant?.filterChecks?.[payload.key];
  return check && check.id === payload.id && check.search === payload.search && !check.pending
  && !check.errors.length && !payload.errors?.length
    ? check
    : null;
};

// Opens the list with a checked search. Epics get an action after the reducer took it, so the state tells whether the
// result is still the card's current check: an out-of-date result never opens the list. A failure to open it doesn't
// change the result of the check, which the card already shows.
export const EpicOpenAssistantFilter: Epic<any, any> = (action$: Observable<any>, state$: StateObservable<State>): Observable<any> => action$.pipe(
  ofType(CHECK_ASSISTANT_FILTER_FULFILLED),
  filter(({ payload }) => Boolean(validCurrentFilterCheck(state$.value, payload))),
  tap(({ payload }) => {
    const check = validCurrentFilterCheck(state$.value, payload);
    try {
      openFilteredList(check.route, check.search);
    } catch (e) {
      console.error(e);
    }
  }),
  ignoreElements()
);
