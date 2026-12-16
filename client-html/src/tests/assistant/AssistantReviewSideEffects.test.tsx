/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen, within } from '@testing-library/react';
import * as React from 'react';
import { mockFeeReview } from '../../dev/mock/api/assistant/AssistantApiMock';
import AssistantReviewCard from '../../js/containers/assistant/components/AssistantReviewCard';
import { TestEntry } from '../TestEntry';

const TITLE = "Change the fee of ATT1-123 Basic computer skills to 250.00";
const HEADING = "What else happens when you confirm (can't be undone)";

const NOTIFICATION = "Automation \"Fee change notice\" runs when the class is saved and sends messages: "
  + "it may notify up to 11 enrolled students.";
const WEBSITE = "The website lists this class: it will show the new fee.";

const handlers = () => ({
  onConfirm: jest.fn(),
  onCheckAgain: jest.fn(),
  onEdit: jest.fn(),
  onShowMeHow: jest.fn(),
  onCancel: jest.fn()
});

const renderCard = (sideEffects: string[], extra = {}) => render(
  <TestEntry>
    <AssistantReviewCard card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), sideEffects, sideEffectTypes: undefined, ...extra }} {...handlers()} />
  </TestEntry>
);

describe("Side effects on the review card of the onCourse Assistant", () => {
  it("lists what else happens on Confirm, with the recipient count and the website listing, before the buttons", () => {
    renderCard([NOTIFICATION, WEBSITE]);

    const card = screen.getByRole("region", { name: TITLE });
    expect(within(card).getByRole("heading", { name: HEADING })).toBeInTheDocument();
    const list = within(card).getByRole("list", { name: HEADING });
    expect(within(list).getAllByRole("listitem").map(item => item.textContent)).toEqual([NOTIFICATION, WEBSITE]);
    expect(list).toHaveTextContent("up to 11 enrolled students");
    // a server that sends no kinds: bullets, no icons
    expect(list.querySelector("svg")).toBeNull();

    // listed above Confirm, so the user reads them first
    const confirm = within(card).getByRole("button", { name: "Confirm" });
    // eslint-disable-next-line no-bitwise
    expect(list.compareDocumentPosition(confirm) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("shows no side effects section when nothing else happens, e.g. the automation is disabled", () => {
    renderCard([]);

    const card = screen.getByRole("region", { name: TITLE });
    expect(within(card).queryByRole("heading", { name: HEADING })).not.toBeInTheDocument();
    expect(card).not.toHaveTextContent("Automation");
  });

  it("shows no side effects section for a card from a server that sends none", () => {
    renderCard(undefined);

    expect(screen.queryByRole("heading", { name: HEADING })).not.toBeInTheDocument();
  });

  it("says before Confirm that Undo runs the listed automations again", () => {
    const again = "Undo saves the classes and their fees again, so the automations listed run again, "
      + "and may message the students again.";
    renderCard([NOTIFICATION], { notUndoable: [again] });

    const card = screen.getByRole("region", { name: TITLE });
    expect(card).toHaveTextContent("Undo can't reverse");
    expect(card).toHaveTextContent(again);
    expect(within(card).getByRole("list", { name: HEADING })).toHaveTextContent(NOTIFICATION);
  });

  it("lists the side effects only before Confirm, not once the change is applied", () => {
    renderCard([WEBSITE], { status: "applied" });

    expect(screen.queryByRole("heading", { name: HEADING })).not.toBeInTheDocument();
  });

  it("shows an icon with each side effect of a kind it knows, and keeps the text as the server wrote it", () => {
    const sync = "Automation \"Sync class to LMS\" runs when the class is saved.";
    const move = "Class moves from Sat 19 Dec to Sun 20 Dec, 9:00am - 4:30pm";
    const kept = "Room 3 and M. Nguyen stay booked";
    renderCard([move, kept, WEBSITE, NOTIFICATION, sync], {
      sideEffectTypes: ["date_move", "booking_kept", "website", "message", "other"]
    });

    const items = within(screen.getByRole("list", { name: HEADING })).getAllByRole("listitem");
    expect(items.map(item => item.textContent)).toEqual([move, kept, WEBSITE, NOTIFICATION, sync]);
    expect(within(items[0]).getByTestId("EventRoundedIcon")).toBeInTheDocument();
    expect(within(items[1]).getByTestId("MeetingRoomRoundedIcon")).toBeInTheDocument();
    expect(within(items[2]).getByTestId("LanguageRoundedIcon")).toBeInTheDocument();
    expect(within(items[3]).getByTestId("MailOutlineRoundedIcon")).toBeInTheDocument();
    // other has no icon: a bullet, as before
    expect(items[4].querySelector("svg")).toBeNull();
  });

  it("shows no icons for side effects without kinds, or with kinds that don't match them", () => {
    renderCard([NOTIFICATION, WEBSITE], { sideEffectTypes: ["message"] });

    const list = screen.getByRole("list", { name: HEADING });
    expect(within(list).getAllByRole("listitem").map(item => item.textContent)).toEqual([NOTIFICATION, WEBSITE]);
    expect(list.querySelector("svg")).toBeNull();
  });

  it("keeps the side effects separate from the warnings", () => {
    renderCard([WEBSITE], { warnings: ["ATT1-123 Basic computer skills is cancelled."] });

    const card = screen.getByRole("region", { name: TITLE });
    const list = within(card).getByRole("list", { name: HEADING });
    expect(within(list).getAllByRole("listitem").map(item => item.textContent)).toEqual([WEBSITE]);
    expect(card).toHaveTextContent("Before you confirm");
    expect(list).not.toHaveTextContent("cancelled");
  });
});
