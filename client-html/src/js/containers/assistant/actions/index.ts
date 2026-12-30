/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  AssistantCard,
  AssistantChangeSetStatus,
  AssistantConversation,
  AssistantFeedbackRating,
  AssistantReply,
  SearchError
} from "@api/model";
import { _toRequestType, FULFILLED, REJECTED } from "../../../common/actions/ActionUtils";
import { AssistantChatMessage } from "../model";

export const ASSISTANT_SET_OPEN = "assistant/setOpen";

export const ASSISTANT_LINK_OPENED = "assistant/linkOpened";

export const CLEAR_ASSISTANT_PREFILL = "assistant/clearPrefill";

export const CONSUME_ASSISTANT_PREFILL_VALUES = "assistant/consumePrefillValues";

export const SEND_ASSISTANT_MESSAGE = _toRequestType("post/assistant/message");
export const SEND_ASSISTANT_MESSAGE_FULFILLED = FULFILLED(SEND_ASSISTANT_MESSAGE);
export const SEND_ASSISTANT_MESSAGE_REJECTED = REJECTED(SEND_ASSISTANT_MESSAGE);

export const GET_ASSISTANT_CONVERSATION = _toRequestType("get/assistant/conversation");
export const GET_ASSISTANT_CONVERSATION_FULFILLED = FULFILLED(GET_ASSISTANT_CONVERSATION);

export const RESTART_ASSISTANT_CONVERSATION = _toRequestType("delete/assistant/conversation");
export const RESTART_ASSISTANT_CONVERSATION_FULFILLED = FULFILLED(RESTART_ASSISTANT_CONVERSATION);
// not REJECTED(...): EpicUtils dispatches that one itself in development, without a message
export const RESTART_ASSISTANT_CONVERSATION_FAILED = "assistant/restartConversationFailed";

export const setAssistantOpen = (open: boolean) => ({
  type: ASSISTANT_SET_OPEN,
  payload: open
});

/**
 * @param guidanceOnly Guidance only for this message alone, e.g. for "Show me how"; the switch in the header when omitted
 */
export const sendAssistantMessage = (text: string, guidanceOnly?: boolean) => ({
  type: SEND_ASSISTANT_MESSAGE,
  payload: { text, ...typeof guidanceOnly === "boolean" ? { guidanceOnly } : {} }
});

/**
 * "Try again" on the user's message whose send failed: sends it once more, in place of the failed one.
 */
export const resendAssistantMessage = ({ id, text, guidanceOnly }: AssistantChatMessage) => ({
  type: SEND_ASSISTANT_MESSAGE,
  payload: { text, ...typeof guidanceOnly === "boolean" ? { guidanceOnly } : {}, failedId: id }
});

export const sendAssistantMessageFulfilled = (reply: AssistantReply) => ({
  type: SEND_ASSISTANT_MESSAGE_FULFILLED,
  payload: reply
});

export const sendAssistantMessageRejected = (message: string) => ({
  type: SEND_ASSISTANT_MESSAGE_REJECTED,
  payload: { message }
});

export const getAssistantConversation = () => ({
  type: GET_ASSISTANT_CONVERSATION
});

/**
 * @param revision the revision of the conversation in the state when it was requested: a conversation loaded
 * while the user went on with it is out of date
 */
export const getAssistantConversationFulfilled = (conversation: AssistantConversation, revision: number) => ({
  type: GET_ASSISTANT_CONVERSATION_FULFILLED,
  payload: { conversation, revision }
});

export const restartAssistantConversation = () => ({
  type: RESTART_ASSISTANT_CONVERSATION
});

export const restartAssistantConversationFulfilled = () => ({
  type: RESTART_ASSISTANT_CONVERSATION_FULFILLED
});

export const restartAssistantConversationFailed = (message: string) => ({
  type: RESTART_ASSISTANT_CONVERSATION_FAILED,
  payload: { message }
});

/**
 * The user followed a link card: the screen it opened marks its prefilled fields.
 */
export const assistantLinkOpened = (card: AssistantCard) => ({
  type: ASSISTANT_LINK_OPENED,
  payload: card
});

export const clearAssistantPrefill = () => ({
  type: CLEAR_ASSISTANT_PREFILL
});

/**
 * The screen a link opened took the values it was prefilled with: they are used once, so a new record started again on
 * the screen is empty. Its prefilled fields stay marked until the user leaves it.
 */
export const consumeAssistantPrefillValues = () => ({
  type: CONSUME_ASSISTANT_PREFILL_VALUES
});

export const SEND_ASSISTANT_FEEDBACK = _toRequestType("post/assistant/feedback");
export const SEND_ASSISTANT_FEEDBACK_FULFILLED = FULFILLED(SEND_ASSISTANT_FEEDBACK);
// not REJECTED(...): EpicUtils dispatches that one itself in development, without a message
export const SEND_ASSISTANT_FEEDBACK_FAILED = "assistant/sendFeedbackFailed";

export const sendAssistantFeedback = (replyId: number, rating: AssistantFeedbackRating, comment?: string) => ({
  type: SEND_ASSISTANT_FEEDBACK,
  payload: { replyId, rating, comment }
});

export const sendAssistantFeedbackFulfilled = (replyId: number) => ({
  type: SEND_ASSISTANT_FEEDBACK_FULFILLED,
  payload: { replyId }
});

export const sendAssistantFeedbackFailed = (replyId: number, message: string) => ({
  type: SEND_ASSISTANT_FEEDBACK_FAILED,
  payload: { replyId, message }
});

export const ASSISTANT_SET_GUIDANCE_ONLY = "assistant/setGuidanceOnly";

export const setAssistantGuidanceOnly = (on: boolean) => ({
  type: ASSISTANT_SET_GUIDANCE_ONLY,
  payload: on
});

export const CHECK_ASSISTANT_FILTER = _toRequestType("get/assistant/filter/count");
export const CHECK_ASSISTANT_FILTER_FULFILLED = FULFILLED(CHECK_ASSISTANT_FILTER);
export const CANCEL_ASSISTANT_FILTER_CHECK = "assistant/cancelFilterCheck";

let filterCheckCounter = 0;

/**
 * Validates the edited search of a filter card through /list/count, and applies it to the list only when it is valid
 * and still the card's current check.
 *
 * @param key the card's key in the conversation, which its errors are shown under
 * @param route the list's route, without a query, e.g. /class
 */
export const checkAssistantFilter = (key: string, entity: string, route: string, search: string) => ({
  type: CHECK_ASSISTANT_FILTER,
  payload: {
    id: ++filterCheckCounter, key, entity, route, search
  }
});

/**
 * @param id the id of the check, so that only the card's current check is taken
 * @param search the search that was checked
 * @param errors why the search isn't applied; empty when it is valid
 */
export const checkAssistantFilterFulfilled = (id: number, key: string, search: string, errors: SearchError[]) => ({
  type: CHECK_ASSISTANT_FILTER_FULFILLED,
  payload: {
    id, key, search, errors
  }
});

/**
 * The user changed the search of a card while it was being checked: the result of the check is dropped, and the list
 * doesn't open with the search the card no longer holds.
 */
export const cancelAssistantFilterCheck = (key: string) => ({
  type: CANCEL_ASSISTANT_FILTER_CHECK,
  payload: { key }
});

export const CONFIRM_ASSISTANT_CHANGE_SET = _toRequestType("post/assistant/changeSet/confirm");

export const CANCEL_ASSISTANT_CHANGE_SET = _toRequestType("post/assistant/changeSet/cancel");

export const UNDO_ASSISTANT_CHANGE_SET = _toRequestType("post/assistant/changeSet/undo");

// asks where a change set is, changing nothing, e.g. for Check again
export const CHECK_ASSISTANT_CHANGE_SET = _toRequestType("get/assistant/changeSet");

export const ASSISTANT_CHANGE_SET_DECIDED = "assistant/changeSetDecided";

// not REJECTED(...): EpicUtils dispatches that one itself in development, without a message
export const ASSISTANT_CHANGE_SET_FAILED = "assistant/changeSetFailed";

/**
 * The user confirmed a change proposed on a review card: only the user does, from the card.
 */
export const confirmAssistantChangeSet = (changeSetId: string) => ({
  type: CONFIRM_ASSISTANT_CHANGE_SET,
  payload: { changeSetId }
});

/**
 * Check again on a card still being applied by another request: reads its status, never confirms it.
 */
export const checkAssistantChangeSet = (changeSetId: string) => ({
  type: CHECK_ASSISTANT_CHANGE_SET,
  payload: { changeSetId }
});

export const cancelAssistantChangeSet = (changeSetId: string) => ({
  type: CANCEL_ASSISTANT_CHANGE_SET,
  payload: { changeSetId }
});

/**
 * The user undid a change applied from a review card: only the user does, from the card.
 */
export const undoAssistantChangeSet = (changeSetId: string) => ({
  type: UNDO_ASSISTANT_CHANGE_SET,
  payload: { changeSetId }
});

/**
 * The server confirmed, cancelled or undid the change set, or says where it is: its card shows the status.
 *
 * @param canUndo whether the card offers Undo, when the server says; omitted when it doesn't
 */
export const assistantChangeSetDecided = (changeSetId: string, status: AssistantChangeSetStatus, canUndo?: boolean) => ({
  type: ASSISTANT_CHANGE_SET_DECIDED,
  payload: { changeSetId, status, ...typeof canUndo === "boolean" ? { canUndo } : {} }
});

/**
 * @param status the change set's status when the server says it changed, e.g. expired; omitted when it didn't
 * @param canUndo whether the card still offers Undo, when that changed; omitted when it didn't
 */
export const assistantChangeSetFailed = (
  changeSetId: string,
  message: string,
  status?: AssistantChangeSetStatus,
  canUndo?: boolean
) => ({
  type: ASSISTANT_CHANGE_SET_FAILED,
  payload: { changeSetId, message, ...status ? { status } : {}, ...typeof canUndo === "boolean" ? { canUndo } : {} }
});
