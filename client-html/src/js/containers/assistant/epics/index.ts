/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { combineEpics } from "redux-observable";
import { EpicDecideAssistantChangeSet } from "./EpicDecideAssistantChangeSet";
import { EpicGetAssistantConversation } from "./EpicGetAssistantConversation";
import { EpicRestartAssistantConversation } from "./EpicRestartAssistantConversation";
import { EpicSendAssistantFeedback } from "./EpicSendAssistantFeedback";
import { EpicSendAssistantMessage } from "./EpicSendAssistantMessage";
import { EpicStoreAssistantGuidanceOnly } from "./EpicStoreAssistantGuidanceOnly";

export const EpicAssistant = combineEpics(
  EpicSendAssistantMessage,
  EpicGetAssistantConversation,
  EpicRestartAssistantConversation,
  EpicSendAssistantFeedback,
  EpicStoreAssistantGuidanceOnly,
  EpicDecideAssistantChangeSet
);
