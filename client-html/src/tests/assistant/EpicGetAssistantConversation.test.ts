/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// the test store first: the epic and the store import each other
import { DefaultEpic } from '../common/Default.Epic';
import { mockedAPI } from '../TestEntry';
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
  getAssistantConversation
} from '../../js/containers/assistant/actions';
import { EpicGetAssistantConversation } from '../../js/containers/assistant/epics/EpicGetAssistantConversation';
import { AssistantInitialState, assistantReducer } from '../../js/containers/assistant/reducers';
import { AssistantState } from '../../js/containers/assistant/model';

const CONVERSATION_URL = "/v1/assistant/conversation";

const conversation = {
  conversationId: "c1",
  messages: [{ role: "user", text: "hi" }, { role: "assistant", text: "Hello" }]
};

// a conversation shown in the panel
const shownState: AssistantState = {
  ...AssistantInitialState,
  open: true,
  conversationId: "c1",
  messages: [{ id: "m1", role: "user", text: "hi" }, { id: "m2", role: "assistant", text: "Hello" }],
  revision: 3
};

const run = (assistant: AssistantState) => {
  const state$ = new StateObservable<any>(new Subject(), { ...TestStore.getState(), assistant });
  return lastValueFrom(EpicGetAssistantConversation(of(getAssistantConversation()), state$, {}).pipe(
    filter((action: any) => ![FETCH_START, FETCH_FINISH].includes(action.type)),
    toArray()
  ));
};

describe("Load the onCourse Assistant conversation epic", () => {
  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    // back to the default mocked conversation
    AssistantApiMock.apply(mockedAPI);
  });

  it("returns the user's conversation kept on the server, with the revision it was requested at", () => {
    mockedAPI.api.onGet(CONVERSATION_URL).reply(200, conversation);

    return DefaultEpic({
      action: getAssistantConversation(),
      epic: EpicGetAssistantConversation,
      store: () => ({ assistant: { ...AssistantInitialState, revision: 3 } }),
      processData: () => [
        {
          type: GET_ASSISTANT_CONVERSATION_FULFILLED,
          payload: { conversation, revision: 3 }
        }
      ]
    });
  });

  it("returns no conversation when the user has none", () => DefaultEpic({
    action: getAssistantConversation(),
    epic: EpicGetAssistantConversation,
    store: () => ({ assistant: { ...AssistantInitialState } }),
    processData: () => [
      {
        type: GET_ASSISTANT_CONVERSATION_FULFILLED,
        payload: { conversation: { messages: [] }, revision: 0 }
      }
    ]
  }));

  it("logs out and clears the conversation when the session timed out", async () => {
    mockedAPI.api.onGet(CONVERSATION_URL).reply(401, {});

    const output = await run(shownState);

    expect(output).toContainEqual({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    expect(output.reduce(assistantReducer, shownState)).toEqual({ ...AssistantInitialState, revision: expect.any(Number) });
  });

  it("reloads the availability when the assistant is not available", () => {
    mockedAPI.api.onGet(CONVERSATION_URL).reply(403, { errorMessage: "The onCourse Assistant is not available to you" });

    return DefaultEpic({
      action: getAssistantConversation(),
      epic: EpicGetAssistantConversation,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [
        {
          type: GET_USER_PREFERENCES,
          payload: [ASSISTANT_AVAILABLE_KEY]
        }
      ]
    });
  });

  it("keeps the conversation shown when it can't be loaded", async () => {
    mockedAPI.api.onGet(CONVERSATION_URL).reply(503);

    const output = await run(shownState);

    expect(output).toEqual([]);
  });
});
