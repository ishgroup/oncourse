/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { mockFeeReview } from '../../dev/mock/api/assistant/AssistantApiMock';
import {
  assistantChangeSetDecided,
  assistantChangeSetFailed,
  cancelAssistantChangeSet,
  checkAssistantChangeSet,
  confirmAssistantChangeSet,
  restartAssistantConversationFulfilled,
  sendAssistantMessage,
  sendAssistantMessageFulfilled,
  undoAssistantChangeSet
} from '../../js/containers/assistant/actions';
import { AssistantInitialState, assistantReducer } from '../../js/containers/assistant/reducers';
import { AssistantState } from '../../js/containers/assistant/model';

// a reply with a review card of change set cs-1
const withReview = (): AssistantState => {
  const waiting = assistantReducer({ ...AssistantInitialState, open: true }, sendAssistantMessage("Change the fee of ATT1-123 to 250"));
  return assistantReducer(waiting, sendAssistantMessageFulfilled({
    conversationId: "c1",
    text: "I've proposed the new fee.",
    cards: [mockFeeReview("ATT1-123", "250.00", "cs-1")]
  }));
};

const reviewCard = (state: AssistantState) => state.messages[1].cards[0];

describe("Review cards in the onCourse Assistant reducer", () => {
  it("marks the card as waiting while it is confirmed", () => {
    const confirming = assistantReducer(withReview(), confirmAssistantChangeSet("cs-1"));

    expect(confirming.reviews).toEqual({ "cs-1": { pending: true } });
    expect(reviewCard(confirming).status).toBe("proposed");
  });

  it("shows the new status once the server confirmed it", () => {
    const confirming = assistantReducer(withReview(), confirmAssistantChangeSet("cs-1"));

    const applied = assistantReducer(confirming, assistantChangeSetDecided("cs-1", "applied"));

    expect(reviewCard(applied).status).toBe("applied");
    expect(applied.reviews).toEqual({});
    // the rest of the card stays as it was
    expect(reviewCard(applied).changes).toEqual(reviewCard(confirming).changes);
  });

  it("waits while it is checked, and offers Confirm again when it is proposed again", () => {
    const applying = assistantReducer(withReview(), assistantChangeSetFailed("cs-1", "Still being saved", "applying"));
    const checking = assistantReducer(applying, checkAssistantChangeSet("cs-1"));

    expect(checking.reviews).toEqual({ "cs-1": { pending: true } });

    const proposed = assistantReducer(checking, assistantChangeSetDecided("cs-1", "proposed"));

    expect(reviewCard(proposed).status).toBe("proposed");
    expect(proposed.reviews).toEqual({});
  });

  it("shows a cancelled card", () => {
    const cancelling = assistantReducer(withReview(), cancelAssistantChangeSet("cs-1"));

    expect(reviewCard(assistantReducer(cancelling, assistantChangeSetDecided("cs-1", "cancelled"))).status).toBe("cancelled");
  });

  it("shows the error under the card and keeps it waiting", () => {
    const confirming = assistantReducer(withReview(), confirmAssistantChangeSet("cs-1"));

    const failed = assistantReducer(confirming, assistantChangeSetFailed("cs-1", "Your role doesn't allow it"));

    expect(failed.reviews).toEqual({ "cs-1": { error: "Your role doesn't allow it" } });
    expect(reviewCard(failed).status).toBe("proposed");
  });

  it("shows an expired card when the server no longer has it", () => {
    const failed = assistantReducer(withReview(), assistantChangeSetFailed("cs-1", "This proposal has expired.", "expired"));

    expect(reviewCard(failed).status).toBe("expired");
  });

  it("offers Undo once the server applied it, and shows the card undone after Undo", () => {
    const applied = assistantReducer(withReview(), assistantChangeSetDecided("cs-1", "applied", true));

    expect(reviewCard(applied).status).toBe("applied");
    expect(reviewCard(applied).canUndo).toBe(true);

    const undoing = assistantReducer(applied, undoAssistantChangeSet("cs-1"));

    expect(undoing.reviews).toEqual({ "cs-1": { pending: true } });

    const undone = assistantReducer(undoing, assistantChangeSetDecided("cs-1", "undone", false));

    expect(reviewCard(undone).status).toBe("undone");
    expect(reviewCard(undone).canUndo).toBe(false);
    expect(undone.reviews).toEqual({});
  });

  it("keeps the card applied, without Undo, when the server refuses the undo", () => {
    const applied = assistantReducer(withReview(), assistantChangeSetDecided("cs-1", "applied", true));

    const refused = assistantReducer(applied, assistantChangeSetFailed("cs-1", "Nothing was undone", "applied", false));

    expect(reviewCard(refused).status).toBe("applied");
    expect(reviewCard(refused).canUndo).toBe(false);
    expect(refused.reviews).toEqual({ "cs-1": { error: "Nothing was undone" } });
  });

  it("keeps Undo when the server says nothing about it", () => {
    const applied = assistantReducer(withReview(), assistantChangeSetDecided("cs-1", "applied", true));

    const failed = assistantReducer(applied, assistantChangeSetFailed("cs-1", "Couldn't save"));
    const checked = assistantReducer(failed, assistantChangeSetDecided("cs-1", "applied"));

    expect(reviewCard(failed).canUndo).toBe(true);
    expect(reviewCard(checked).canUndo).toBe(true);
  });

  it("forgets the cards' decisions on restart", () => {
    const failed = assistantReducer(withReview(), assistantChangeSetFailed("cs-1", "Failed"));

    expect(assistantReducer(failed, restartAssistantConversationFulfilled()).reviews).toEqual({});
  });
});
