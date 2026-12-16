/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// the test store first: the epic and the store import each other
import { DefaultEpic } from '../common/Default.Epic';
import { mockedAPI } from '../TestEntry';
import { lastValueFrom, of } from 'rxjs';
import { toArray } from 'rxjs/operators';
import { AssistantApiMock } from '../../dev/mock/api/assistant/AssistantApiMock';
import { navigate } from '../../js/constants/Navigation';
import {
  CHECK_ASSISTANT_FILTER_FULFILLED,
  checkAssistantFilter
} from '../../js/containers/assistant/actions';
import { EpicCheckAssistantFilter } from '../../js/containers/assistant/epics/EpicCheckAssistantFilter';
import { AssistantInitialState } from '../../js/containers/assistant/reducers';

// the route a filter opens is checked, not shown
jest.mock('../../js/constants/Navigation', () => ({
  ...jest.requireActual('../../js/constants/Navigation'),
  navigate: jest.fn()
}));

const COUNT_URL = "/v1/list/count";

const SEARCH = "seatedCapacity > 20";

describe("Check an edited filter search of the onCourse Assistant epic", () => {
  let push: jest.Mock;

  beforeEach(() => {
    mockedAPI.api.resetHistory();
    push = (navigate as jest.Mock).mockImplementation(() => undefined);
  });

  afterEach(() => {
    push.mockReset();
    AssistantApiMock.apply(mockedAPI);
  });

  it("reports a valid search, and leaves opening the list to EpicOpenAssistantFilter", async () => {
    mockedAPI.api.onGet(COUNT_URL).reply(200, { valid: true, count: 3, errors: [] });
    const action = checkAssistantFilter("card-1", "Room", "/room", SEARCH);

    await DefaultEpic({
      action,
      epic: EpicCheckAssistantFilter,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [{
        type: CHECK_ASSISTANT_FILTER_FULFILLED,
        payload: {
          id: action.payload.id, key: "card-1", search: SEARCH, errors: []
        }
      }]
    });

    expect(mockedAPI.api.history.get.at(-1).params).toMatchObject({ entity: "Room", search: SEARCH });
    expect(push).not.toHaveBeenCalled();
    expect(mockedAPI.api.history.post).toHaveLength(0);
  });

  it("reports the errors of an invalid search", async () => {
    const errors = [{ message: "Unexpected end of the search", line: 1, position: 16 }];
    mockedAPI.api.onGet(COUNT_URL).reply(200, { valid: false, errors });
    const action = checkAssistantFilter("card-1", "Room", "/room", "seatedCapacity >");

    await DefaultEpic({
      action,
      epic: EpicCheckAssistantFilter,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [{
        type: CHECK_ASSISTANT_FILTER_FULFILLED,
        payload: {
          id: action.payload.id, key: "card-1", search: "seatedCapacity >", errors
        }
      }]
    });

    expect(push).not.toHaveBeenCalled();
  });

  it("reports why the search couldn't be checked", async () => {
    mockedAPI.api.onGet(COUNT_URL).reply(403, { errorMessage: "Sorry, you have no permissions to view this entity." });
    const action = checkAssistantFilter("card-1", "Enrolment", "/enrolment", "status is SUCCESS");

    await DefaultEpic({
      action,
      epic: EpicCheckAssistantFilter,
      store: () => ({ assistant: { ...AssistantInitialState } }),
      processData: () => [{
        type: CHECK_ASSISTANT_FILTER_FULFILLED,
        payload: {
          id: action.payload.id,
          key: "card-1",
          search: "status is SUCCESS",
          errors: [{ message: "Sorry, you have no permissions to view this entity." }]
        }
      }]
    });

    expect(push).not.toHaveBeenCalled();
  });

  it("checks each card on its own: checking another card doesn't cancel the first", async () => {
    mockedAPI.api.onGet(COUNT_URL).reply(200, { valid: true, count: 3, errors: [] });

    const output = await lastValueFrom(EpicCheckAssistantFilter(
      of(
        checkAssistantFilter("card-1", "Room", "/room", SEARCH),
        checkAssistantFilter("card-2", "Site", "/site", "isShownOnWeb is true")
      ),
      null,
      {}
    ).pipe(toArray()));

    expect(output.filter(action => action.type === CHECK_ASSISTANT_FILTER_FULFILLED).map(action => action.payload.key).sort())
      .toEqual(["card-1", "card-2"]);
  });
});
