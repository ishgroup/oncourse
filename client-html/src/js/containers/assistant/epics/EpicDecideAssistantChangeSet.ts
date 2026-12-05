/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { Epic, ofType } from "redux-observable";
import { from, Observable, of } from "rxjs";
import { catchError, concatMap, map } from "rxjs/operators";
import { getUserPreferences } from "../../../common/actions";
import FetchErrorHandler from "../../../common/api/fetch-errors-handlers/FetchErrorHandler";
import { ASSISTANT_AVAILABLE_KEY } from "../../../constants/Config";
import {
  assistantChangeSetDecided,
  assistantChangeSetFailed,
  CANCEL_ASSISTANT_CHANGE_SET,
  CONFIRM_ASSISTANT_CHANGE_SET
} from "../actions";
import AssistantService from "../services/AssistantService";

const decide = (type: string, changeSetId: string): Observable<any> => from(type === CONFIRM_ASSISTANT_CHANGE_SET
  ? AssistantService.confirmChangeSet(changeSetId)
  : AssistantService.cancelChangeSet(changeSetId)).pipe(
  map(result => assistantChangeSetDecided(result.changeSetId, result.status)),
  catchError(response => {
    const message = response?.data?.errorMessage || $t(type === CONFIRM_ASSISTANT_CHANGE_SET
      ? "assistant_change_confirm_failed"
      : "assistant_change_cancel_failed");
    // 404: the server no longer has it, the session ended or the conversation was restarted; 409: it is out of date,
    // e.g. a record changed since the proposal, or it was confirmed or cancelled in another tab. Either way it can't
    // be confirmed any more, so the card stops offering it
    const status = response?.status === 404 ? "expired" : response?.status === 409 ? "stale" : undefined;
    const failed = assistantChangeSetFailed(changeSetId, message, status);
    switch (response?.status) {
      case 401:
        return of(failed, ...FetchErrorHandler(response));
      case 403:
        // the assistant may have been turned off for the user: reloads the availability, which hides the button
        return of(failed, getUserPreferences([ASSISTANT_AVAILABLE_KEY]));
      default:
        return of(failed);
    }
  })
);

// Not EpicUtils.Create: the card shows its own progress and errors, and the page isn't blocked meanwhile.
// Decisions are sent one after another; the server applies a change set at most once whatever comes.
export const EpicDecideAssistantChangeSet: Epic<any, any> = (action$: Observable<any>): Observable<any> => action$.pipe(
  ofType(CONFIRM_ASSISTANT_CHANGE_SET, CANCEL_ASSISTANT_CHANGE_SET),
  concatMap(({ type, payload }) => decide(type, payload.changeSetId))
);
