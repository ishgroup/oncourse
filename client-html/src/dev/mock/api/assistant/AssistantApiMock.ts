/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantConversationMessage, AssistantFeedbackRequest, AssistantUsage } from "@api/model";
import { parseJson, promiseResolve } from "../../MockAdapter";

export const MOCK_CONVERSATION_ID = "mock-conversation";

export const MOCK_ASSISTANT_USAGE: AssistantUsage = {
  currency: "USD",
  thisMonth: {
    month: "2026-12",
    replies: 120,
    failedReplies: 1,
    activeUsers: 4,
    modelCalls: 310,
    toolCalls: 190,
    inputTokens: 620000,
    outputTokens: 74000,
    cacheReadTokens: 1240000,
    cacheWriteTokens: 31000,
    estimatedCost: 2.4644,
    helpfulFeedback: 9,
    unhelpfulFeedback: 2
  },
  lastMonth: {
    month: "2026-11",
    replies: 0,
    failedReplies: 0,
    activeUsers: 0,
    modelCalls: 0,
    toolCalls: 0,
    inputTokens: 0,
    outputTokens: 0,
    cacheReadTokens: 0,
    cacheWriteTokens: 0,
    estimatedCost: 0,
    helpfulFeedback: 0,
    unhelpfulFeedback: 0
  },
  weeklyActiveUsers: [
    { weekStart: "2026-11-23", activeUsers: 2 },
    { weekStart: "2026-11-30", activeUsers: 3 }
  ]
};

export function AssistantApiMock() {
  // the conversation of the logged in user, kept like on the server until it is restarted
  let conversationId: string = null;
  let messages: AssistantConversationMessage[] = [];
  let replyId = 0;
  // the feedback the server got, by reply
  const feedback: { [replyId: number]: AssistantFeedbackRequest } = {};

  this.api.onPost("/v1/assistant/message").reply(config => {
    const { conversationId: continued, text } = parseJson(config.data);
    // an unknown conversation starts a new one
    if (continued !== conversationId) {
      messages = [];
    }
    conversationId = continued || MOCK_CONVERSATION_ID;
    const reply = `Mock reply to: ${text}`;
    replyId++;
    messages = [...messages, { role: "user", text }, { role: "assistant", text: reply, replyId }];

    return promiseResolve(config, { conversationId, text: reply, replyId });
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

  this.api.onPost("/v1/assistant/feedback").reply(config => {
    const request: AssistantFeedbackRequest = parseJson(config.data);
    feedback[request.replyId] = request;
    return promiseResolve(config);
  });

  this.api.onGet("/v1/assistant/feedback").reply(config => promiseResolve(
    config,
    Object.values(feedback).map(item => ({ replyId: item.replyId, rating: item.rating, comment: item.comment }))
  ));

  this.api.onGet("/v1/assistant/usage").reply(config => promiseResolve(config, MOCK_ASSISTANT_USAGE));
}
