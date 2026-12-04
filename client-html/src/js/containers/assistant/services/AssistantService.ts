/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  AssistantApi,
  AssistantChangeSetResult,
  AssistantConversation,
  AssistantFeedbackRequest,
  AssistantMessageRequest,
  AssistantReply,
  AssistantUsage
} from "@api/model";
import { DefaultHttpService } from "../../../common/services/HttpService";

class AssistantService {
  readonly assistantApi = new AssistantApi(new DefaultHttpService());

  public sendMessage(request: AssistantMessageRequest): Promise<AssistantReply> {
    return this.assistantApi.sendMessage(request);
  }

  public getConversation(): Promise<AssistantConversation> {
    return this.assistantApi.getConversation();
  }

  public clearConversation(): Promise<any> {
    return this.assistantApi.clearConversation();
  }

  public sendFeedback(feedback: AssistantFeedbackRequest): Promise<any> {
    return this.assistantApi.sendFeedback(feedback);
  }

  public confirmChangeSet(changeSetId: string): Promise<AssistantChangeSetResult> {
    return this.assistantApi.confirmChangeSet({ changeSetId });
  }

  public cancelChangeSet(changeSetId: string): Promise<AssistantChangeSetResult> {
    return this.assistantApi.cancelChangeSet({ changeSetId });
  }

  public getUsage(): Promise<AssistantUsage> {
    return this.assistantApi.getUsage();
  }
}

export default new AssistantService();
