/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard, AssistantConversationMessage } from '@api/model';
import {
  assistantLinkOpened,
  cancelAssistantFilterCheck,
  checkAssistantFilter,
  checkAssistantFilterFulfilled,
  clearAssistantPrefill,
  getAssistantConversationFulfilled,
  resendAssistantMessage,
  restartAssistantConversation,
  restartAssistantConversationFailed,
  restartAssistantConversationFulfilled,
  sendAssistantFeedback,
  sendAssistantFeedbackFailed,
  sendAssistantMessage,
  sendAssistantMessageFulfilled,
  sendAssistantMessageRejected,
  setAssistantOpen
} from '../../js/containers/assistant/actions';
import { AssistantInitialState, assistantReducer } from '../../js/containers/assistant/reducers';
import { AssistantState } from '../../js/containers/assistant/model';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';

// a conversation of one exchange, as shown in the panel
const withExchange = (): AssistantState => {
  const waiting = assistantReducer({ ...AssistantInitialState, open: true }, sendAssistantMessage("hi"));
  return assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Hello" }));
};

const exchanges = (...texts: string[]): AssistantConversationMessage[] => texts.map((text, index) => ({
  role: index % 2 ? "assistant" : "user",
  text
}));

const refundCard: AssistantCard = {
  type: "link",
  title: "Open refund for Invoice 304",
  route: "/paymentOut/new?invoiceId=11",
  screen: "refund",
  entity: "Invoice",
  entityId: 11,
  prefilledFields: ["payeeName", "invoices", "amount"]
};

const recordCard: AssistantCard = {
  type: "link",
  title: "Open Invoice 304",
  route: "/invoice/11",
  entity: "Invoice",
  entityId: 11,
  prefilledFields: []
};

describe("onCourse Assistant reducer", () => {
  it("starts closed and empty", () => {
    expect(assistantReducer(undefined, { type: "@@INIT" })).toEqual(AssistantInitialState);
  });

  it("opens and closes the panel", () => {
    const opened = assistantReducer(AssistantInitialState, setAssistantOpen(true));
    expect(opened.open).toBe(true);
    expect(assistantReducer(opened, setAssistantOpen(false)).open).toBe(false);
  });

  it("adds the user's message and waits for the reply", () => {
    const state = assistantReducer({ ...AssistantInitialState, error: "Old error" }, sendAssistantMessage("Create a course"));

    expect(state.messages).toEqual([expect.objectContaining({ role: "user", text: "Create a course" })]);
    expect(state.pending).toBe(true);
    expect(state.error).toBeNull();
  });

  it("ignores messages sent while waiting for a reply", () => {
    const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("first"));

    expect(assistantReducer(waiting, sendAssistantMessage("second"))).toBe(waiting);
  });

  it("adds the reply and keeps the conversation", () => {
    const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
    const state = assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Hello" }));

    expect(state.messages.map(m => [m.role, m.text])).toEqual([["user", "hi"], ["assistant", "Hello"]]);
    expect(new Set(state.messages.map(m => m.id)).size).toBe(2);
    expect(state.conversationId).toBe("c1");
    expect(state.pending).toBe(false);
  });

  it("keeps the whole history after a recorded reply", () => {
    const first = assistantReducer(AssistantInitialState, sendAssistantMessage("earlier"));
    const kept = assistantReducer(first, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Earlier reply" }));
    const waiting = assistantReducer(kept, sendAssistantMessage("hi"));
    const state = assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Hello" }));

    expect(state.conversationId).toBe("c1");
    expect(state.messages.map(m => m.text)).toEqual(["earlier", "Earlier reply", "hi", "Hello"]);
    expect(state.messages.some(m => m.startsNewConversation)).toBe(false);
  });

  it("marks the next message as a new conversation after a reply that wasn't recorded, keeping the history", () => {
    const first = assistantReducer(AssistantInitialState, sendAssistantMessage("earlier"));
    const kept = assistantReducer(first, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Earlier reply" }));
    const waiting = assistantReducer(kept, sendAssistantMessage("hi"));
    const notRecorded = assistantReducer(waiting, sendAssistantMessageFulfilled({ text: "Hello" }));

    expect(notRecorded.conversationId).toBeNull();
    expect(notRecorded.messages.some(m => m.startsNewConversation)).toBe(false);

    const next = assistantReducer(notRecorded, sendAssistantMessage("again"));
    const state = assistantReducer(next, sendAssistantMessageFulfilled({ conversationId: "c2", text: "New reply" }));

    expect(state.messages.map(m => m.text)).toEqual(["earlier", "Earlier reply", "hi", "Hello", "again", "New reply"]);
    expect(state.messages.map(m => Boolean(m.startsNewConversation))).toEqual([false, false, false, false, true, false]);
    expect(state.newConversationNext).toBe(false);

    // the conversation goes on without another mark
    const more = assistantReducer(state, sendAssistantMessage("more"));
    expect(more.messages[more.messages.length - 1].startsNewConversation).toBe(false);
  });

  it("shows the error and lets the user try again", () => {
    const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
    const state = assistantReducer(waiting, sendAssistantMessageRejected("Can't answer"));

    expect(state.pending).toBe(false);
    expect(state.error).toBe("Can't answer");
    expect(state.messages).toEqual([expect.objectContaining({ role: "user", text: "hi", notSent: true })]);
  });

  it("sends a failed message again in its place, with its own Guidance only", () => {
    const sending = assistantReducer(withExchange(), sendAssistantMessage("Show me how: Cancel a class", true));
    const failed = assistantReducer(sending, sendAssistantMessageRejected("Can't answer"));
    // the user went on meanwhile: the failed message stays marked above
    const other = assistantReducer(assistantReducer(failed, sendAssistantMessage("more")), sendAssistantMessageFulfilled({
      conversationId: "c1", text: "Sure"
    }));
    expect(other.messages.map(m => [m.text, Boolean(m.notSent)])).toEqual([
      ["hi", false], ["Hello", false], ["Show me how: Cancel a class", true], ["more", false], ["Sure", false]
    ]);

    const again = resendAssistantMessage(other.messages[2]);
    expect(again.payload).toEqual(expect.objectContaining({ text: "Show me how: Cancel a class", guidanceOnly: true }));
    const retry = assistantReducer(other, again);
    expect(retry.pending).toBe(true);
    expect(retry.error).toBeNull();

    const answered = assistantReducer(retry, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Here's how" }));
    expect(answered.messages.map(m => m.text)).toEqual(["hi", "Hello", "more", "Sure", "Show me how: Cancel a class", "Here's how"]);
    expect(answered.messages.some(m => m.notSent)).toBe(false);
  });

  it("leaves no failed message when the user types it again", () => {
    const failed = assistantReducer(assistantReducer(withExchange(), sendAssistantMessage("more")), sendAssistantMessageRejected("Can't answer"));
    const answered = assistantReducer(assistantReducer(failed, sendAssistantMessage("more")), sendAssistantMessageFulfilled({
      conversationId: "c1", text: "Sure"
    }));

    expect(answered.messages.map(m => [m.text, Boolean(m.notSent)])).toEqual([["hi", false], ["Hello", false], ["more", false], ["Sure", false]]);
  });

  it("keeps the mark of a new conversation when the failed message that has it is sent again later", () => {
    const waiting = assistantReducer(withExchange(), sendAssistantMessage("more"));
    const notRecorded = assistantReducer(waiting, sendAssistantMessageFulfilled({ text: "Sure" }));
    const failed = assistantReducer(assistantReducer(notRecorded, sendAssistantMessage("first")), sendAssistantMessageRejected("Can't answer"));
    const other = assistantReducer(assistantReducer(failed, sendAssistantMessage("second")), sendAssistantMessageFulfilled({
      conversationId: "c2", text: "Second reply"
    }));

    const retry = assistantReducer(other, resendAssistantMessage(other.messages.find(m => m.notSent)));

    expect(retry.messages.map(m => [m.text, Boolean(m.startsNewConversation)])).toEqual([
      ["hi", false], ["Hello", false], ["more", false], ["Sure", false], ["second", true], ["Second reply", false], ["first", false]
    ]);
  });

  it("marks the second message after a first-ever reply that wasn't recorded", () => {
    const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
    const notRecorded = assistantReducer(waiting, sendAssistantMessageFulfilled({ text: "Hello" }));
    const state = assistantReducer(notRecorded, sendAssistantMessage("again"));

    expect(state.messages.map(m => Boolean(m.startsNewConversation))).toEqual([false, false, true]);
    expect(state.newConversationNext).toBe(false);
  });

  it("still marks a new conversation after its first message failed to send", () => {
    const waiting = assistantReducer(withExchange(), sendAssistantMessage("more"));
    const notRecorded = assistantReducer(waiting, sendAssistantMessageFulfilled({ text: "Sure" }));
    const sending = assistantReducer(notRecorded, sendAssistantMessage("again"));
    expect(sending.newConversationNext).toBe(false);

    const failed = assistantReducer(sending, sendAssistantMessageRejected("Can't answer"));
    expect(failed.newConversationNext).toBe(true);
    expect(failed.messages.at(-1).startsNewConversation).toBe(true);

    // the retry takes the place of the failed message, with its mark
    const retry = assistantReducer(failed, sendAssistantMessage("again"));
    expect(retry.messages.map(m => Boolean(m.startsNewConversation))).toEqual([false, false, false, false, true]);
    const answered = assistantReducer(retry, sendAssistantMessageFulfilled({ conversationId: "c2", text: "Hi again" }));
    expect(answered.newConversationNext).toBe(false);

    // a retry that fails too keeps the new conversation, still marked once
    const failedAgain = assistantReducer(retry, sendAssistantMessageRejected("Can't answer"));
    expect(failedAgain.newConversationNext).toBe(true);
    const third = assistantReducer(failedAgain, sendAssistantMessage("again"));
    expect(third.messages.map(m => Boolean(m.startsNewConversation))).toEqual([false, false, false, false, true]);
    expect(assistantReducer(third, sendAssistantMessageFulfilled({ conversationId: "c2", text: "Hi again" })).newConversationNext).toBe(false);
  });

  it("marks nothing without an answered exchange above, also after a failed first send", () => {
    const waiting = assistantReducer({ ...AssistantInitialState, newConversationNext: true }, sendAssistantMessage("hi"));
    expect(waiting.messages[0].startsNewConversation).toBe(false);
    expect(waiting.newConversationNext).toBe(false);

    const failed = assistantReducer(waiting, sendAssistantMessageRejected("Can't answer"));
    const retry = assistantReducer(failed, sendAssistantMessage("hi"));
    expect(retry.messages.map(m => Boolean(m.startsNewConversation))).toEqual([false]);
    expect(retry.newConversationNext).toBe(false);
  });

  it("forgets that the next message starts a new conversation on logout", () => {
    const waiting = assistantReducer(withExchange(), sendAssistantMessage("more"));
    const notRecorded = assistantReducer(waiting, sendAssistantMessageFulfilled({ text: "Sure" }));
    expect(notRecorded.newConversationNext).toBe(true);

    expect(assistantReducer(notRecorded, { type: GET_IS_LOGGED_FULFILLED, payload: false }).newConversationNext).toBe(false);
  });

  it("forgets everything on logout", () => {
    const waiting = assistantReducer({ ...AssistantInitialState, open: true }, sendAssistantMessage("hi"));
    const state = assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Hello" }));

    expect(assistantReducer(state, { type: GET_IS_LOGGED_FULFILLED, payload: true })).toBe(state);
    expect(assistantReducer(state, { type: GET_IS_LOGGED_FULFILLED, payload: false })).toEqual({ ...AssistantInitialState, revision: expect.any(Number) });
  });

  it("ignores a reply or an error that comes after logout", () => {
    const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
    const loggedOut = assistantReducer(waiting, { type: GET_IS_LOGGED_FULFILLED, payload: false });

    expect(assistantReducer(loggedOut, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Hello" }))).toBe(loggedOut);
    expect(assistantReducer(loggedOut, sendAssistantMessageRejected("Can't answer"))).toBe(loggedOut);
  });

  it("shows the conversation loaded from the server", () => {
    const state = assistantReducer(AssistantInitialState, getAssistantConversationFulfilled(
      { conversationId: "c1", messages: exchanges("hi", "Hello") }, AssistantInitialState.revision
    ));

    expect(state.conversationId).toBe("c1");
    expect(state.messages.map(m => [m.role, m.text])).toEqual([["user", "hi"], ["assistant", "Hello"]]);
  });

  it("adds only the messages sent from another tab, keeping the ones shown", () => {
    const state = withExchange();
    const loaded = assistantReducer(state, getAssistantConversationFulfilled(
      { conversationId: "c1", messages: exchanges("hi", "Hello", "more", "Sure") }, state.revision
    ));

    expect(loaded.messages.slice(0, 2)).toEqual(state.messages);
    expect(loaded.messages.map(m => m.text)).toEqual(["hi", "Hello", "more", "Sure"]);
    expect(assistantReducer(loaded, getAssistantConversationFulfilled(
      { conversationId: "c1", messages: exchanges("hi", "Hello", "more", "Sure") }, loaded.revision
    ))).toBe(loaded);
  });

  it("keeps a first message whose send failed and its error when the conversation is loaded", () => {
    const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
    const failed = assistantReducer(waiting, sendAssistantMessageRejected("Can't answer"));

    // the server kept no conversation
    expect(assistantReducer(failed, getAssistantConversationFulfilled({ messages: [] }, failed.revision))).toBe(failed);
  });

  it("keeps a message whose send failed after the messages loaded from another tab", () => {
    const state = withExchange();
    const failed = assistantReducer(assistantReducer(state, sendAssistantMessage("more")), sendAssistantMessageRejected("Can't answer"));

    expect(assistantReducer(failed, getAssistantConversationFulfilled(
      { conversationId: "c1", messages: exchanges("hi", "Hello") }, failed.revision
    ))).toBe(failed);

    const loaded = assistantReducer(failed, getAssistantConversationFulfilled(
      { conversationId: "c1", messages: exchanges("hi", "Hello", "from the other tab", "Sure") }, failed.revision
    ));
    expect(loaded.messages.map(m => m.text)).toEqual(["hi", "Hello", "from the other tab", "Sure", "more"]);
    expect(loaded.messages.at(-1)).toBe(failed.messages.at(-1));
    expect(loaded.error).toBe("Can't answer");
  });

  it("drops a failed message and its error when the server answered it after all", () => {
    const state = withExchange();
    const failed = assistantReducer(assistantReducer(state, sendAssistantMessage("more")), sendAssistantMessageRejected("Can't answer"));

    const loaded = assistantReducer(failed, getAssistantConversationFulfilled(
      { conversationId: "c1", messages: exchanges("hi", "Hello", "more", "Sure") }, failed.revision
    ));

    expect(loaded.messages.map(m => [m.text, Boolean(m.notSent)])).toEqual([["hi", false], ["Hello", false], ["more", false], ["Sure", false]]);
    expect(loaded.error).toBeNull();
  });

  it("clears the conversation restarted in another tab", () => {
    const state = withExchange();
    const loaded = assistantReducer(state, getAssistantConversationFulfilled({ messages: [] }, state.revision));

    expect(loaded.conversationId).toBeNull();
    expect(loaded.messages).toEqual([]);
  });

  it("drops a conversation loaded before the user went on with it", () => {
    const state = withExchange();
    const requestedAt = state.revision;
    const waiting = assistantReducer(state, sendAssistantMessage("more"));
    const stale = getAssistantConversationFulfilled({ conversationId: "c1", messages: exchanges("hi", "Hello") }, requestedAt);

    // nor while a reply is on its way
    expect(assistantReducer(waiting, getAssistantConversationFulfilled({ messages: [] }, waiting.revision))).toBe(waiting);
    const answered = assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Sure" }));
    expect(assistantReducer(answered, stale)).toBe(answered);
  });

  it("marks the message as a new conversation when the server started one, keeping the history", () => {
    const waiting = assistantReducer(withExchange(), sendAssistantMessage("more"));
    const state = assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c2", text: "Sure" }));

    expect(state.conversationId).toBe("c2");
    expect(state.messages.map(m => m.text)).toEqual(["hi", "Hello", "more", "Sure"]);
    expect(state.messages.map(m => Boolean(m.startsNewConversation))).toEqual([false, false, true, false]);
  });

  it("has no current conversation when the server didn't keep the new one", () => {
    const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
    const state = assistantReducer(waiting, sendAssistantMessageFulfilled({ text: "Hello" }));

    expect(state.conversationId).toBeNull();
    expect(state.messages.map(m => m.text)).toEqual(["hi", "Hello"]);
    expect(state.newConversationNext).toBe(true);
    // a reload shows none, and nothing above is left to start a new conversation after
    const loaded = assistantReducer(state, getAssistantConversationFulfilled({ messages: [] }, state.revision));
    expect(loaded.messages).toEqual([]);
    expect(loaded.newConversationNext).toBe(false);
  });

  it("starts afresh after a restart, without marking a new conversation", () => {
    const waiting = assistantReducer(withExchange(), sendAssistantMessage("more"));
    const notRecorded = assistantReducer(waiting, sendAssistantMessageFulfilled({ text: "Sure" }));
    expect(notRecorded.newConversationNext).toBe(true);

    const restarted = assistantReducer(assistantReducer(notRecorded, restartAssistantConversation()), restartAssistantConversationFulfilled());
    expect(restarted.newConversationNext).toBe(false);
    expect(assistantReducer(restarted, { type: GET_IS_LOGGED_FULFILLED, payload: false }).newConversationNext).toBe(false);
  });

  it("restarts the conversation once it is cleared on the server", () => {
    const state = withExchange();
    const restarting = assistantReducer({ ...state, error: "Old error" }, restartAssistantConversation());

    expect(restarting.restarting).toBe(true);
    expect(restarting.messages).toEqual(state.messages);
    expect(restarting.error).toBeNull();

    const restarted = assistantReducer(restarting, restartAssistantConversationFulfilled());
    expect(restarted).toEqual({ ...AssistantInitialState, open: true, revision: expect.any(Number) });
    // a conversation loaded before the restart doesn't bring it back
    expect(assistantReducer(restarted, getAssistantConversationFulfilled(
      { conversationId: "c1", messages: exchanges("hi", "Hello") }, state.revision
    ))).toBe(restarted);
  });

  it("drops a reply that comes after the restart", () => {
    const waiting = assistantReducer(withExchange(), sendAssistantMessage("more"));
    const restarted = assistantReducer(assistantReducer(waiting, restartAssistantConversation()), restartAssistantConversationFulfilled());

    expect(restarted.pending).toBe(false);
    expect(assistantReducer(restarted, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Late" }))).toBe(restarted);
  });

  it("keeps the conversation and shows the error when the restart fails", () => {
    const state = withExchange();
    const failed = assistantReducer(assistantReducer(state, restartAssistantConversation()), restartAssistantConversationFailed("Can't clear"));

    expect(failed.restarting).toBe(false);
    expect(failed.error).toBe("Can't clear");
    expect(failed.messages).toEqual(state.messages);
  });

  it("keeps an error when the conversation loaded meanwhile goes on, and clears it when it is replaced", () => {
    const state = withExchange();
    const failed = assistantReducer(assistantReducer(state, restartAssistantConversation()), restartAssistantConversationFailed("Can't clear"));

    const continued = assistantReducer(failed, getAssistantConversationFulfilled(
      { conversationId: "c1", messages: exchanges("hi", "Hello", "more", "Sure") }, failed.revision
    ));
    expect(continued.messages.map(m => m.text)).toEqual(["hi", "Hello", "more", "Sure"]);
    expect(continued.error).toBe("Can't clear");

    const replaced = assistantReducer(failed, getAssistantConversationFulfilled(
      { conversationId: "c2", messages: exchanges("other", "Reply") }, failed.revision
    ));
    expect(replaced.conversationId).toBe("c2");
    expect(replaced.error).toBeNull();
  });

  it("drops a conversation loaded before logout", () => {
    const loggedOut = assistantReducer(AssistantInitialState, { type: GET_IS_LOGGED_FULFILLED, payload: false });

    expect(assistantReducer(loggedOut, getAssistantConversationFulfilled(
      { conversationId: "c1", messages: exchanges("hi", "Hello") }, AssistantInitialState.revision
    ))).toBe(loggedOut);
  });

  describe("links", () => {
    it("keeps the cards under the reply", () => {
      const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("Refund Invoice 304"));
      const state = assistantReducer(waiting, sendAssistantMessageFulfilled({
        conversationId: "c1", text: "I've prefilled the refund screen", cards: [refundCard]
      }));

      expect(state.messages[1]).toEqual(expect.objectContaining({ role: "assistant", cards: [refundCard] }));
      expect(state.messages[0].cards).toBeUndefined();
    });

    it("keeps no cards for a reply without any", () => {
      expect(withExchange().messages[1].cards).toBeUndefined();
    });

    it("loads the cards of the conversation kept on the server", () => {
      const state = assistantReducer(AssistantInitialState, getAssistantConversationFulfilled({
        conversationId: "c1",
        messages: [{ role: "user", text: "Refund Invoice 304" }, { role: "assistant", text: "Prefilled", cards: [refundCard] }]
      }, AssistantInitialState.revision));

      expect(state.messages.map(m => m.cards)).toEqual([undefined, [refundCard]]);
    });

    it("marks the fields of a prefilled screen when its link is opened, and keeps the conversation", () => {
      const conversation = withExchange();
      const state = assistantReducer(conversation, assistantLinkOpened(refundCard));

      expect(state.prefill).toEqual({ pathname: "/paymentOut/new", screen: "refund", fields: ["payeeName", "invoices", "amount"] });
      expect(state.linksOpened).toBe(conversation.linksOpened + 1);
      expect(state.open).toBe(true);
      expect(state.messages).toBe(conversation.messages);
      expect(state.conversationId).toBe("c1");
    });

    it("marks nothing for a link to a record", () => {
      const prefilled = assistantReducer(AssistantInitialState, assistantLinkOpened(refundCard));
      const state = assistantReducer(prefilled, assistantLinkOpened(recordCard));

      expect(state.prefill).toBeNull();
      expect(state.linksOpened).toBe(2);
    });

    it("stops marking the fields when the user leaves the screen, and after logout", () => {
      const prefilled = assistantReducer(AssistantInitialState, assistantLinkOpened(refundCard));

      expect(assistantReducer(prefilled, clearAssistantPrefill()).prefill).toBeNull();
      expect(assistantReducer(AssistantInitialState, clearAssistantPrefill())).toBe(AssistantInitialState);
      expect(assistantReducer(prefilled, { type: GET_IS_LOGGED_FULFILLED, payload: false }).prefill).toBeNull();
    });
  });

  describe("suggestions", () => {
    it("keeps the next steps under the reply", () => {
      const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("How many classes start next week?"));
      const state = assistantReducer(waiting, sendAssistantMessageFulfilled({
        conversationId: "c1", text: "There are 3 classes.", suggestions: ["Show these classes", "Check their conflicts"]
      }));

      expect(state.messages.map(m => m.suggestions)).toEqual([undefined, ["Show these classes", "Check their conflicts"]]);
    });

    it("keeps no suggestions for a reply without any", () => {
      const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
      const state = assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Hello", suggestions: [] }));

      expect(state.messages[1].suggestions).toBeUndefined();
      expect(withExchange().messages[1].suggestions).toBeUndefined();
    });

    it("keeps the suggestions of the replies above when the user sends the next message", () => {
      const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
      const answered = assistantReducer(waiting, sendAssistantMessageFulfilled({
        conversationId: "c1", text: "Hello", suggestions: ["Show classes"]
      }));
      const state = assistantReducer(answered, sendAssistantMessage("Show classes"));

      // the latest message is the user's: the panel shows no suggestions until the next reply
      expect(state.messages.map(m => m.role)).toEqual(["user", "assistant", "user"]);
      expect(state.messages[1].suggestions).toEqual(["Show classes"]);
    });

    it("loads the suggestions of the conversation kept on the server", () => {
      const state = assistantReducer(AssistantInitialState, getAssistantConversationFulfilled({
        conversationId: "c1",
        messages: [
          { role: "user", text: "hi", suggestions: [] },
          { role: "assistant", text: "Hello", suggestions: ["Show classes", "Check conflicts"] }
        ]
      }, AssistantInitialState.revision));

      expect(state.messages.map(m => m.suggestions)).toEqual([undefined, ["Show classes", "Check conflicts"]]);
    });
  });

  it("keeps the reply's id to rate it by", () => {
    const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
    const state = assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Hello", replyId: 7 }));

    expect(state.messages.map(m => m.replyId)).toEqual([undefined, 7]);
  });

  it("keeps the replies' ids of a loaded conversation", () => {
    const state = assistantReducer(AssistantInitialState, getAssistantConversationFulfilled({
      conversationId: "c1",
      messages: [{ role: "user", text: "hi" }, { role: "assistant", text: "Hello", replyId: 3 }]
    }, AssistantInitialState.revision));

    expect(state.messages.map(m => m.replyId)).toEqual([undefined, 3]);
  });

  it("shows the rating of a reply at once and its error when it couldn't be saved", () => {
    const waiting = assistantReducer(AssistantInitialState, sendAssistantMessage("hi"));
    const state = assistantReducer(waiting, sendAssistantMessageFulfilled({ conversationId: "c1", text: "Hello", replyId: 7 }));

    const rated = assistantReducer(state, sendAssistantFeedback(7, "up"));
    expect(rated.messages[1]).toEqual(expect.objectContaining({ feedback: "up", feedbackError: null }));
    expect(rated.messages[0].feedback).toBeUndefined();

    const failed = assistantReducer(rated, sendAssistantFeedbackFailed(7, "Can't save"));
    expect(failed.messages[1]).toEqual(expect.objectContaining({ feedback: null, feedbackError: "Can't save" }));

    const again = assistantReducer(failed, sendAssistantFeedback(7, "down"));
    expect(again.messages[1]).toEqual(expect.objectContaining({ feedback: "down", feedbackError: null }));
  });

  it("keeps the check of an edited filter search under its own card", () => {
    const first = checkAssistantFilter("card-1", "Room", "/room", "seatedCapacity >");
    const checking = assistantReducer(AssistantInitialState, first);
    expect(checking.filterChecks).toEqual({
      "card-1": {
        id: first.payload.id, search: "seatedCapacity >", route: "/room", pending: true, errors: []
      }
    });

    const errors = [{ message: "Unexpected end of the search", line: 1, position: 16 }];
    const invalid = assistantReducer(checking, checkAssistantFilterFulfilled(first.payload.id, "card-1", "seatedCapacity >", errors));
    expect(invalid.filterChecks["card-1"]).toEqual(expect.objectContaining({ search: "seatedCapacity >", pending: false, errors }));

    // checking another card leaves this card's errors as they are
    const otherCard = checkAssistantFilter("card-2", "Site", "/site", "isShownOnWeb is true");
    const other = assistantReducer(invalid, otherCard);
    expect(other.filterChecks["card-1"]).toBe(invalid.filterChecks["card-1"]);

    // the results of both cards come in, whichever comes first
    const again = checkAssistantFilter("card-1", "Room", "/room", "seatedCapacity > 30");
    const recheck = assistantReducer(other, again);
    const both = assistantReducer(
      assistantReducer(recheck, checkAssistantFilterFulfilled(otherCard.payload.id, "card-2", "isShownOnWeb is true", [])),
      checkAssistantFilterFulfilled(again.payload.id, "card-1", "seatedCapacity > 30", [])
    );
    expect(both.filterChecks["card-1"]).toEqual(expect.objectContaining({ search: "seatedCapacity > 30", pending: false, errors: [] }));
    expect(both.filterChecks["card-2"]).toEqual(expect.objectContaining({ search: "isShownOnWeb is true", route: "/site", pending: false }));

    // a late result of an earlier check of the card is dropped
    expect(assistantReducer(recheck, checkAssistantFilterFulfilled(first.payload.id, "card-1", "seatedCapacity >", errors))).toBe(recheck);

    // the user changed the search while it was checked: the check is dropped, and its result too
    const cancelled = assistantReducer(recheck, cancelAssistantFilterCheck("card-1"));
    expect(cancelled.filterChecks["card-1"]).toBeUndefined();
    expect(cancelled.filterChecks["card-2"]).toBe(recheck.filterChecks["card-2"]);
    expect(assistantReducer(cancelled, checkAssistantFilterFulfilled(again.payload.id, "card-1", "seatedCapacity > 30", []))).toBe(cancelled);

    expect(assistantReducer(both, restartAssistantConversationFulfilled()).filterChecks).toEqual({});
    expect(assistantReducer(both, { type: GET_IS_LOGGED_FULFILLED, payload: false }).filterChecks).toEqual({});
    // a result that comes after the conversation was cleared is dropped
    const cleared = assistantReducer(recheck, restartAssistantConversationFulfilled());
    expect(assistantReducer(cleared, checkAssistantFilterFulfilled(again.payload.id, "card-1", "seatedCapacity > 30", []))).toBe(cleared);
  });
});
