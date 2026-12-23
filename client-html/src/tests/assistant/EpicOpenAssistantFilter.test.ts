/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { lastValueFrom, of, Subject } from 'rxjs';
import { toArray } from 'rxjs/operators';
import { StateObservable } from 'redux-observable';
import { navigate } from '../../js/constants/Navigation';
import {
  cancelAssistantFilterCheck,
  checkAssistantFilter,
  checkAssistantFilterFulfilled,
  restartAssistantConversationFulfilled
} from '../../js/containers/assistant/actions';
import { EpicOpenAssistantFilter } from '../../js/containers/assistant/epics/EpicOpenAssistantFilter';
import { AssistantState } from '../../js/containers/assistant/model';
import { AssistantInitialState, assistantReducer } from '../../js/containers/assistant/reducers';
import { filteredListRoute } from '../../js/containers/assistant/utils/filters';

// the route a filter opens is checked, not shown
jest.mock('../../js/constants/Navigation', () => ({
  ...jest.requireActual('../../js/constants/Navigation'),
  navigate: jest.fn()
}));

const SEARCH = "seatedCapacity > 20";

/**
 * Runs the epic on the result as the app does: the reducer takes the actions first, the epic then reads the state.
 */
const openOnResult = (before: any[], result: any) => {
  const state = [...before, result].reduce((current: AssistantState, action) => assistantReducer(current, action), AssistantInitialState);
  return lastValueFrom(EpicOpenAssistantFilter(
    of(result),
    new StateObservable(new Subject(), { assistant: state } as any),
    {}
  ).pipe(toArray()));
};

describe("Open the list with a checked filter search of the onCourse Assistant epic", () => {
  let push: jest.Mock;

  beforeEach(() => {
    push = (navigate as jest.Mock).mockImplementation(() => undefined);
  });

  afterEach(() => {
    push.mockReset();
  });

  it("opens the list with the card's current valid search", async () => {
    const check = checkAssistantFilter("card-1", "Room", "/room", SEARCH);

    const output = await openOnResult([check], checkAssistantFilterFulfilled(check.payload.id, "card-1", SEARCH, []));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith(filteredListRoute("/room", SEARCH));
    // it only navigates, the result is the check epic's
    expect(output).toEqual([]);
  });

  it("doesn't open the list for an invalid search", async () => {
    const check = checkAssistantFilter("card-1", "Room", "/room", "seatedCapacity >");

    await openOnResult([check], checkAssistantFilterFulfilled(check.payload.id, "card-1", "seatedCapacity >", [{ message: "Unexpected end" }]));

    expect(push).not.toHaveBeenCalled();
  });

  it("doesn't open the list when the conversation was restarted before the result came", async () => {
    const check = checkAssistantFilter("card-1", "Room", "/room", SEARCH);

    await openOnResult([check, restartAssistantConversationFulfilled()], checkAssistantFilterFulfilled(check.payload.id, "card-1", SEARCH, []));

    expect(push).not.toHaveBeenCalled();
  });

  it("doesn't open the list when the card was checked again with another search before the result came", async () => {
    const check = checkAssistantFilter("card-1", "Room", "/room", SEARCH);
    const again = checkAssistantFilter("card-1", "Room", "/room", "seatedCapacity > 30");

    await openOnResult([check, again], checkAssistantFilterFulfilled(check.payload.id, "card-1", SEARCH, []));

    expect(push).not.toHaveBeenCalled();
  });

  it("doesn't open the list when the user changed the search while it was checked", async () => {
    const check = checkAssistantFilter("card-1", "Room", "/room", SEARCH);

    await openOnResult([check, cancelAssistantFilterCheck("card-1")], checkAssistantFilterFulfilled(check.payload.id, "card-1", SEARCH, []));

    expect(push).not.toHaveBeenCalled();
  });

  it("keeps working when the list can't be opened", async () => {
    push.mockImplementation(() => {
      throw new Error("navigation blocked");
    });
    const error = jest.spyOn(console, "error").mockImplementation(() => undefined);
    const check = checkAssistantFilter("card-1", "Room", "/room", SEARCH);

    await expect(openOnResult([check], checkAssistantFilterFulfilled(check.payload.id, "card-1", SEARCH, []))).resolves.toEqual([]);

    expect(push).toHaveBeenCalledTimes(1);
    expect(error).toHaveBeenCalled();
    error.mockRestore();
  });
});
