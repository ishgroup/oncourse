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
import { assistantChangeSetDecided, assistantChangeSetFailed, CHECK_ASSISTANT_CHANGE_SET } from "../actions";
import AssistantService from "../services/AssistantService";

const check = (changeSetId: string): Observable<any> => from(AssistantService.getChangeSet(changeSetId)).pipe(
  map(result => {
    switch (result.status) {
      // waits for the user again, e.g. the other Confirm failed before saving: the card offers Confirm again;
      // applied or cancelled: shown as if decided here
      case "proposed":
      case "applied":
      case "cancelled":
      case "undone":
        return assistantChangeSetDecided(changeSetId, result.status, result.status === "undone" ? false : result.canUndo);
      // still being applied: Check again stays. Stale or expired: it can't be confirmed any more
      default:
        return assistantChangeSetFailed(changeSetId, result.errorMessage || $t("assistant_change_check_failed"), result.status);
    }
  }),
  catchError(response => {
    const message = response?.data?.errorMessage || $t("assistant_change_check_failed");
    // the server no longer has it: the session ended or the conversation was restarted
    const failed = assistantChangeSetFailed(changeSetId, message, response?.status === 404 ? "expired" : undefined);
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

// Check again on a card still being applied by another request: only reads where the change set is, never confirms
// it. Not EpicUtils.Create: the card shows its own progress and errors.
export const EpicCheckAssistantChangeSet: Epic<any, any> = (action$: Observable<any>): Observable<any> => action$.pipe(
  ofType(CHECK_ASSISTANT_CHANGE_SET),
  concatMap(({ payload }) => check(payload.changeSetId))
);
