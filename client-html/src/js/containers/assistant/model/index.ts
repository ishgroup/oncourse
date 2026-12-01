/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

export type AssistantRole = "user" | "assistant";

export interface AssistantChatMessage {
  id: string;
  role: AssistantRole;
  text: string;
  // the first message of a new conversation, after earlier messages the server no longer has in context
  startsNewConversation?: boolean;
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
}
