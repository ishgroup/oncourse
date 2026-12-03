/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// the mocked API first: the translations ask the server for the location when they are loaded
import '../TestEntry';
import { StateObservable } from 'redux-observable';
import { Subject } from 'rxjs';
import { mockCancelClassSteps } from '../../dev/mock/api/assistant/AssistantApiMock';
import {
  assistantLinkOpened,
  getAssistantConversationFulfilled,
  restartAssistantConversationFulfilled,
  SEND_ASSISTANT_MESSAGE,
  sendAssistantMessage,
  sendAssistantMessageFulfilled,
  setAssistantGuidanceOnly
} from '../../js/containers/assistant/actions';
import { ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY } from '../../js/containers/assistant/constants';
import { EpicStoreAssistantGuidanceOnly } from '../../js/containers/assistant/epics/EpicStoreAssistantGuidanceOnly';
import { AssistantInitialState, assistantReducer } from '../../js/containers/assistant/reducers';
import { assistantDoItForMe, assistantShowMeHow } from '../../js/containers/assistant/utils/guidance';
import { readGuidanceOnly, storeGuidanceOnly } from '../../js/containers/assistant/utils/guidanceStorage';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';

describe("Guidance only of the onCourse Assistant", () => {
  beforeEach(() => {
    sessionStorage.clear();
  });

  it("is off at first and on again after a reload of the tab", () => {
    expect(assistantReducer(undefined, { type: "init" }).guidanceOnly).toBe(false);

    sessionStorage.setItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY, "true");

    expect(assistantReducer(undefined, { type: "init" }).guidanceOnly).toBe(true);
  });

  it("is switched, kept on restart and turned off on logout", () => {
    const on = assistantReducer({ ...AssistantInitialState }, setAssistantGuidanceOnly(true));
    expect(on.guidanceOnly).toBe(true);

    expect(assistantReducer(on, restartAssistantConversationFulfilled()).guidanceOnly).toBe(true);
    expect(assistantReducer(on, { type: GET_IS_LOGGED_FULFILLED, payload: true }).guidanceOnly).toBe(true);
    expect(assistantReducer(on, { type: GET_IS_LOGGED_FULFILLED, payload: false }).guidanceOnly).toBe(false);
    expect(assistantReducer(on, setAssistantGuidanceOnly(false)).guidanceOnly).toBe(false);
  });

  it("is kept in session storage, which may refuse it", () => {
    storeGuidanceOnly(true);
    expect(sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY)).toBe("true");
    expect(readGuidanceOnly()).toBe(true);

    storeGuidanceOnly(false);
    expect(sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY)).toBeNull();
    expect(readGuidanceOnly()).toBe(false);

    const setItem = jest.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    const getItem = jest.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    try {
      expect(() => storeGuidanceOnly(true)).not.toThrow();
      expect(readGuidanceOnly()).toBe(false);
    } finally {
      setItem.mockRestore();
      getItem.mockRestore();
    }
  });

  it("is stored when switched and cleared on logout", () => {
    const action$ = new Subject<any>();
    const emitted = [];
    const subscription = EpicStoreAssistantGuidanceOnly(action$, new StateObservable<any>(new Subject(), {}), {})
      .subscribe(action => emitted.push(action));

    action$.next(setAssistantGuidanceOnly(true));
    expect(sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY)).toBe("true");

    // logging in again keeps it
    action$.next({ type: GET_IS_LOGGED_FULFILLED, payload: true });
    expect(sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY)).toBe("true");

    action$.next({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    expect(sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY)).toBeNull();

    action$.next(setAssistantGuidanceOnly(true));
    action$.next(setAssistantGuidanceOnly(false));
    expect(sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY)).toBeNull();

    expect(emitted).toEqual([]);
    subscription.unsubscribe();
  });

  it("keeps a steps card without a route under the reply, and it never prefills a screen", () => {
    const steps = mockCancelClassSteps();
    expect(steps.route).toBeUndefined();

    const waiting = assistantReducer({ ...AssistantInitialState }, sendAssistantMessage("How do I cancel a class?"));
    const answered = assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Here's how.", cards: [steps] }));
    expect(answered.messages[1].cards).toEqual([steps]);

    const loaded = assistantReducer({ ...AssistantInitialState }, getAssistantConversationFulfilled({
      conversationId: "c1",
      messages: [
        { role: "user", text: "How do I cancel a class?" },
        { role: "assistant", text: "Here's how.", cards: [steps] }
      ]
    }, 0));
    expect(loaded.messages[1].cards).toEqual([steps]);

    const opened = assistantReducer(answered, assistantLinkOpened(steps));
    expect(opened.prefill).toBeNull();
  });

  it("sends the switch with a message unless the message has its own", () => {
    expect(sendAssistantMessage("hi")).toEqual({ type: SEND_ASSISTANT_MESSAGE, payload: { text: "hi" } });
    expect(sendAssistantMessage("hi", true)).toEqual({ type: SEND_ASSISTANT_MESSAGE, payload: { text: "hi", guidanceOnly: true } });
  });

  it("asks to do it, or to show how with Guidance only for that message", () => {
    expect(assistantDoItForMe("Cancel a class")).toEqual({
      type: SEND_ASSISTANT_MESSAGE,
      payload: { text: "Do it for me: Cancel a class" }
    });
    expect(assistantShowMeHow("Change the First Aid fee to $195")).toEqual({
      type: SEND_ASSISTANT_MESSAGE,
      payload: { text: "Show me how: Change the First Aid fee to $195", guidanceOnly: true }
    });
  });
});
