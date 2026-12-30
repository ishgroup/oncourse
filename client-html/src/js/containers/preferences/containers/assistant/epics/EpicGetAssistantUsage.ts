/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Epic } from "redux-observable";
import FetchErrorHandler from "../../../../../common/api/fetch-errors-handlers/FetchErrorHandler";
import * as EpicUtils from "../../../../../common/epics/EpicUtils";
import AssistantService from "../../../../assistant/services/AssistantService";
import { GET_ASSISTANT_USAGE, getAssistantUsageFulfilled } from "../actions";

const request: EpicUtils.Request = {
  type: GET_ASSISTANT_USAGE,
  getData: () => AssistantService.getUsage(),
  processData: usage => [getAssistantUsageFulfilled(usage)],
  processError: response => FetchErrorHandler(response, "Failed to get the usage of the onCourse Assistant")
};

export const EpicGetAssistantUsage: Epic<any, any> = EpicUtils.Create(request);
