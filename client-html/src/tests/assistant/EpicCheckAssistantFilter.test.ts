/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// the test store first: the epic and the store import each other
import { DefaultEpic } from '../common/Default.Epic';
import { mockedAPI } from '../TestEntry';
import { AssistantApiMock } from '../../dev/mock/api/assistant/AssistantApiMock';
import history from '../../js/constants/History';
import {
  CHECK_ASSISTANT_FILTER_FULFILLED,
  checkAssistantFilter
} from '../../js/containers/assistant/actions';
import { EpicCheckAssistantFilter } from '../../js/containers/assistant/epics/EpicCheckAssistantFilter';
import { AssistantInitialState } from '../../js/containers/assistant/reducers';
import { filteredListRoute } from '../../js/containers/assistant/utils/filters';

const COUNT_URL = "/v1/list/count";

const SEARCH = "seatedCapacity > 20";

describe("Check an edited filter search of the onCourse Assistant epic", () => {
  let push: jest.SpyInstance;

  beforeEach(() => {
    mockedAPI.api.resetHistory();
    push = jest.spyOn(history, "push").mockImplementation(() => undefined);
  });

  afterEach(() => {
    push.mockRestore();
    AssistantApiMock.apply(mockedAPI);
  });

  it("applies a valid search to the list", async () => {
    mockedAPI.api.onGet(COUNT_URL).reply(200, { valid: true, count: 3, errors: [] });

    await DefaultEpic({
      action: checkAssistantFilter("card-1", "Room", "/room", SEARCH),
      epic: EpicCheckAssistantFilter,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [{ type: CHECK_ASSISTANT_FILTER_FULFILLED, payload: { key: "card-1", errors: [] } }]
    });

    expect(mockedAPI.api.history.get.at(-1).params).toMatchObject({ entity: "Room", search: SEARCH });
    expect(push).toHaveBeenCalledWith(filteredListRoute("/room", SEARCH));
    expect(mockedAPI.api.history.post).toHaveLength(0);
  });

  it("never applies an invalid search", async () => {
    const errors = [{ message: "Unexpected end of the search", line: 1, position: 16 }];
    mockedAPI.api.onGet(COUNT_URL).reply(200, { valid: false, errors });

    await DefaultEpic({
      action: checkAssistantFilter("card-1", "Room", "/room", "seatedCapacity >"),
      epic: EpicCheckAssistantFilter,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [{ type: CHECK_ASSISTANT_FILTER_FULFILLED, payload: { key: "card-1", errors } }]
    });

    expect(push).not.toHaveBeenCalled();
  });

  it("doesn't apply the search when it can't be checked", async () => {
    mockedAPI.api.onGet(COUNT_URL).reply(403, { errorMessage: "Sorry, you have no permissions to view this entity." });

    await DefaultEpic({
      action: checkAssistantFilter("card-1", "Enrolment", "/enrolment", "status is SUCCESS"),
      epic: EpicCheckAssistantFilter,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [{
        type: CHECK_ASSISTANT_FILTER_FULFILLED,
        payload: { key: "card-1", errors: [{ message: "Sorry, you have no permissions to view this entity." }] }
      }]
    });

    expect(push).not.toHaveBeenCalled();
  });
});
