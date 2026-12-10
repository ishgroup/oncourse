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
    <AssistantReviewCard card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), sideEffects, ...extra }} {...handlers()} />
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

  it("lists the side effects only before Confirm, not once the change is applied", () => {
    renderCard([WEBSITE], { status: "applied" });

    expect(screen.queryByRole("heading", { name: HEADING })).not.toBeInTheDocument();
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
