/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { combineEpics } from "redux-observable";
import { EpicCheckAssistantChangeSet } from "./EpicCheckAssistantChangeSet";
import { EpicCheckAssistantFilter } from "./EpicCheckAssistantFilter";
import { EpicDecideAssistantChangeSet } from "./EpicDecideAssistantChangeSet";
import { EpicUndoAssistantChangeSet } from "./EpicUndoAssistantChangeSet";
import { EpicGetAssistantConversation } from "./EpicGetAssistantConversation";
import { EpicOpenAssistantFilter } from "./EpicOpenAssistantFilter";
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
  EpicCheckAssistantFilter,
  EpicOpenAssistantFilter,
  EpicDecideAssistantChangeSet,
  EpicCheckAssistantChangeSet,
  EpicUndoAssistantChangeSet
);
