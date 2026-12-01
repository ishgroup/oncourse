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
import { filter, toArray } from 'rxjs/operators';
import { FETCH_FINISH, FETCH_START, GET_USER_PREFERENCES } from '../../js/common/actions';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import TestStore from '../../js/constants/Store';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { AssistantApiMock } from '../../dev/mock/api/assistant/AssistantApiMock';
import {
  GET_ASSISTANT_CONVERSATION_FULFILLED,
  getAssistantConversation,
  RESTART_ASSISTANT_CONVERSATION_FAILED,
  RESTART_ASSISTANT_CONVERSATION_FULFILLED,
  restartAssistantConversation,
  restartAssistantConversationFulfilled,
  SEND_ASSISTANT_MESSAGE_FULFILLED,
  sendAssistantMessage
} from '../../js/containers/assistant/actions';
import { EpicGetAssistantConversation } from '../../js/containers/assistant/epics/EpicGetAssistantConversation';
import { EpicRestartAssistantConversation } from '../../js/containers/assistant/epics/EpicRestartAssistantConversation';
import { EpicSendAssistantMessage } from '../../js/containers/assistant/epics/EpicSendAssistantMessage';
import { AssistantInitialState, assistantReducer } from '../../js/containers/assistant/reducers';
import { AssistantState } from '../../js/containers/assistant/model';

const CONVERSATION_URL = "/v1/assistant/conversation";

// a conversation shown in the panel, being restarted
const restartingState: AssistantState = {
  ...AssistantInitialState,
  open: true,
  conversationId: "c1",
  messages: [{ id: "m1", role: "user", text: "hi" }, { id: "m2", role: "assistant", text: "Hello" }],
  restarting: true,
  revision: 3
};

const stateWith = (assistant: AssistantState) => new StateObservable<any>(new Subject(), { ...TestStore.getState(), assistant });

const run = (epic, action, assistant: AssistantState) => lastValueFrom(epic(of(action), stateWith(assistant), {}).pipe(
  filter((a: any) => ![FETCH_START, FETCH_FINISH].includes(a.type)),
  toArray()
)) as Promise<any[]>;

describe("Restart the onCourse Assistant conversation epic", () => {
  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("clears the conversation on the server", async () => {
    await DefaultEpic({
      action: restartAssistantConversation(),
      epic: EpicRestartAssistantConversation,
      store: () => ({ assistant: restartingState }),
      processData: () => [{ type: RESTART_ASSISTANT_CONVERSATION_FULFILLED }]
    });

    expect(mockedAPI.api.history.delete.map(request => request.url)).toEqual([CONVERSATION_URL]);
  });

  it("shows the greeting and suggestions again: the panel has no messages left", () => {
    const restarted = assistantReducer(restartingState, restartAssistantConversationFulfilled());

    expect(restarted).toEqual({ ...AssistantInitialState, open: true, revision: 4 });
  });

  it("isn't brought back by a reload or another tab", async () => {
    // the dev mock keeps the conversation like the server
    await run(EpicSendAssistantMessage, sendAssistantMessage("hi"), AssistantInitialState);
    const before = await run(EpicGetAssistantConversation, getAssistantConversation(), AssistantInitialState);
    expect(before[0].payload.conversation.messages).toHaveLength(2);

    await run(EpicRestartAssistantConversation, restartAssistantConversation(), restartingState);

    const after = await run(EpicGetAssistantConversation, getAssistantConversation(), AssistantInitialState);
    expect(after).toEqual([
      { type: GET_ASSISTANT_CONVERSATION_FULFILLED, payload: { conversation: { messages: [] }, revision: 0 } }
    ]);
  });

  it("keeps the conversation and asks to try again when it can't be cleared", async () => {
    mockedAPI.api.onDelete(CONVERSATION_URL).reply(500);

    const output = await run(EpicRestartAssistantConversation, restartAssistantConversation(), restartingState);

    expect(output).toEqual([
      { type: RESTART_ASSISTANT_CONVERSATION_FAILED, payload: { message: "The conversation couldn't be cleared. Please try again." } }
    ]);
    const failed = output.reduce(assistantReducer, restartingState);
    expect(failed.messages).toEqual(restartingState.messages);
    expect(failed.restarting).toBe(false);
  });

  it("reloads the availability when the assistant is not available", () => {
    mockedAPI.api.onDelete(CONVERSATION_URL).reply(403, { errorMessage: "The onCourse Assistant is not available to you" });

    return DefaultEpic({
      action: restartAssistantConversation(),
      epic: EpicRestartAssistantConversation,
      store: () => ({ assistant: restartingState }),
      processData: () => [
        { type: RESTART_ASSISTANT_CONVERSATION_FAILED, payload: { message: "The onCourse Assistant is not available to you" } },
        { type: GET_USER_PREFERENCES, payload: [ASSISTANT_AVAILABLE_KEY] }
      ]
    });
  });

  it("logs out and clears the conversation when the session timed out", async () => {
    mockedAPI.api.onDelete(CONVERSATION_URL).reply(401, {});

    const output = await run(EpicRestartAssistantConversation, restartAssistantConversation(), restartingState);

    expect(output).toContainEqual({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    expect(output.reduce(assistantReducer, restartingState)).toEqual({ ...AssistantInitialState, revision: expect.any(Number) });
  });

  it("drops the reply to a message sent before the restart", async () => {
    const answers: ((text: string) => void)[] = [];
    mockedAPI.api.onPost("/v1/assistant/message").reply(() => new Promise(resolve => {
      answers.push(text => resolve([200, { conversationId: "c1", text }]));
    }));

    const action$ = new Subject<any>();
    const output = lastValueFrom(EpicSendAssistantMessage(action$, stateWith({ ...AssistantInitialState }), {}).pipe(toArray()));

    action$.next(sendAssistantMessage("before the restart"));
    await waitFor(() => expect(answers).toHaveLength(1));

    action$.next(restartAssistantConversationFulfilled());
    // the message of the new conversation is not ignored as sent while waiting for a reply
    action$.next(sendAssistantMessage("after the restart"));
    await waitFor(() => expect(answers).toHaveLength(2));

    answers[0]("For the old conversation");
    answers[1]("For the new conversation");
    action$.complete();

    await expect(output).resolves.toEqual([
      { type: SEND_ASSISTANT_MESSAGE_FULFILLED, payload: { conversationId: "c1", text: "For the new conversation" } }
    ]);
  });
});
