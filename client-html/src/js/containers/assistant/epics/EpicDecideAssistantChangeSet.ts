/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantChangeSetStatus } from "@api/model";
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

// the statuses of a 409 the card shows with the server's message: being applied or undone by another request, stale
// or expired
const CONFLICT_STATUSES: AssistantChangeSetStatus[] = ["applying", "undoing", "stale", "expired"];

const decide = (type: string, changeSetId: string): Observable<any> => from(type === CONFIRM_ASSISTANT_CHANGE_SET
  ? AssistantService.confirmChangeSet(changeSetId)
  : AssistantService.cancelChangeSet(changeSetId)).pipe(
  map(result => assistantChangeSetDecided(result.changeSetId, result.status, result.canUndo)),
  catchError(response => {
    const message = response?.data?.errorMessage || $t(type === CONFIRM_ASSISTANT_CHANGE_SET
      ? "assistant_change_confirm_failed"
      : "assistant_change_cancel_failed");
    // 409: it no longer waits for the user, and the server says where it is, e.g. confirmed or cancelled in another
    // tab: the card shows that, as if decided here
    const conflict: AssistantChangeSetStatus = response?.status === 409 ? response?.data?.status : undefined;
    if (conflict === "applied" || conflict === "cancelled") {
      return of(assistantChangeSetDecided(changeSetId, conflict, response?.data?.canUndo));
    }
    // confirmed and then undone, e.g. in another tab
    if (conflict === "undone") {
      return of(assistantChangeSetDecided(changeSetId, conflict, false));
    }
    // 404: the server no longer has it, the session ended or the conversation was restarted. A 409 without a status
    // the card knows is taken for stale: either way it can't be confirmed any more, so the card stops offering it
    const status: AssistantChangeSetStatus = response?.status === 404
      ? "expired"
      : response?.status === 409 ? (CONFLICT_STATUSES.includes(conflict) ? conflict : "stale") : undefined;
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
