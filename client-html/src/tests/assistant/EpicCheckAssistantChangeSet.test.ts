/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// the test store first: the epic and the store import each other
import { DefaultEpic } from '../common/Default.Epic';
import { mockedAPI } from '../TestEntry';
import { AssistantApiMock, MOCK_CHANGE_SET_STATUS_URL } from '../../dev/mock/api/assistant/AssistantApiMock';
import {
  ASSISTANT_CHANGE_SET_DECIDED,
  ASSISTANT_CHANGE_SET_FAILED,
  checkAssistantChangeSet
} from '../../js/containers/assistant/actions';
import { EpicCheckAssistantChangeSet } from '../../js/containers/assistant/epics/EpicCheckAssistantChangeSet';
import { AssistantInitialState } from '../../js/containers/assistant/reducers';
import AssistantService from '../../js/containers/assistant/services/AssistantService';

const STATUS_URL = "/v1/assistant/changeSet/cs-1";

const store = () => ({ assistant: { ...AssistantInitialState } });

const decided = (status: string) => [{ type: ASSISTANT_CHANGE_SET_DECIDED, payload: { changeSetId: "cs-1", status } }];

describe("Check again on a change the onCourse Assistant proposed epic", () => {
  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("only reads the status, never confirms", async () => {
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, { changeSetId: "cs-1", status: "applied" });

    await DefaultEpic({
      action: checkAssistantChangeSet("cs-1"),
      epic: EpicCheckAssistantChangeSet,
      store,
      processData: () => decided("applied")
    });

    expect(mockedAPI.api.history.get.map(request => request.url)).toEqual([STATUS_URL]);
    expect(mockedAPI.api.history.post).toHaveLength(0);
  });

  it("asks the server's route with the change set's id, through the generated API", async () => {
    const id = "0b9c2a7e-1d4f-4c1a-9e2b-3f5d6a7b8c9d";
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, { changeSetId: id, status: "proposed" });

    const result = await AssistantService.getChangeSet(id);

    expect(result).toEqual({ changeSetId: id, status: "proposed" });
    expect(mockedAPI.api.history.get.map(request => request.url)).toEqual([`/v1/assistant/changeSet/${id}`]);
  });

  it("offers Confirm again when the other request failed before saving", () => {
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, { changeSetId: "cs-1", status: "proposed" });

    return DefaultEpic({
      action: checkAssistantChangeSet("cs-1"),
      epic: EpicCheckAssistantChangeSet,
      store,
      processData: () => decided("proposed")
    });
  });

  it("shows a cancelled change set", () => {
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, { changeSetId: "cs-1", status: "cancelled", errorMessage: "This proposal was cancelled." });

    return DefaultEpic({
      action: checkAssistantChangeSet("cs-1"),
      epic: EpicCheckAssistantChangeSet,
      store,
      processData: () => decided("cancelled")
    });
  });

  it("shows a stale change set with the server's message", () => {
    const message = "Nothing was changed: some of these records changed since the proposal. Ask the onCourse Assistant again.";
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, { changeSetId: "cs-1", status: "stale", errorMessage: message });

    return DefaultEpic({
      action: checkAssistantChangeSet("cs-1"),
      epic: EpicCheckAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message, status: "stale" } }]
    });
  });

  it("keeps Check again while it is still being applied", () => {
    const message = "This change is still being saved. Check again in a moment.";
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, { changeSetId: "cs-1", status: "applying", errorMessage: message });

    return DefaultEpic({
      action: checkAssistantChangeSet("cs-1"),
      epic: EpicCheckAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message, status: "applying" } }]
    });
  });

  it("shows an expired change set when the server no longer has it", () => {
    const message = "This proposal of the onCourse Assistant has expired. Ask it again.";
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(404, { errorMessage: message });

    return DefaultEpic({
      action: checkAssistantChangeSet("cs-1"),
      epic: EpicCheckAssistantChangeSet,
      store,
      processData: () => [{ type: ASSISTANT_CHANGE_SET_FAILED, payload: { changeSetId: "cs-1", message, status: "expired" } }]
    });
  });
});
