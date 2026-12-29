/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard, AssistantChangeSetStatus, AssistantConversationMessage } from "@api/model";
import { IAction } from "../../../common/actions/IshAction";
import { GET_IS_LOGGED_FULFILLED } from "../../preferences/actions";
import {
  ASSISTANT_CHANGE_SET_DECIDED,
  ASSISTANT_CHANGE_SET_FAILED,
  ASSISTANT_LINK_OPENED,
  ASSISTANT_SET_GUIDANCE_ONLY,
  ASSISTANT_SET_OPEN,
  CANCEL_ASSISTANT_CHANGE_SET,
  CHECK_ASSISTANT_CHANGE_SET,
  UNDO_ASSISTANT_CHANGE_SET,
  CANCEL_ASSISTANT_FILTER_CHECK,
  CHECK_ASSISTANT_FILTER,
  CHECK_ASSISTANT_FILTER_FULFILLED,
  CLEAR_ASSISTANT_PREFILL,
  CONSUME_ASSISTANT_PREFILL_VALUES,
  CONFIRM_ASSISTANT_CHANGE_SET,
  GET_ASSISTANT_CONVERSATION_FULFILLED,
  RESTART_ASSISTANT_CONVERSATION,
  RESTART_ASSISTANT_CONVERSATION_FAILED,
  RESTART_ASSISTANT_CONVERSATION_FULFILLED,
  SEND_ASSISTANT_FEEDBACK,
  SEND_ASSISTANT_FEEDBACK_FAILED,
  SEND_ASSISTANT_MESSAGE,
  SEND_ASSISTANT_MESSAGE_FULFILLED,
  SEND_ASSISTANT_MESSAGE_REJECTED
} from "../actions";
import { AssistantChatMessage, AssistantFilterCheck, AssistantState } from "../model";
import { readGuidanceOnly } from "../utils/guidanceStorage";

export const AssistantInitialState: AssistantState = {
  open: false,
  conversationId: null,
  newConversationNext: false,
  messages: [],
  pending: false,
  restarting: false,
  error: null,
  revision: 0,
  prefill: null,
  linksOpened: 0,
  guidanceOnly: false,
  filterChecks: {},
  reviews: {}
};

let messageCounter = 0;

const chatMessage = (
  role: AssistantChatMessage["role"],
  text: string,
  replyId?: number,
  cards?: AssistantCard[],
  suggestions?: string[]
): AssistantChatMessage => ({
  id: `assistant-message-${++messageCounter}`,
  role,
  text,
  ...replyId ? { replyId } : {},
  ...cards?.length ? { cards } : {},
  ...suggestions?.length ? { suggestions } : {}
});

/**
 * @return the path of the card's route, without its query, e.g. /paymentOut/new
 */
export const assistantRoutePath = (route: string): string => route.split(/[?#]/)[0];

/**
 * @return true if the check is the card's current one and still waits for its result
 */
const isCurrentFilterCheck = (check: AssistantFilterCheck, id: number): boolean => Boolean(check) && check.id === id && check.pending;

/**
 * @return the messages with the changes to the reply with the id
 */
const updateReply = (
  messages: AssistantChatMessage[],
  replyId: number,
  changes: Partial<AssistantChatMessage>
): AssistantChatMessage[] => messages.map(message => (message.replyId === replyId ? { ...message, ...changes } : message));

/**
 * @param status the new status, or undefined to keep it
 * @param canUndo whether the card offers Undo, or undefined to keep it
 * @return the messages with the new status on the review card of the change set
 */
const updateChangeSet = (
  messages: AssistantChatMessage[],
  changeSetId: string,
  status: AssistantChangeSetStatus,
  canUndo?: boolean
): AssistantChatMessage[] => messages.map(message => (message.cards?.some(card => card.changeSetId === changeSetId)
  ? {
    ...message,
    cards: message.cards.map(card => (card.changeSetId === changeSetId
      ? { ...card, ...status ? { status } : {}, ...typeof canUndo === "boolean" ? { canUndo } : {} }
      : card))
  }
  : message));

/**
 * The loaded messages, keeping the ones already shown, so that only the new ones come in.
 *
 * @return the current messages when nothing changed
 */
const loadedMessages = (current: AssistantChatMessage[], loaded: AssistantConversationMessage[]): AssistantChatMessage[] => {
  let same = 0;
  while (same < current.length && same < loaded.length
  && current[same].role === loaded[same].role && current[same].text === loaded[same].text) {
    same++;
  }
  if (same === current.length && same === loaded.length) {
    return current;
  }
  return [
    ...current.slice(0, same),
    ...loaded.slice(same).map(message => chatMessage(
      message.role === "user" ? "user" : "assistant",
      message.text,
      message.replyId,
      message.cards,
      message.suggestions
    ))
  ];
};

/**
 * Marks the user's message just sent as the first one of a new conversation, when there are messages above it.
 */
const markStartsNewConversation = (messages: AssistantChatMessage[]): AssistantChatMessage[] => (messages.length > 1
  ? [...messages.slice(0, -1), { ...messages[messages.length - 1], startsNewConversation: true }]
  : messages);

/**
 * @return true if a message after the last reply, whose send failed, already marks where a new conversation starts
 */
const markedSinceLastReply = (messages: AssistantChatMessage[]): boolean => {
  for (let i = messages.length - 1; i >= 0 && messages[i].role === "user"; i--) {
    if (messages[i].startsNewConversation) {
      return true;
    }
  }
  return false;
};

/**
 * The messages without the failed ones that are sent again: by "Try again", or as the same text typed once more. The
 * mark where a new conversation starts goes to the message below.
 */
const withoutResent = (messages: AssistantChatMessage[], text: string, failedId?: string): AssistantChatMessage[] => {
  let markNext = false;
  return messages.reduce<AssistantChatMessage[]>((kept, message) => {
    if (message.notSent && (failedId ? message.id === failedId : message.text === text)) {
      markNext = markNext || message.startsNewConversation;
      return kept;
    }
    kept.push(markNext ? { ...message, startsNewConversation: true } : message);
    markNext = false;
    return kept;
  }, []);
};

export const assistantReducer = (current: AssistantState | undefined, action: IAction<any>): AssistantState => {
  // Guidance only stays on for the browser session of the tab, also after a reload
  const state = current || { ...AssistantInitialState, guidanceOnly: readGuidanceOnly() };

  switch (action.type) {
    case ASSISTANT_SET_OPEN:
      return {
        ...state,
        open: action.payload
      };

    case SEND_ASSISTANT_MESSAGE: {
      // a message sent while waiting for a reply is ignored, as by the epic
      if (state.pending) {
        return state;
      }
      const { text, guidanceOnly, failedId } = action.payload;
      const messages = withoutResent(state.messages, text, failedId);
      // only a message below an answered exchange can start a new conversation
      const newConversation = state.newConversationNext && messages.some(message => message.role === "assistant");
      // the messages above stay on screen but aren't in the conversation this one starts,
      // unless a failed message above already marks where it starts
      const startsNewConversation = newConversation && !markedSinceLastReply(messages);
      return {
        ...state,
        messages: [...messages, {
          ...chatMessage("user", text),
          ...typeof guidanceOnly === "boolean" ? { guidanceOnly } : {},
          startsNewConversation
        }],
        // still a new conversation until a reply comes, also when the mark is on a failed message above
        newConversationNext: newConversation && !startsNewConversation,
        pending: true,
        error: null,
        revision: state.revision + 1
      };
    }

    case SEND_ASSISTANT_MESSAGE_FULFILLED: {
      // nothing is waited for after logout or restart, a late reply belongs to the previous conversation
      if (!state.pending) {
        return state;
      }
      // a reply that wasn't recorded has no conversation id: the server no longer has the exchange or the messages
      // before it in context, so the next message starts a new conversation
      const recorded = Boolean(action.payload.conversationId);
      // the server started a new conversation with this message: the one shown is gone, restarted in another tab
      // or dropped after a long break, so the messages above aren't in its context either
      const started = recorded && state.conversationId && action.payload.conversationId !== state.conversationId;
      return {
        ...state,
        conversationId: recorded ? action.payload.conversationId : null,
        newConversationNext: !recorded,
        messages: [
          ...(started ? markStartsNewConversation(state.messages) : state.messages),
          chatMessage("assistant", action.payload.text, action.payload.replyId, action.payload.cards, action.payload.suggestions)
        ],
        pending: false,
        error: null,
        revision: state.revision + 1
      };
    }

    case SEND_ASSISTANT_MESSAGE_REJECTED: {
      if (!state.pending) {
        return state;
      }
      const failed = state.messages[state.messages.length - 1];
      return {
        ...state,
        messages: failed ? [...state.messages.slice(0, -1), { ...failed, notSent: true }] : state.messages,
        // the server didn't start the new conversation, so the next message still starts one
        newConversationNext: state.newConversationNext || Boolean(failed?.startsNewConversation),
        pending: false,
        error: action.payload.message,
        revision: state.revision + 1
      };
    }

    case GET_ASSISTANT_CONVERSATION_FULFILLED: {
      // the conversation changed in this tab since it was requested, or a reply it doesn't have yet is on its way
      if (action.payload.revision !== state.revision || state.pending || state.restarting) {
        return state;
      }
      const notSent = state.messages.filter(message => message.notSent);
      const answered = notSent.length ? state.messages.filter(message => !message.notSent) : state.messages;
      const conversationId = action.payload.conversation?.conversationId || null;
      const loaded = loadedMessages(answered, action.payload.conversation?.messages || []);
      if (conversationId === state.conversationId && loaded === answered) {
        return state;
      }
      // the server keeps only answered messages: a message whose send failed stays after the loaded ones, so the user
      // still sees what wasn't answered, unless the server answered it after all, e.g. when the connection broke
      const arrived = loaded.filter(message => message.role === "user" && !answered.includes(message));
      const failed = notSent.filter(message => !arrived.some(({ text }) => text === message.text));
      // continued or restarted in another tab
      return {
        ...state,
        conversationId,
        messages: loaded === answered ? state.messages : [...loaded, ...failed],
        newConversationNext: false,
        // an error, e.g. of a restart, stays until the conversation is replaced
        error: failed.length === notSent.length && (failed.length || conversationId === state.conversationId) ? state.error : null
      };
    }

    case RESTART_ASSISTANT_CONVERSATION:
      return {
        ...state,
        restarting: true,
        error: null
      };

    case RESTART_ASSISTANT_CONVERSATION_FULFILLED:
      // the greeting and the suggestions show again
      return {
        ...state,
        conversationId: null,
        newConversationNext: false,
        messages: [],
        reviews: {},
        pending: false,
        restarting: false,
        error: null,
        revision: state.revision + 1,
        filterChecks: {}
      };

    case RESTART_ASSISTANT_CONVERSATION_FAILED:
      return {
        ...state,
        restarting: false,
        error: action.payload.message
      };

    case SEND_ASSISTANT_FEEDBACK:
      // shown at once; a failure shows its error under the reply
      return {
        ...state,
        messages: updateReply(state.messages, action.payload.replyId, { feedback: action.payload.rating, feedbackError: null })
      };

    case SEND_ASSISTANT_FEEDBACK_FAILED:
      return {
        ...state,
        messages: updateReply(state.messages, action.payload.replyId, { feedback: null, feedbackError: action.payload.message })
      };

    case GET_IS_LOGGED_FULFILLED:
      // nothing is kept for the next user after logout, also not a conversation loaded meanwhile
      return action.payload === false
        ? { ...AssistantInitialState, revision: state.revision + 1, linksOpened: state.linksOpened }
        : state;

    case ASSISTANT_LINK_OPENED: {
      const card: AssistantCard = action.payload;
      return {
        ...state,
        // a link to a record prefills nothing, nor does a card without a route, e.g. steps
        prefill: card.route && card.screen && card.prefilledFields?.length
          ? {
            pathname: assistantRoutePath(card.route),
            screen: card.screen,
            fields: card.prefilledFields,
            ...card.prefillValues && Object.keys(card.prefillValues).length ? { values: { ...card.prefillValues } } : {}
          }
          : null,
        linksOpened: state.linksOpened + 1
      };
    }

    // each card keeps its own check: checking one card leaves the others' as they are
    case CHECK_ASSISTANT_FILTER:
      return {
        ...state,
        filterChecks: {
          ...state.filterChecks,
          [action.payload.key]: {
            id: action.payload.id,
            search: action.payload.search,
            route: action.payload.route,
            pending: true,
            errors: []
          }
        }
      };

    case CHECK_ASSISTANT_FILTER_FULFILLED: {
      const { id, key, errors } = action.payload;
      const check = state.filterChecks[key];
      // the card was checked again since then, its check was cancelled, or the conversation was cleared: out of date
      if (!isCurrentFilterCheck(check, id)) {
        return state;
      }
      return {
        ...state,
        filterChecks: { ...state.filterChecks, [key]: { ...check, pending: false, errors: errors || [] } }
      };
    }

    case CANCEL_ASSISTANT_FILTER_CHECK: {
      if (!state.filterChecks[action.payload.key]) {
        return state;
      }
      const { [action.payload.key]: cancelled, ...others } = state.filterChecks;
      return { ...state, filterChecks: others };
    }

    case CLEAR_ASSISTANT_PREFILL:
      return state.prefill ? { ...state, prefill: null } : state;

    case CONSUME_ASSISTANT_PREFILL_VALUES: {
      if (!state.prefill?.values) {
        return state;
      }
      const { values, ...marks } = state.prefill;
      return { ...state, prefill: marks };
    }

    case CONFIRM_ASSISTANT_CHANGE_SET:
    case CANCEL_ASSISTANT_CHANGE_SET:
    case CHECK_ASSISTANT_CHANGE_SET:
    case UNDO_ASSISTANT_CHANGE_SET:
      return {
        ...state,
        reviews: { ...state.reviews, [action.payload.changeSetId]: { pending: true } }
      };

    case ASSISTANT_CHANGE_SET_DECIDED: {
      const reviews = { ...state.reviews };
      delete reviews[action.payload.changeSetId];
      return {
        ...state,
        messages: updateChangeSet(state.messages, action.payload.changeSetId, action.payload.status, action.payload.canUndo),
        reviews
      };
    }

    case ASSISTANT_CHANGE_SET_FAILED:
      return {
        ...state,
        messages: action.payload.status || typeof action.payload.canUndo === "boolean"
          ? updateChangeSet(state.messages, action.payload.changeSetId, action.payload.status, action.payload.canUndo)
          : state.messages,
        reviews: { ...state.reviews, [action.payload.changeSetId]: { error: action.payload.message } }
      };

    // kept on restart; logout turns it off
    case ASSISTANT_SET_GUIDANCE_ONLY:
      return { ...state, guidanceOnly: Boolean(action.payload) };

    default:
      return state;
  }
};
