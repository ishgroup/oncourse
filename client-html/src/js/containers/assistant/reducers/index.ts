/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantConversationMessage } from "@api/model";
import { IAction } from "../../../common/actions/IshAction";
import { GET_IS_LOGGED_FULFILLED } from "../../preferences/actions";
import {
  ASSISTANT_SET_OPEN,
  GET_ASSISTANT_CONVERSATION_FULFILLED,
  RESTART_ASSISTANT_CONVERSATION,
  RESTART_ASSISTANT_CONVERSATION_FAILED,
  RESTART_ASSISTANT_CONVERSATION_FULFILLED,
  SEND_ASSISTANT_MESSAGE,
  SEND_ASSISTANT_MESSAGE_FULFILLED,
  SEND_ASSISTANT_MESSAGE_REJECTED
} from "../actions";
import { AssistantChatMessage, AssistantState } from "../model";

export const AssistantInitialState: AssistantState = {
  open: false,
  conversationId: null,
  messages: [],
  pending: false,
  restarting: false,
  error: null,
  revision: 0
};

let messageCounter = 0;

const chatMessage = (role: AssistantChatMessage["role"], text: string): AssistantChatMessage => ({
  id: `assistant-message-${++messageCounter}`,
  role,
  text
});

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
    ...loaded.slice(same).map(message => chatMessage(message.role === "user" ? "user" : "assistant", message.text))
  ];
};

/**
 * @return the user's last message when its send failed: it is shown with its error, but the server never kept it
 */
const unansweredMessage = (state: AssistantState): AssistantChatMessage => {
  const last = state.messages[state.messages.length - 1];
  return state.error && last?.role === "user" ? last : null;
};

export const assistantReducer = (current: AssistantState | undefined, action: IAction<any>): AssistantState => {
  const state = current || AssistantInitialState;

  switch (action.type) {
    case ASSISTANT_SET_OPEN:
      return {
        ...state,
        open: action.payload
      };

    case SEND_ASSISTANT_MESSAGE:
      // a message sent while waiting for a reply is ignored, as by the epic
      if (state.pending) {
        return state;
      }
      return {
        ...state,
        messages: [...state.messages, chatMessage("user", action.payload.text)],
        pending: true,
        error: null,
        revision: state.revision + 1
      };

    case SEND_ASSISTANT_MESSAGE_FULFILLED: {
      // nothing is waited for after logout or restart, a late reply belongs to the previous conversation
      if (!state.pending) {
        return state;
      }
      // the server started a new conversation: the one shown is gone, restarted in another tab or dropped after
      // a long break, so only the message just sent is left of it
      const started = state.conversationId && action.payload.conversationId !== state.conversationId;
      return {
        ...state,
        // none when the server didn't keep a new conversation, the assistant stopped being available meanwhile
        conversationId: action.payload.conversationId || null,
        messages: [...(started ? state.messages.slice(-1) : state.messages), chatMessage("assistant", action.payload.text)],
        pending: false,
        error: null,
        revision: state.revision + 1
      };
    }

    case SEND_ASSISTANT_MESSAGE_REJECTED:
      if (!state.pending) {
        return state;
      }
      return {
        ...state,
        pending: false,
        error: action.payload.message,
        revision: state.revision + 1
      };

    case GET_ASSISTANT_CONVERSATION_FULFILLED: {
      // the conversation changed in this tab since it was requested, or a reply it doesn't have yet is on its way
      if (action.payload.revision !== state.revision || state.pending || state.restarting) {
        return state;
      }
      // the server keeps only answered messages: a message whose send failed stays after the loaded ones,
      // with its error, so the user still sees what wasn't answered
      const failed = unansweredMessage(state);
      const answered = failed ? state.messages.slice(0, -1) : state.messages;
      const conversationId = action.payload.conversation?.conversationId || null;
      const loaded = loadedMessages(answered, action.payload.conversation?.messages || []);
      if (conversationId === state.conversationId && loaded === answered) {
        return state;
      }
      // continued or restarted in another tab
      return {
        ...state,
        conversationId,
        messages: failed ? [...loaded, failed] : loaded,
        error: failed ? state.error : null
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
        messages: [],
        pending: false,
        restarting: false,
        error: null,
        revision: state.revision + 1
      };

    case RESTART_ASSISTANT_CONVERSATION_FAILED:
      return {
        ...state,
        restarting: false,
        error: action.payload.message
      };

    case GET_IS_LOGGED_FULFILLED:
      // nothing is kept for the next user after logout, also not a conversation loaded meanwhile
      return action.payload === false ? { ...AssistantInitialState, revision: state.revision + 1 } : state;

    default:
      return state;
  }
};
