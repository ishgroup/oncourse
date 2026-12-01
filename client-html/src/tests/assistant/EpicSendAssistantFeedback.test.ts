/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// the test store first: the epic and the store import each other
import { DefaultEpic } from '../common/Default.Epic';
import { mockedAPI } from '../TestEntry';
import { GET_USER_PREFERENCES } from '../../js/common/actions';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import { AssistantApiMock } from '../../dev/mock/api/assistant/AssistantApiMock';
import {
  SEND_ASSISTANT_FEEDBACK_FAILED,
  SEND_ASSISTANT_FEEDBACK_FULFILLED,
  sendAssistantFeedback
} from '../../js/containers/assistant/actions';
import { EpicSendAssistantFeedback } from '../../js/containers/assistant/epics/EpicSendAssistantFeedback';
import { AssistantInitialState } from '../../js/containers/assistant/reducers';

const FEEDBACK_URL = "/v1/assistant/feedback";

describe("Rate a reply of the onCourse Assistant epic", () => {
  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("sends the rating and the comment", async () => {
    await DefaultEpic({
      action: sendAssistantFeedback(7, "down", "Wrong room"),
      epic: EpicSendAssistantFeedback,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [{ type: SEND_ASSISTANT_FEEDBACK_FULFILLED, payload: { replyId: 7 } }]
    });

    expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual({ replyId: 7, rating: "down", comment: "Wrong room" });
  });

  it("sends a rating without a comment", async () => {
    await DefaultEpic({
      action: sendAssistantFeedback(7, "up"),
      epic: EpicSendAssistantFeedback,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [{ type: SEND_ASSISTANT_FEEDBACK_FULFILLED, payload: { replyId: 7 } }]
    });

    expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual({ replyId: 7, rating: "up" });
  });

  it("shows the server's message when the rating isn't saved", () => {
    mockedAPI.api.onPost(FEEDBACK_URL).reply(400, { errorMessage: "The reply to rate was not found" });

    return DefaultEpic({
      action: sendAssistantFeedback(7, "up"),
      epic: EpicSendAssistantFeedback,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [
        { type: SEND_ASSISTANT_FEEDBACK_FAILED, payload: { replyId: 7, message: "The reply to rate was not found" } }
      ]
    });
  });

  it("reloads the availability when the assistant is not available", () => {
    mockedAPI.api.onPost(FEEDBACK_URL).reply(403, { errorMessage: "The onCourse Assistant is not available to you" });

    return DefaultEpic({
      action: sendAssistantFeedback(7, "up"),
      epic: EpicSendAssistantFeedback,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [
        { type: SEND_ASSISTANT_FEEDBACK_FAILED, payload: { replyId: 7, message: "The onCourse Assistant is not available to you" } },
        { type: GET_USER_PREFERENCES, payload: [ASSISTANT_AVAILABLE_KEY] }
      ]
    });
  });
});
