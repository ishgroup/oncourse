/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantUsage } from "@api/model";
import { _toRequestType, FULFILLED } from "../../../../../common/actions/ActionUtils";

export const GET_ASSISTANT_USAGE = _toRequestType("get/assistant/usage");
export const GET_ASSISTANT_USAGE_FULFILLED = FULFILLED(GET_ASSISTANT_USAGE);

export const getAssistantUsage = () => ({
  type: GET_ASSISTANT_USAGE
});

export const getAssistantUsageFulfilled = (usage: AssistantUsage) => ({
  type: GET_ASSISTANT_USAGE_FULFILLED,
  payload: { usage }
});
