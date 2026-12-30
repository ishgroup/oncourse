/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantConversation } from "@api/model";
import { Epic } from "redux-observable";
import { getUserPreferences } from "../../../common/actions";
import { IAction } from "../../../common/actions/IshAction";
import FetchErrorHandler from "../../../common/api/fetch-errors-handlers/FetchErrorHandler";
import * as EpicUtils from "../../../common/epics/EpicUtils";
import { ASSISTANT_AVAILABLE_KEY } from "../../../constants/Config";
import { GET_ASSISTANT_CONVERSATION, getAssistantConversationFulfilled } from "../actions";
import AssistantService from "../services/AssistantService";

interface LoadedConversation {
  conversation: AssistantConversation;
  // of the conversation in the state when it was requested
  revision: number;
}

export const assistantLoadErrorActions = (response: any): IAction<any>[] => {
  switch (response?.status) {
    case 401:
      // the session expired: redirects to the login page, which also clears the conversation
      return FetchErrorHandler(response);
    case 403:
      // the assistant was turned off for the user: reloads the availability, which hides the button
      return [getUserPreferences([ASSISTANT_AVAILABLE_KEY])];
    default:
      // the conversation is loaded again when the tab or the panel is shown, the panel works without it meanwhile
      return [];
  }
};

// Loaded quietly when the app starts, the panel opens and the tab is shown again: the conversation of the user's
// login session is kept on the server, so it is the same after a reload and in other tabs.
const request: EpicUtils.Request<LoadedConversation, any> = {
  type: GET_ASSISTANT_CONVERSATION,
  hideLoadIndicator: true,
  getData: (payload, state) => {
    const revision = state.assistant.revision;
    return AssistantService.getConversation().then(conversation => ({ conversation, revision }));
  },
  processData: ({ conversation, revision }) => [getAssistantConversationFulfilled(conversation, revision)],
  processError: response => assistantLoadErrorActions(response)
};

export const EpicGetAssistantConversation: Epic<any, any> = EpicUtils.Create(request);
