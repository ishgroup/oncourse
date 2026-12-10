/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// the test store first: the epic and the store import each other
import { DefaultEpic } from '../common/Default.Epic';
import { mockedAPI } from '../TestEntry';
import { AssistantApiMock } from '../../dev/mock/api/assistant/AssistantApiMock';
import {
  ASSISTANT_CHANGE_SET_FAILED,
  confirmAssistantChangeSet,
  SEND_ASSISTANT_MESSAGE_FULFILLED,
  sendAssistantMessage
} from '../../js/containers/assistant/actions';
import { EpicDecideAssistantChangeSet } from '../../js/containers/assistant/epics/EpicDecideAssistantChangeSet';
import { EpicSendAssistantMessage } from '../../js/containers/assistant/epics/EpicSendAssistantMessage';
import { AssistantInitialState } from '../../js/containers/assistant/reducers';

const MESSAGE_URL = "/v1/assistant/message";
const CONFIRM_URL = "/v1/assistant/changeSet/confirm";

const MESSAGE = "Save this search as a filter of the Classes list (CourseClass): isCancelled is true";

const review = {
  type: "review",
  title: 'Save the filter "Cancelled classes" of the Classes list',
  changeSetId: "cs-1",
  changes: [{ entity: "SavedFind", record: 'Filter "Cancelled classes" of the Classes list', field: "Search", after: "isCancelled is true" }],
  notAffected: [],
  warnings: [],
  problems: [],
  canConfirm: true,
  status: "proposed",
  prefilledFields: []
};

const store = () => ({ assistant: { ...AssistantInitialState } });

describe("Save an AQL filter through the review card epics", () => {
  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("sends Save as filter as the user's message, and the reply proposes the filter on a review card", async () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(200, {
      conversationId: "c1", text: "The card proposes saving the filter Cancelled classes.", replyId: 7, cards: [review]
    });

    await DefaultEpic({
      action: sendAssistantMessage(MESSAGE),
      epic: EpicSendAssistantMessage,
      store,
      processData: () => [{
        type: SEND_ASSISTANT_MESSAGE_FULFILLED,
        payload: expect.objectContaining({ conversationId: "c1", cards: [review] })
      }]
    });

    // only the message: the filter isn't saved through /filter
    expect(mockedAPI.api.history.post.map(request => request.url)).toEqual([MESSAGE_URL]);
    expect(JSON.parse(mockedAPI.api.history.post[0].data).text).toEqual(MESSAGE);
  });

  it("shows why a search that is no longer valid wasn't saved, and the card still waits", () => {
    const message = "Nothing was changed: onCourse can't save these changes: The search is no longer valid: unknown field gone.";
    mockedAPI.api.onPost(CONFIRM_URL).reply(400, { errorMessage: message });

    return DefaultEpic({
      action: confirmAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message, status: undefined } }]
    });
  });
});
