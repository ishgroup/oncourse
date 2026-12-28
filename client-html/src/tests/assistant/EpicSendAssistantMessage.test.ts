/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// the test store first: the epic and the store import each other
import { DefaultEpic } from '../common/Default.Epic';
import { mockedAPI } from '../TestEntry';
import { waitFor } from '@testing-library/react';
import { StateObservable } from 'redux-observable';
import { lastValueFrom, of, Subject } from 'rxjs';
import { toArray } from 'rxjs/operators';
import { GET_USER_PREFERENCES } from '../../js/common/actions';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import { getLocation, navigate } from '../../js/constants/Navigation';
import TestStore from '../../js/constants/Store';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { AssistantApiMock, MOCK_CONVERSATION_ID, MOCK_SUGGESTIONS } from '../../dev/mock/api/assistant/AssistantApiMock';
import {
  SEND_ASSISTANT_MESSAGE_FULFILLED,
  SEND_ASSISTANT_MESSAGE_REJECTED,
  sendAssistantMessage
} from '../../js/containers/assistant/actions';
import { EpicSendAssistantMessage } from '../../js/containers/assistant/epics/EpicSendAssistantMessage';
import { AssistantInitialState, assistantReducer } from '../../js/containers/assistant/reducers';

const MESSAGE_URL = "/v1/assistant/message";

describe("Send a message to the onCourse Assistant epic", () => {
  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    // back to the default mocked reply
    AssistantApiMock.apply(mockedAPI);
  });

  it("returns the assistant's reply", () => DefaultEpic({
    action: sendAssistantMessage("Create a course"),
    epic: EpicSendAssistantMessage,
    store: () => ({ assistant: { ...AssistantInitialState } }),
    processData: () => [
      {
        type: SEND_ASSISTANT_MESSAGE_FULFILLED,
        payload: {
          conversationId: MOCK_CONVERSATION_ID,
          text: "Mock reply to: Create a course",
          replyId: expect.any(Number),
          suggestions: MOCK_SUGGESTIONS
        }
      }
    ]
  }));

  it("continues the conversation in the state", async () => {
    await DefaultEpic({
      action: sendAssistantMessage("hi"),
      epic: EpicSendAssistantMessage,
      store: () => ({ assistant: { ...AssistantInitialState, conversationId: "c1" } }),
      processData: () => [
        {
          type: SEND_ASSISTANT_MESSAGE_FULFILLED,
          payload: { conversationId: "c1", text: "Mock reply to: hi", replyId: expect.any(Number), suggestions: MOCK_SUGGESTIONS }
        }
      ]
    });

    expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual({ conversationId: "c1", text: "hi", guidanceOnly: false, page: expect.any(String) });
  });

  it("sends Guidance only with the message while the switch is on", async () => {
    await DefaultEpic({
      action: sendAssistantMessage("How do I cancel a class?"),
      epic: EpicSendAssistantMessage,
      store: () => ({ assistant: { ...AssistantInitialState, guidanceOnly: true } }),
      processData: () => [
        {
          type: SEND_ASSISTANT_MESSAGE_FULFILLED,
          payload: expect.objectContaining({ conversationId: MOCK_CONVERSATION_ID })
        }
      ]
    });

    expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual({ text: "How do I cancel a class?", guidanceOnly: true, page: expect.any(String) });
  });

  it("sends the message's own Guidance only, e.g. for Show me how, whatever the switch", async () => {
    await DefaultEpic({
      action: sendAssistantMessage("Show me how: Change the fee", true),
      epic: EpicSendAssistantMessage,
      store: () => ({ assistant: { ...AssistantInitialState, guidanceOnly: false } }),
      processData: () => [
        {
          type: SEND_ASSISTANT_MESSAGE_FULFILLED,
          payload: expect.objectContaining({ conversationId: MOCK_CONVERSATION_ID })
        }
      ]
    });

    expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual({ text: "Show me how: Change the fee", guidanceOnly: true, page: expect.any(String) });
  });

  it("sends the page the user is on, so that this student means the one on the page", async () => {
    const before = getLocation().pathname;
    navigate("/contact/12");
    try {
      await DefaultEpic({
        action: sendAssistantMessage("Show me this student's enrolments"),
        epic: EpicSendAssistantMessage,
        store: () => ({ assistant: { ...AssistantInitialState } }),
        processData: () => [
          {
            type: SEND_ASSISTANT_MESSAGE_FULFILLED,
            payload: expect.objectContaining({ conversationId: MOCK_CONVERSATION_ID })
          }
        ]
      });
    } finally {
      navigate(before);
    }

    expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual(expect.objectContaining({ page: "/contact/12" }));
  });

  it("shows the server's message and reloads the availability when the assistant is not available", () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(403, { errorMessage: "The onCourse Assistant is not available to you" });

    return DefaultEpic({
      action: sendAssistantMessage("hi"),
      epic: EpicSendAssistantMessage,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [
        {
          type: SEND_ASSISTANT_MESSAGE_REJECTED,
          payload: { message: "The onCourse Assistant is not available to you" }
        },
        {
          type: GET_USER_PREFERENCES,
          payload: [ASSISTANT_AVAILABLE_KEY]
        }
      ]
    });
  });

  it("stops thinking and logs out when the session is gone", async () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(401, {});

    const pendingState = { ...AssistantInitialState, messages: [], pending: true };
    const state$ = new StateObservable<any>(new Subject(), { ...TestStore.getState(), assistant: pendingState });
    const output = await lastValueFrom(EpicSendAssistantMessage(of(sendAssistantMessage("hi")), state$, {}).pipe(toArray()));

    // the thinking progress stops even if the logout doesn't follow
    expect(output[0].type).toBe(SEND_ASSISTANT_MESSAGE_REJECTED);
    expect(assistantReducer(pendingState, output[0]).pending).toBe(false);
    expect(output).toContainEqual({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    expect(output.reduce(assistantReducer, pendingState)).toEqual({ ...AssistantInitialState, revision: expect.any(Number) });
  });

  it("drops the reply when the user is logged out meanwhile", async () => {
    const answers: ((text: string) => void)[] = [];
    mockedAPI.api.onPost(MESSAGE_URL).reply(() => new Promise(resolve => {
      answers.push(text => resolve([200, { conversationId: "c1", text }]));
    }));

    const action$ = new Subject<any>();
    const state$ = new StateObservable<any>(new Subject(), { ...TestStore.getState(), assistant: { ...AssistantInitialState } });
    const output = lastValueFrom(EpicSendAssistantMessage(action$, state$, {}).pipe(toArray()));

    action$.next(sendAssistantMessage("from the previous user"));
    await waitFor(() => expect(answers).toHaveLength(1));

    action$.next({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    // the next user's message is not ignored as sent while waiting for a reply
    action$.next(sendAssistantMessage("from the next user"));
    await waitFor(() => expect(answers).toHaveLength(2));

    answers[0]("For the previous user");
    answers[1]("For the next user");
    // the epic completes after the reply it waits for
    action$.complete();

    await expect(output).resolves.toEqual([
      { type: SEND_ASSISTANT_MESSAGE_FULFILLED, payload: { conversationId: "c1", text: "For the next user" } }
    ]);
  });

  it("asks to try again when the model can't answer", () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(503);

    return DefaultEpic({
      action: sendAssistantMessage("hi"),
      epic: EpicSendAssistantMessage,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [
        {
          type: SEND_ASSISTANT_MESSAGE_REJECTED,
          payload: { message: "The onCourse Assistant can't answer right now. Please try again." }
        }
      ]
    });
  });

  it("asks to wait when too many messages were sent", () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(429);

    return DefaultEpic({
      action: sendAssistantMessage("hi"),
      epic: EpicSendAssistantMessage,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [
        {
          type: SEND_ASSISTANT_MESSAGE_REJECTED,
          payload: { message: "You've sent the onCourse Assistant a lot of messages in the last minute. Please wait a moment and try again." }
        }
      ]
    });
  });

  it("shows the server's message when too many messages were sent", () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(429, { errorMessage: "Slow down" });

    return DefaultEpic({
      action: sendAssistantMessage("hi"),
      epic: EpicSendAssistantMessage,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [
        {
          type: SEND_ASSISTANT_MESSAGE_REJECTED,
          payload: { message: "Slow down" }
        }
      ]
    });
  });

  it("asks to wait for the reply when the conversation is still being answered", () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(409);

    return DefaultEpic({
      action: sendAssistantMessage("hi"),
      epic: EpicSendAssistantMessage,
      store: () => ({ assistant: { ...AssistantInitialState, conversationId: "c1" } }),
      processData: () => [
        {
          type: SEND_ASSISTANT_MESSAGE_REJECTED,
          payload: { message: "The onCourse Assistant is still answering your previous message in this conversation. Please wait for its reply." }
        }
      ]
    });
  });
});
