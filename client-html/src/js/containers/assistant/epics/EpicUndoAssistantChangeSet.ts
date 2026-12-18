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
import { assistantChangeSetDecided, assistantChangeSetFailed, UNDO_ASSISTANT_CHANGE_SET } from "../actions";
import AssistantService from "../services/AssistantService";

const undo = (changeSetId: string): Observable<any> => from(AssistantService.undoChangeSet(changeSetId)).pipe(
  map(result => assistantChangeSetDecided(result.changeSetId, result.status, false)),
  catchError(response => {
    const message = response?.data?.errorMessage || $t("assistant_change_undo_failed");
    // 409: it can't be undone, and the server says where it is
    const conflict: AssistantChangeSetStatus = response?.status === 409 ? response?.data?.status : undefined;
    // undone already, e.g. in another tab: shown as if undone here
    if (conflict === "undone") {
      return of(assistantChangeSetDecided(changeSetId, conflict, false));
    }
    let failed;
    switch (conflict) {
      // still being undone by another request: Check again asks how it ended
      case "undoing":
        failed = assistantChangeSetFailed(changeSetId, message, conflict);
        break;
      // still applied, but its records changed since, or it can't be undone: the card stops offering Undo
      case "applied":
        failed = assistantChangeSetFailed(changeSetId, message, conflict, Boolean(response?.data?.canUndo));
        break;
      default:
        // 404: the server no longer has it, e.g. the session ended or the conversation was restarted: the change
        // stays made, and can't be undone from the card any more. Any other 409 can't be undone either
        failed = assistantChangeSetFailed(changeSetId, message, undefined,
          response?.status === 404 || response?.status === 409 ? false : undefined);
    }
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
// The server undoes a change set at most once whatever comes.
export const EpicUndoAssistantChangeSet: Epic<any, any> = (action$: Observable<any>): Observable<any> => action$.pipe(
  ofType(UNDO_ASSISTANT_CHANGE_SET),
  concatMap(({ payload }) => undo(payload.changeSetId))
);
