/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard, AssistantFeedbackRating, SearchError } from "@api/model";

export type AssistantRole = "user" | "assistant";

export interface AssistantChatMessage {
  id: string;
  role: AssistantRole;
  text: string;
  // the user's message whose send failed: the server never kept it, and the user can send it again
  notSent?: boolean;
  // Guidance only for this message alone, e.g. for "Show me how"; missing when the switch in the header tells
  guidanceOnly?: boolean;
  // the first message of a new conversation, after earlier messages the server no longer has in context
  startsNewConversation?: boolean;
  // id of an assistant's reply to rate it by, missing when it can't be rated
  replyId?: number;
  // the user's rating of the reply in this tab
  feedback?: AssistantFeedbackRating;
  // the rating couldn't be saved
  feedbackError?: string;
  // links to records and prefilled screens under an assistant's reply
  cards?: AssistantCard[];
  // next steps the AI model suggests after an assistant's reply, shown as chips under the latest reply; a chip only
  // sends its text as the user's next message
  suggestions?: string[];
}

// the screen an assistant's link opened prefilled, whose prefilled fields are marked until the user leaves it
export interface AssistantPrefill {
  // the route's path, e.g. /paymentOut/new
  pathname: string;
  screen: string;
  fields: string[];
  // the values a new-record screen is prefilled with, by the name of its field, until the screen takes them; a link
  // prefilled from a record has none, its screen reads the record from the route
  values?: Record<string, string>;
}

// the check of the edited search of a filter card, before it is applied to the list
export interface AssistantFilterCheck {
  // the check's id: only its own result is taken, and opens the list
  id: number;
  // the search checked: its result is shown only while the card holds this search
  search: string;
  // the route of the list to open with the search once it is valid, e.g. /class
  route: string;
  pending: boolean;
  // why the search wasn't applied; empty while checking and once applied
  errors: SearchError[];
}

// a review card in this tab: its decision is on its way to the server, or failed
export interface AssistantReviewState {
  pending?: boolean;
  error?: string;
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
  // Guidance only: the assistant explains how to do things and doesn't offer to do them; sent with every message
  guidanceOnly: boolean;
  // the last check of the edited search of each filter card, by the card's key, shown under the card
  filterChecks: Record<string, AssistantFilterCheck>;
  // the review cards being confirmed or cancelled, or whose decision failed, by change set
  reviews: { [changeSetId: string]: AssistantReviewState };
}
