/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from "@api/model";

export type AssistantRole = "user" | "assistant";

export interface AssistantChatMessage {
  id: string;
  role: AssistantRole;
  text: string;
  // the first message of a new conversation, after earlier messages the server no longer has in context
  startsNewConversation?: boolean;
  // links to records and prefilled screens under an assistant's reply
  cards?: AssistantCard[];
}

// the screen an assistant's link opened prefilled, whose prefilled fields are marked until the user leaves it
export interface AssistantPrefill {
  // the route's path, e.g. /paymentOut/new
  pathname: string;
  screen: string;
  fields: string[];
}

export interface AssistantState {
  open: boolean;
  conversationId: string | null;
  // the last reply wasn't recorded, so the next message starts a new conversation
  newConversationNext: boolean;
  messages: AssistantChatMessage[];
  pending: boolean;
  // the conversation is being cleared on the server
  restarting: boolean;
  // the last error, shown in the panel
  error: string | null;
  // goes up with every change of the conversation in this tab, so that a conversation loaded meanwhile is dropped
  revision: number;
  prefill: AssistantPrefill | null;
  // goes up with every link the user opens, so that the screen it opens is shown afresh even if it is open already
  linksOpened: number;
}
