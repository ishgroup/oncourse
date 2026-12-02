/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard, AssistantConversationMessage } from "@api/model";
import { parseJson, promiseResolve } from "../../MockAdapter";

export const MOCK_CONVERSATION_ID = "mock-conversation";

export const MOCK_REFUND_REPLY = "I can't issue refunds, but I've prefilled the refund screen for you to review.";

/**
 * The card the server sends for "Refund Invoice <number>", as in the SST-268 mock.
 */
export const mockRefundCard = (invoiceNumber: string): AssistantCard => ({
  type: "link",
  title: `Open refund for Invoice ${invoiceNumber}`,
  route: `/paymentOut/new?invoiceId=${invoiceNumber}`,
  screen: "refund",
  entity: "Invoice",
  entityId: Number(invoiceNumber),
  prefilledFields: ["payeeName", "invoices", "amount"]
});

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
    const refund = /^refund invoice (\d+)$/i.exec(text?.trim() || "");
    const reply = refund ? MOCK_REFUND_REPLY : `Mock reply to: ${text}`;
    const cards = refund ? [mockRefundCard(refund[1])] : [];
    messages = [...messages, { role: "user", text }, { role: "assistant", text: reply, ...cards.length ? { cards } : {} }];

    return promiseResolve(config, { conversationId, text: reply, ...cards.length ? { cards } : {} });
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
