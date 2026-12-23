/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import {
  fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import * as React from 'react';
import { AssistantApiMock } from '../../dev/mock/api/assistant/AssistantApiMock';
import { navigate } from '../../js/constants/Navigation';
import TestStore from '../../js/constants/Store';
import AssistantFilterCard from '../../js/containers/assistant/components/AssistantFilterCard';
import { filteredListRoute } from '../../js/containers/assistant/utils/filters';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { mockedAPI, TestEntry } from '../TestEntry';

// the route a filter opens is checked, not shown
jest.mock('../../js/constants/Navigation', () => ({
  ...jest.requireActual('../../js/constants/Navigation'),
  navigate: jest.fn()
}));

const COUNT_URL = "/v1/list/count";

const SEARCH = "startDateTime next month and room.site.name is 'Sydney' and enrolmentCount < 5";

const filterCard: AssistantCard = {
  type: "filter",
  title: "Classes",
  route: "/class",
  entity: "CourseClass",
  search: SEARCH,
  count: 3,
  explanation: "Classes at Sydney starting next month with fewer than 5 enrolments",
  prefilledFields: []
};

const renderCard = (card: AssistantCard = filterCard) => {
  render(
    <TestEntry>
      <AssistantFilterCard card={card} cardKey="message-1-filter-0" />
    </TestEntry>
  );
  return screen.queryByRole("region", { name: card.title });
};

const searchInput = (card: HTMLElement) => within(card).getByRole("textbox", { name: "AQL search" });

const applyButton = (card: HTMLElement) => within(card).getByRole("button", { name: "Apply to list" });

// anything sent to the server but the count of a search would save something
const changingRequests = () => [
  ...mockedAPI.api.history.post,
  ...mockedAPI.api.history.put,
  ...mockedAPI.api.history.patch,
  ...mockedAPI.api.history.delete
];

describe("Filter card of the onCourse Assistant", () => {
  let push: jest.Mock;

  beforeEach(() => {
    // the filter checks live in the shared test store, start each test without them
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    mockedAPI.api.resetHistory();
    push = (navigate as jest.Mock).mockImplementation(() => undefined);
  });

  afterEach(() => {
    push.mockReset();
    AssistantApiMock.apply(mockedAPI);
  });

  it("shows the search with its explanation and count", () => {
    const card = renderCard();

    expect(card).toHaveTextContent("FILTER");
    expect(within(card).getByRole("heading", { name: "Classes" })).toBeInTheDocument();
    expect(card).toHaveTextContent(filterCard.explanation);
    expect(card).toHaveTextContent("Matches 3 records");
    expect(searchInput(card)).toHaveValue(SEARCH);
    expect(card).toHaveTextContent("Opens the list with this search. Nothing is saved.");
    // not edited yet
    expect(card).not.toHaveTextContent("Edited");
  });

  it("isn't shown without a search or a list route", () => {
    expect(renderCard({ ...filterCard, search: " " })).toBeNull();
    expect(renderCard({ ...filterCard, title: "Elsewhere", route: "https://example.com" })).toBeNull();
  });

  it("applies the validated search to the list without saving anything", () => {
    const card = renderCard();

    fireEvent.click(applyButton(card));

    expect(push).toHaveBeenCalledWith(filteredListRoute("/class", SEARCH));
    expect(push.mock.calls[0][0]).toMatch(/^\/class\?search=startDateTime%20next%20month/);
    // the search the server validated isn't checked again, and nothing is saved
    expect(mockedAPI.api.history.get.filter(request => request.url === COUNT_URL)).toHaveLength(0);
    expect(changingRequests()).toHaveLength(0);
  });

  it("checks an edited search again before applying it", async () => {
    mockedAPI.api.onGet(COUNT_URL).reply(200, { valid: true, count: 7, errors: [] });
    const card = renderCard();
    const edited = "startDateTime next month and room.site.name is 'Sydney'";

    fireEvent.change(searchInput(card), { target: { value: edited } });
    expect(card).toHaveTextContent("Edited: the search is checked again before it's applied");
    fireEvent.click(applyButton(card));

    await waitFor(() => expect(push).toHaveBeenCalledWith(filteredListRoute("/class", edited)));
    const counts = mockedAPI.api.history.get.filter(request => request.url === COUNT_URL);
    expect(counts).toHaveLength(1);
    expect(counts[0].params).toMatchObject({ entity: "CourseClass", search: edited });
    expect(changingRequests()).toHaveLength(0);
  });

  it("doesn't apply an edited search that isn't valid, and shows why", async () => {
    mockedAPI.api.onGet(COUNT_URL).reply(200, {
      valid: false,
      errors: [{ message: "Can't resolve component 'spaceship' of path 'spaceship'", line: 1, position: 0 }]
    });
    const card = renderCard();

    fireEvent.change(searchInput(card), { target: { value: "spaceship is 'big'" } });
    fireEvent.click(applyButton(card));

    const alert = await within(card).findByRole("alert");
    expect(alert).toHaveTextContent("This search isn't valid, so it wasn't applied:");
    expect(alert).toHaveTextContent("Can't resolve component 'spaceship' of path 'spaceship' (1:0)");
    expect(searchInput(card)).toHaveAttribute("aria-invalid", "true");
    expect(push).not.toHaveBeenCalled();
    expect(changingRequests()).toHaveLength(0);
  });

  it("shows the errors only while the card holds the search that was checked", async () => {
    mockedAPI.api.onGet(COUNT_URL).reply(200, {
      valid: false,
      errors: [{ message: "Can't resolve component 'spaceship' of path 'spaceship'", line: 1, position: 0 }]
    });
    const card = renderCard();

    fireEvent.change(searchInput(card), { target: { value: "spaceship is 'big'" } });
    fireEvent.click(applyButton(card));
    await within(card).findByRole("alert");

    // the errors were of the text before: the corrected search isn't marked invalid
    fireEvent.change(searchInput(card), { target: { value: "seatedCapacity > 20" } });
    expect(within(card).queryByRole("alert")).not.toBeInTheDocument();
    expect(searchInput(card)).toHaveAttribute("aria-invalid", "false");
    expect(applyButton(card)).toBeEnabled();

    // back to the checked text, its errors show again
    fireEvent.change(searchInput(card), { target: { value: "spaceship is 'big'" } });
    expect(within(card).getByRole("alert")).toHaveTextContent("Can't resolve component 'spaceship'");
  });

  it("keeps the errors of one card when another card is checked", async () => {
    mockedAPI.api.onGet(COUNT_URL).reply(200, {
      valid: false,
      errors: [{ message: "Can't resolve component 'spaceship' of path 'spaceship'" }]
    });
    render(
      <TestEntry>
        <AssistantFilterCard card={filterCard} cardKey="message-1-filter-0" />
        <AssistantFilterCard card={{ ...filterCard, title: "Rooms", route: "/room", entity: "Room" }} cardKey="message-2-filter-0" />
      </TestEntry>
    );
    const classes = screen.getByRole("region", { name: "Classes" });
    const rooms = screen.getByRole("region", { name: "Rooms" });

    fireEvent.change(searchInput(classes), { target: { value: "spaceship is 'big'" } });
    fireEvent.click(applyButton(classes));
    await within(classes).findByRole("alert");

    fireEvent.change(searchInput(rooms), { target: { value: "spaceship is 'small'" } });
    fireEvent.click(applyButton(rooms));
    await within(rooms).findByRole("alert");

    expect(within(classes).getByRole("alert")).toHaveTextContent("Can't resolve component 'spaceship'");
    expect(push).not.toHaveBeenCalled();
  });

  it("counts a single record", () => {
    const card = renderCard({ ...filterCard, count: 1 });

    expect(card).toHaveTextContent("Matches 1 record");
    expect(card).not.toHaveTextContent("Matches 1 records");
  });

  it("can't apply an empty search", () => {
    const card = renderCard();

    fireEvent.change(searchInput(card), { target: { value: "  " } });

    expect(applyButton(card)).toBeDisabled();
  });
});
