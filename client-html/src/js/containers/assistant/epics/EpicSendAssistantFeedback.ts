/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { Epic, ofType } from "redux-observable";
import { from, Observable, of } from "rxjs";
import { catchError, mergeMap } from "rxjs/operators";
import { getUserPreferences } from "../../../common/actions";
import FetchErrorHandler from "../../../common/api/fetch-errors-handlers/FetchErrorHandler";
import { ASSISTANT_AVAILABLE_KEY } from "../../../constants/Config";
import { SEND_ASSISTANT_FEEDBACK, sendAssistantFeedbackFailed, sendAssistantFeedbackFulfilled } from "../actions";
import AssistantService from "../services/AssistantService";

// Not EpicUtils.Create: rating a reply must not block the page with the global fetch progress.
// The panel shows the error under the reply instead.
export const EpicSendAssistantFeedback: Epic<any, any> = (action$: Observable<any>): Observable<any> => action$.pipe(
  ofType(SEND_ASSISTANT_FEEDBACK),
  mergeMap(({ payload }) => from(AssistantService.sendFeedback({
    replyId: payload.replyId,
    rating: payload.rating,
    comment: payload.comment || undefined
  })).pipe(
    mergeMap(() => of(sendAssistantFeedbackFulfilled(payload.replyId))),
    catchError(response => {
      const failed = sendAssistantFeedbackFailed(payload.replyId, response?.data?.errorMessage || $t("assistant_feedback_failed"));
      switch (response?.status) {
        case 401:
          return of(failed, ...FetchErrorHandler(response));
        case 403:
          // the assistant was turned off for the user: reloads the availability, which hides the button
          return of(failed, getUserPreferences([ASSISTANT_AVAILABLE_KEY]));
        default:
          return of(failed);
      }
    })
  ))
);
