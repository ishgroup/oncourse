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
  ASSISTANT_CHANGE_SET_DECIDED,
  ASSISTANT_CHANGE_SET_FAILED,
  cancelAssistantChangeSet,
  confirmAssistantChangeSet
} from '../../js/containers/assistant/actions';
import { EpicDecideAssistantChangeSet } from '../../js/containers/assistant/epics/EpicDecideAssistantChangeSet';
import { AssistantInitialState } from '../../js/containers/assistant/reducers';

const CONFIRM_URL = "/v1/assistant/changeSet/confirm";
const CANCEL_URL = "/v1/assistant/changeSet/cancel";

const store = () => ({ assistant: { ...AssistantInitialState } });

describe("Confirm or cancel a change the onCourse Assistant proposed epic", () => {
  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("confirms the change set", async () => {
    mockedAPI.api.onPost(CONFIRM_URL).reply(200, { changeSetId: "cs-1", status: "applied" });

    await DefaultEpic({
      action: confirmAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_DECIDED, payload: { changeSetId: "cs-1", status: "applied" } }]
    });

    expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual({ changeSetId: "cs-1" });
  });

  it("makes the card out of date when the server refuses it as stale", () => {
    const message = "Nothing was changed: some of these records changed since the proposal. Ask the onCourse Assistant again.";
    mockedAPI.api.onPost(CONFIRM_URL).reply(409, { changeSetId: "cs-1", status: "stale", errorMessage: message });

    return DefaultEpic({
      action: confirmAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message, status: "stale" } }]
    });
  });

  it("shows a change set confirmed in another tab as applied", () => {
    mockedAPI.api.onPost(CONFIRM_URL).reply(409, { changeSetId: "cs-1", status: "applied", errorMessage: "This change was made already." });

    return DefaultEpic({
      action: confirmAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_DECIDED, payload: { changeSetId: "cs-1", status: "applied" } }]
    });
  });

  it("shows a change set cancelled in another tab as cancelled", () => {
    mockedAPI.api.onPost(CONFIRM_URL).reply(409, { changeSetId: "cs-1", status: "cancelled", errorMessage: "This proposal was cancelled." });

    return DefaultEpic({
      action: confirmAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_DECIDED, payload: { changeSetId: "cs-1", status: "cancelled" } }]
    });
  });

  it("shows a change set being applied by another request", () => {
    mockedAPI.api.onPost(CANCEL_URL).reply(409, { changeSetId: "cs-1", status: "applying", errorMessage: "This change is being saved already." });

    return DefaultEpic({
      action: cancelAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{
        type: ASSISTANT_CHANGE_SET_FAILED,
        payload: { changeSetId: "cs-1", message: "This change is being saved already.", status: "applying" }
      }]
    });
  });

  it("takes a 409 without a status for stale", () => {
    mockedAPI.api.onPost(CONFIRM_URL).reply(409, { errorMessage: "Conflict" });

    return DefaultEpic({
      action: confirmAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message: "Conflict", status: "stale" } }]
    });
  });

  it("cancels the change set", () => {
    mockedAPI.api.onPost(CANCEL_URL).reply(200, { changeSetId: "cs-1", status: "cancelled" });

    return DefaultEpic({
      action: cancelAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_DECIDED, payload: { changeSetId: "cs-1", status: "cancelled" } }]
    });
  });

  it("shows an expired change set when the server no longer has it", () => {
    mockedAPI.api.onPost(CONFIRM_URL).reply(404, { errorMessage: "This proposal of the onCourse Assistant has expired. Ask it again." });

    return DefaultEpic({
      action: confirmAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [{
        type: ASSISTANT_CHANGE_SET_FAILED,
        payload: { changeSetId: "cs-1", message: "This proposal of the onCourse Assistant has expired. Ask it again.", status: "expired" }
      }]
    });
  });

  it("shows the refusal and reloads the availability when the server refuses it", () => {
    mockedAPI.api.onPost(CONFIRM_URL).reply(403, { errorMessage: "Your role doesn't allow changing class fees" });

    return DefaultEpic({
      action: confirmAssistantChangeSet("cs-1"),
      epic: EpicDecideAssistantChangeSet,
      store,
      processData: () => [
        { type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message: "Your role doesn't allow changing class fees" } },
        { type: GET_USER_PREFERENCES, payload: [ASSISTANT_AVAILABLE_KEY] }
      ]
    });
  });
});
