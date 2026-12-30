/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { Epic, ofType, StateObservable } from "redux-observable";
import { from, merge, Observable, of } from "rxjs";
import { catchError, exhaustMap, filter, map, takeUntil } from "rxjs/operators";
import { getUserPreferences } from "../../../common/actions";
import { IAction } from "../../../common/actions/IshAction";
import FetchErrorHandler from "../../../common/api/fetch-errors-handlers/FetchErrorHandler";
import { ASSISTANT_AVAILABLE_KEY } from "../../../constants/Config";
import { getLocation } from "../../../constants/Navigation";
import { State } from "../../../reducers/state";
import { GET_IS_LOGGED_FULFILLED } from "../../preferences/actions";
import {
  RESTART_ASSISTANT_CONVERSATION_FULFILLED,
  SEND_ASSISTANT_MESSAGE,
  sendAssistantMessageFulfilled,
  sendAssistantMessageRejected
} from "../actions";
import AssistantService from "../services/AssistantService";

const fallbackErrorMessage = (status: number): string => {
  switch (status) {
    case 409:
      return $t("assistant_busy_wait_for_reply");
    case 429:
      return $t("assistant_too_many_messages");
    default:
      return $t("assistant_unavailable_try_again");
  }
};

export const assistantErrorActions = (response: any): IAction<any>[] => {
  // stops the thinking progress even if nothing else follows
  const rejected = sendAssistantMessageRejected(response?.data?.errorMessage || fallbackErrorMessage(response?.status));

  switch (response?.status) {
    case 401:
      // redirects to the login page, which also clears the conversation
      return [rejected, ...FetchErrorHandler(response)];
    case 403:
      // the assistant was turned off for the user: reloads the availability, which hides the button
      return [rejected, getUserPreferences([ASSISTANT_AVAILABLE_KEY])];
    default:
      return [rejected];
  }
};

// Not EpicUtils.Create: a reply can take half a minute, and the global fetch progress would block the page meanwhile.
// The panel shows its own progress and errors instead. Messages sent while waiting for a reply are ignored.
// The reply is dropped when the user is logged out or restarts the conversation meanwhile: it is not for the next user
// in the tab or the next conversation, and their messages are not ignored while it is waited for.
export const EpicSendAssistantMessage: Epic<any, any> = (
  action$: Observable<any>,
  state$: StateObservable<State>
): Observable<any> => action$.pipe(
  ofType(SEND_ASSISTANT_MESSAGE),
  exhaustMap(({ payload }) => from(AssistantService.sendMessage({
    conversationId: state$.value.assistant?.conversationId || undefined,
    text: payload.text,
    // the message's own, e.g. for "Show me how", or the switch in the header
    guidanceOnly: typeof payload.guidanceOnly === "boolean" ? payload.guidanceOnly : Boolean(state$.value.assistant?.guidanceOnly),
    // the screen the user is on, e.g. /contact/12 for "this student": the path of the router's own location, which
    // the routes match; the server also finds /contact/<id> under a base path
    page: getLocation().pathname
  })).pipe(
    // before catchError, which dispatches the logout of a 401 to this message itself
    takeUntil(merge(
      action$.pipe(ofType(GET_IS_LOGGED_FULFILLED), filter(action => action.payload === false)),
      action$.pipe(ofType(RESTART_ASSISTANT_CONVERSATION_FULFILLED))
    )),
    map(reply => sendAssistantMessageFulfilled(reply)),
    catchError(response => of(...assistantErrorActions(response)))
  ))
);
