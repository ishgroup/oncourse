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
  MOCK_SCHEDULE_REPLY,
  mockSchedule
} from '../../dev/mock/api/assistant/AssistantApiMock';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import { getLocation } from '../../js/constants/Navigation';
import TestStore from '../../js/constants/Store';
import AssistantLauncher from '../../js/containers/assistant/components/AssistantLauncher';
import AssistantScheduleCard from '../../js/containers/assistant/components/AssistantScheduleCard';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { mockedAPI, TestEntry } from '../TestEntry';

const availableState = {
  userPreferences: { [ASSISTANT_AVAILABLE_KEY]: "true" },
  systemUser: { firstName: "Ann" }
};

const TITLE = "Proposed schedule: HLTAID011 Provide First Aid";

const askForSchedule = async () => {
  render(
    <TestEntry state={availableState}>
      <AssistantLauncher />
    </TestEntry>
  );
  fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
  const panel = screen.getByRole("dialog", { name: /onCourse Assistant/ });
  const input = screen.getByRole("textbox", { name: "Message to the onCourse Assistant" });
  fireEvent.change(input, {
    target: { value: "Schedule HLTAID011 in Sydney, Room 2, 9:00am-4:30pm, 4 Saturdays from 5 Dec, 12 places" }
  });
  fireEvent.keyDown(input, { key: "Enter" });
  await waitFor(() => expect(within(panel).getByText(MOCK_SCHEDULE_REPLY)).toBeInTheDocument());
  return panel;
};

describe("Schedule card of the onCourse Assistant", () => {
  beforeEach(() => {
    // the conversation lives in the shared test store, start each test without it
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    sessionStorage.clear();
    mockedAPI.api.resetHistory();
    window.history.pushState({}, "", "/class");
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("shows the sessions, places and site, and each change in a warning (M-07, M-10)", async () => {
    const panel = await askForSchedule();

    const card = within(panel).getByRole("region", { name: TITLE });
    expect(card).toHaveTextContent("PROPOSED SCHEDULE");
    expect(card).toHaveTextContent("4 sessions · 12 places · Sydney campus");
    const sessions = within(card).getByRole("list", { name: "Proposed sessions" });
    expect(within(sessions).getAllByRole("listitem").map(item => item.textContent)).toEqual([
      "1. Sat 5 Dec 2026 09:00–16:30 · Room 2 · Jaya Patel",
      "2. Sat 12 Dec 2026 09:00–16:30 · Room 2 · Jaya Patel",
      "3. Sat 19 Dec 2026 09:00–16:30 · Room 3 · Minh Nguyen",
      "4. Sat 9 Jan 2027 09:00–16:30 · Room 2 · Jaya Patel"
    ]);

    const warning = within(card).getByRole("note");
    expect(within(warning).getByRole("heading", { level: 4 })).toHaveTextContent("Changed to avoid clashes");
    expect(warning).toHaveTextContent("Sat 19 Dec: Room 2 is booked by HLTAID011-03 (09:00–12:00) → Room 3");
    expect(warning).toHaveTextContent("Sat 26 Dec is a public holiday (Boxing Day, NSW) → session 4 moved to Sat 9 Jan");
    expect(card).toHaveTextContent("Nothing is saved: create the class yourself in onCourse.");
    // nothing to confirm or create yet
    expect(within(card).queryByRole("button", { name: /Confirm|Create/ })).not.toBeInTheDocument();
  });

  it("shows the conflicts found with Show conflicts, with links to their classes (M-08)", async () => {
    const panel = await askForSchedule();
    const card = within(panel).getByRole("region", { name: TITLE });

    expect(within(card).queryByRole("list", { name: "Conflicts found" })).not.toBeInTheDocument();
    const show = within(card).getByRole("button", { name: "Show conflicts" });
    expect(show).toHaveAttribute("aria-expanded", "false");
    fireEvent.click(show);

    const conflicts = within(card).getByRole("list", { name: "Conflicts found" });
    expect(within(card).getByRole("button", { name: "Hide conflicts" })).toHaveAttribute("aria-expanded", "true");
    expect(conflicts).toHaveTextContent("Sat 19 Dec Room booked: Room 2HLTAID011-03 09:00–12:00 · Room 2");
    expect(conflicts).toHaveTextContent("Sat 19 Dec Tutor rostered: Jaya Patel");
    expect(conflicts).toHaveTextContent("Sat 26 Dec Holiday: Boxing Day (NSW public holiday)");
    // a day passed over for the moved session is listed too
    expect(conflicts).toHaveTextContent("Sat 2 Jan Holiday: Summer closedown");

    fireEvent.click(within(conflicts).getByRole("link", { name: "Open class BSBWHS-01" }));
    expect(getLocation().pathname).toBe("/class/2");
    expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBe(panel);
  });
});

describe("Schedule card on its own", () => {
  const renderCard = (card: React.ComponentProps<typeof AssistantScheduleCard>["card"]) => render(
    <TestEntry>
      <AssistantScheduleCard card={card} />
    </TestEntry>
  );

  it("marks the sessions with a clash left", () => {
    const card = mockSchedule();
    renderCard({
      ...card,
      schedule: {
        ...card.schedule,
        sessions: card.schedule.sessions.map(session => (session.sessionNumber === 3
          ? {
            ...session, roomId: 2, roomName: "Room 2", unresolved: true
          }
          : session)),
        changes: ["Sat 19 Dec: Room 2 is booked by HLTAID011-03 (09:00–12:00) and no other room at Sydney campus that seats 12 is free: kept, resolve it before creating the class"],
        unresolvedCount: 1
      }
    });

    const region = screen.getByRole("region");
    expect(region).toHaveTextContent("3. Sat 19 Dec 2026 09:00–16:30 · Room 2 · Minh Nguyen · clash left");
    expect(within(region).getByRole("heading", { level: 4 })).toHaveTextContent("Changes, and 1 session with a clash left");
  });

  it("shows a schedule without changes, room or tutor, and without a warning", () => {
    const card = mockSchedule();
    renderCard({
      ...card,
      schedule: {
        ...card.schedule,
        places: undefined,
        siteName: undefined,
        sessions: [{
          sessionNumber: 1, date: "2026-12-05", start: "09:00", end: "16:30", changed: false, unresolved: false
        }],
        changes: [],
        conflicts: [],
        conflictCount: 0
      }
    });

    const region = screen.getByRole("region");
    expect(region).toHaveTextContent("1 session");
    expect(region).toHaveTextContent("1. Sat 5 Dec 2026 09:00–16:30 · no room · no tutor");
    expect(within(region).queryByRole("note")).not.toBeInTheDocument();
    expect(within(region).queryByRole("button")).not.toBeInTheDocument();
  });

  it("shows nothing for another card", () => {
    renderCard({ type: "link", title: "Open class", route: "/class/1" });

    expect(screen.queryByRole("region")).not.toBeInTheDocument();
  });
});
