/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import * as React from 'react';
import {
  AssistantApiMock,
  MOCK_CONFLICTS_REPLY,
  mockDecemberConflicts
} from '../../dev/mock/api/assistant/AssistantApiMock';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import { getLocation } from '../../js/constants/Navigation';
import TestStore from '../../js/constants/Store';
import AssistantConflictsCard from '../../js/containers/assistant/components/AssistantConflictsCard';
import AssistantLauncher from '../../js/containers/assistant/components/AssistantLauncher';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { mockedAPI, TestEntry } from '../TestEntry';

const availableState = {
  userPreferences: { [ASSISTANT_AVAILABLE_KEY]: "true" },
  systemUser: { firstName: "Ann" }
};

const openPanel = () => {
  render(
    <TestEntry state={availableState}>
      <AssistantLauncher />
    </TestEntry>
  );
  fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
  return screen.getByRole("dialog", { name: /onCourse Assistant/ });
};

const askForConflicts = async () => {
  const panel = openPanel();
  const input = screen.getByRole("textbox", { name: "Message to the onCourse Assistant" });
  fireEvent.change(input, { target: { value: "Check conflicts for all December classes" } });
  fireEvent.keyDown(input, { key: "Enter" });
  await waitFor(() => expect(within(panel).getByText(MOCK_CONFLICTS_REPLY)).toBeInTheDocument());
  return panel;
};

describe("Conflicts card of the onCourse Assistant", () => {
  beforeEach(() => {
    // the conversation lives in the shared test store, start each test without it
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    sessionStorage.clear();
    mockedAPI.api.resetHistory();
    // the router of the test starts on the location of the window
    window.history.pushState({}, "", "/class");
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("shows the count, the date range and the conflicts by kind under the reply", async () => {
    const panel = await askForConflicts();

    const card = within(panel).getByRole("region", { name: "Conflicts in December 2026" });
    expect(card).toHaveTextContent("CONFLICTS");
    expect(card).toHaveTextContent("3 conflicts · 1 Dec 2026 – 31 Dec 2026");
    expect(within(card).getAllByRole("heading", { level: 4 }).map(heading => heading.textContent)).toEqual([
      "Room double-booked (1)",
      "Tutor rostered twice (1)",
      "Session on a college holiday (1)"
    ]);
    expect(card).toHaveTextContent("Wed 2 Dec Room S1");
    expect(card).toHaveTextContent("Wed 2 Dec John Smith");
    expect(card).toHaveTextContent("Fri 25 Dec Christmas Day");
    expect(card).toHaveTextContent("BSBWHS-01 09:00–12:00 · Room S2");
    // the card isn't an in-link
    expect(within(panel).queryByRole("group", { name: "Links from the onCourse Assistant" })).not.toBeInTheDocument();
    expect(within(panel).queryByText("IN-LINK")).not.toBeInTheDocument();
  });

  it("opens the classes of a conflict in the app, and the panel stays open", async () => {
    const panel = await askForConflicts();
    const card = within(panel).getByRole("region", { name: "Conflicts in December 2026" });

    const links = within(card).getAllByRole("link", { name: /^Open class / });
    expect(links.map(link => link.getAttribute("href"))).toEqual(["/class/1", "/class/2", "/class/1", "/class/3", "/class/2"]);

    fireEvent.click(within(card).getAllByRole("link", { name: "Open class BSBWHS-01" })[0]);

    // the router navigated, without a reload
    expect(getLocation().pathname).toBe("/class/2");
    expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBe(panel);
    expect(within(panel).getByText(MOCK_CONFLICTS_REPLY)).toBeInTheDocument();
    expect(TestStore.getState().assistant.open).toBe(true);
    // a class link prefills nothing
    expect(TestStore.getState().assistant.prefill).toBeNull();
  });
});

describe("Conflicts card on its own", () => {
  const renderCard = (props: React.ComponentProps<typeof AssistantConflictsCard>) => render(
    <TestEntry>
      <AssistantConflictsCard {...props} />
    </TestEntry>
  );

  it("says no conflicts were found in an empty range", () => {
    renderCard({
      card: {
        ...mockDecemberConflicts(), conflictCount: 0, conflicts: [], siteName: "Perth campus"
      }
    });

    const card = screen.getByRole("region", { name: "Conflicts in December 2026" });
    expect(card).toHaveTextContent("0 conflicts · 1 Dec 2026 – 31 Dec 2026 · sessions at Perth campus");
    expect(within(card).getByRole("note")).toHaveTextContent("No conflicts were found in this date range.");
    expect(within(card).queryByRole("heading", { level: 4 })).not.toBeInTheDocument();
    expect(within(card).queryByRole("link")).not.toBeInTheDocument();
  });

  it("tells when only the first conflicts are listed", () => {
    renderCard({ card: { ...mockDecemberConflicts(), conflictCount: 140 } });

    const card = screen.getByRole("region", { name: "Conflicts in December 2026" });
    expect(card).toHaveTextContent("140 conflicts");
    expect(within(card).getByRole("note")).toHaveTextContent("Showing the first 3 conflicts.");
  });

  it("says one conflict, of one day", () => {
    const december = mockDecemberConflicts();
    renderCard({
      card: {
        ...december, conflictCount: 1, fromDate: "2026-12-25", toDate: "2026-12-25", conflicts: [december.conflicts[2]]
      }
    });

    expect(screen.getByRole("region")).toHaveTextContent("1 conflict · 25 Dec 2026");
  });

  it("shows a tutor clash without the tutor's name when the user can't view contacts", () => {
    const december = mockDecemberConflicts();
    renderCard({
      card: {
        ...december, conflictCount: 1, conflicts: [{ ...december.conflicts[1], name: undefined }]
      }
    });

    const card = screen.getByRole("region");
    expect(card).toHaveTextContent("Wed 2 Dec Tutor not named: your role can't view contacts");
    expect(card).not.toHaveTextContent("John Smith");
    expect(within(card).getAllByRole("link", { name: /^Open class / }).map(link => link.getAttribute("href")))
      .toEqual(["/class/1", "/class/3"]);
  });

  it("links only to routes inside the app", () => {
    const december = mockDecemberConflicts();
    const holiday = december.conflicts[2];
    renderCard({
      card: {
        ...december,
        conflictCount: 1,
        conflicts: [{ ...holiday, sessions: [{ ...holiday.sessions[0], route: "https://example.com/class/2" }] }]
      }
    });

    expect(screen.getByRole("region")).toHaveTextContent("BSBWHS-01");
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("shows nothing for another card", () => {
    renderCard({ card: { type: "link", title: "Open class", route: "/class/1" } });

    expect(screen.queryByRole("region")).not.toBeInTheDocument();
  });
});
