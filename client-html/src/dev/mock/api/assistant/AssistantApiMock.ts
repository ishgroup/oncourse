/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantConversationMessage } from "@api/model";
import { parseJson, promiseResolve } from "../../MockAdapter";

export const MOCK_CONVERSATION_ID = "mock-conversation";

export function AssistantApiMock() {
  // the conversation of the logged in user, kept like on the server until it is restarted
  let conversationId: string = null;
  let messages: AssistantConversationMessage[] = [];

  this.api.onPost("/v1/assistant/message").reply(config => {
    const { conversationId: continued, text } = parseJson(config.data);
    // an unknown conversation starts a new one
    if (continued !== conversationId) {
      messages = [];
    }
    conversationId = continued || MOCK_CONVERSATION_ID;
    const reply = `Mock reply to: ${text}`;
    messages = [...messages, { role: "user", text }, { role: "assistant", text: reply }];

    return promiseResolve(config, { conversationId, text: reply });
  });

  this.api.onGet("/v1/assistant/conversation").reply(config => promiseResolve(
    config,
    conversationId ? { conversationId, messages } : { messages: [] }
  ));

  this.api.onDelete("/v1/assistant/conversation").reply(config => {
    conversationId = null;
    messages = [];
    return promiseResolve(config);
  });
}
