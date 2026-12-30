/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// the test store first: the epic and the store import each other
import { DefaultEpic } from '../common/Default.Epic';
import { mockedAPI } from '../TestEntry';
import { GET_USER_PREFERENCES } from '../../js/common/actions';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import { AssistantApiMock, MOCK_CHANGE_SET_STATUS_URL } from '../../dev/mock/api/assistant/AssistantApiMock';
import {
  ASSISTANT_CHANGE_SET_DECIDED,
  ASSISTANT_CHANGE_SET_FAILED,
  checkAssistantChangeSet,
  confirmAssistantChangeSet,
  undoAssistantChangeSet
} from '../../js/containers/assistant/actions';
import { EpicCheckAssistantChangeSet } from '../../js/containers/assistant/epics/EpicCheckAssistantChangeSet';
import { EpicDecideAssistantChangeSet } from '../../js/containers/assistant/epics/EpicDecideAssistantChangeSet';
import { EpicUndoAssistantChangeSet } from '../../js/containers/assistant/epics/EpicUndoAssistantChangeSet';
import { AssistantInitialState } from '../../js/containers/assistant/reducers';

const UNDO_URL = "/v1/assistant/changeSet/undo";

const store = () => ({ assistant: { ...AssistantInitialState } });

describe("Undo a change the onCourse Assistant made epic", () => {
  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("undoes the change set, and the card stops offering Undo", async () => {
    mockedAPI.api.onPost(UNDO_URL).reply(200, { changeSetId: "cs-1", status: "undone", canUndo: false });

    await DefaultEpic({
      action: undoAssistantChangeSet("cs-1"),
      epic: EpicUndoAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_DECIDED, payload: { changeSetId: "cs-1", status: "undone", canUndo: false } }]
    });

    expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual({ changeSetId: "cs-1" });
  });

  it("stops offering Undo when the records changed since, and says why", () => {
    const message = "Nothing was undone: some of these records changed since this change was made. Change them back yourself in onCourse.";
    mockedAPI.api.onPost(UNDO_URL).reply(409, { changeSetId: "cs-1", status: "applied", errorMessage: message, canUndo: false });

    return DefaultEpic({
      action: undoAssistantChangeSet("cs-1"),
      epic: EpicUndoAssistantChangeSet,
      store,
      processData: () => [{
        type: ASSISTANT_CHANGE_SET_FAILED,
        payload: { changeSetId: "cs-1", message, status: "applied", canUndo: false }
      }]
    });
  });

  it("shows a change set undone in another tab as undone", () => {
    mockedAPI.api.onPost(UNDO_URL).reply(409, { changeSetId: "cs-1", status: "undone", errorMessage: "This change was undone already." });

    return DefaultEpic({
      action: undoAssistantChangeSet("cs-1"),
      epic: EpicUndoAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_DECIDED, payload: { changeSetId: "cs-1", status: "undone", canUndo: false } }]
    });
  });

  it("offers Check again while another request still undoes it", () => {
    const message = "This change is still being undone. Check again in a moment.";
    mockedAPI.api.onPost(UNDO_URL).reply(409, { changeSetId: "cs-1", status: "undoing", errorMessage: message });

    return DefaultEpic({
      action: undoAssistantChangeSet("cs-1"),
      epic: EpicUndoAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message, status: "undoing" } }]
    });
  });

  it("keeps the change made but stops offering Undo when the server no longer has it", () => {
    const message = "This proposal of the onCourse Assistant has expired. Ask it again.";
    mockedAPI.api.onPost(UNDO_URL).reply(404, { errorMessage: message });

    return DefaultEpic({
      action: undoAssistantChangeSet("cs-1"),
      epic: EpicUndoAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message, canUndo: false } }]
    });
  });

  it("keeps Undo after a failed save, so that the user can try again", () => {
    const message = "Nothing was undone: the records couldn't be saved. Please try again, or change them back yourself in onCourse.";
    mockedAPI.api.onPost(UNDO_URL).reply(400, { errorMessage: message });

    return DefaultEpic({
      action: undoAssistantChangeSet("cs-1"),
      epic: EpicUndoAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message } }]
    });
  });

  it("shows a change undone in another tab as undone when Confirm is refused", () => {
    mockedAPI.api.onPost("/v1/assistant/changeSet/confirm").reply(409, {
      changeSetId: "cs-1", status: "undone", errorMessage: "This change was undone already.", canUndo: false
    });

    return DefaultEpic({
      action: confirmAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_DECIDED, payload: { changeSetId: "cs-1", status: "undone", canUndo: false } }]
    });
  });

  it("offers Undo when Check again finds the change applied and undoable", () => {
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, { changeSetId: "cs-1", status: "applied", canUndo: true });

    return DefaultEpic({
      action: checkAssistantChangeSet("cs-1"),
      epic: EpicCheckAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_DECIDED, payload: { changeSetId: "cs-1", status: "applied", canUndo: true } }]
    });
  });

  it("reloads whether the assistant is available when the server refuses it", () => {
    const message = "Your role doesn't allow changing class fees: it can't edit class budgets.";
    mockedAPI.api.onPost(UNDO_URL).reply(403, { errorMessage: message });

    return DefaultEpic({
      action: undoAssistantChangeSet("cs-1"),
      epic: EpicUndoAssistantChangeSet,
      store,
      processData: () => [
        { type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message } },
        { type: GET_USER_PREFERENCES, payload: [ASSISTANT_AVAILABLE_KEY] }
      ]
    });
  });
});
