/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { Epic } from "redux-observable";
import { getUserPreferences } from "../../../common/actions";
import { IAction } from "../../../common/actions/IshAction";
import FetchErrorHandler from "../../../common/api/fetch-errors-handlers/FetchErrorHandler";
import * as EpicUtils from "../../../common/epics/EpicUtils";
import { ASSISTANT_AVAILABLE_KEY } from "../../../constants/Config";
import {
  RESTART_ASSISTANT_CONVERSATION,
  restartAssistantConversationFailed,
  restartAssistantConversationFulfilled
} from "../actions";
import AssistantService from "../services/AssistantService";

export const assistantRestartErrorActions = (response: any): IAction<any>[] => {
  // the panel shows the error and lets the user try again
  const failed = restartAssistantConversationFailed(response?.data?.errorMessage || $t("assistant_restart_failed"));

  switch (response?.status) {
    case 401:
      // the session expired: redirects to the login page, which also clears the conversation
      return [failed, ...FetchErrorHandler(response)];
    case 403:
      // the assistant was turned off for the user: reloads the availability, which hides the button
      return [failed, getUserPreferences([ASSISTANT_AVAILABLE_KEY])];
    default:
      return [failed];
  }
};

// Clears the user's conversation on the server, then in the panel, so a reload or another tab doesn't bring it back.
// A reply still on its way is dropped (see EpicSendAssistantMessage).
const request: EpicUtils.Request = {
  type: RESTART_ASSISTANT_CONVERSATION,
  hideLoadIndicator: true,
  getData: () => AssistantService.clearConversation(),
  processData: () => [restartAssistantConversationFulfilled()],
  processError: response => assistantRestartErrorActions(response)
};

export const EpicRestartAssistantConversation: Epic<any, any> = EpicUtils.Create(request);
