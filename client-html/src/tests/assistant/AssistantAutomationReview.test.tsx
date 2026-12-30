/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen, within } from '@testing-library/react';
import * as React from 'react';
import { mockAutomationReview } from '../../dev/mock/api/assistant/AssistantApiMock';
import AssistantReviewCard from '../../js/containers/assistant/components/AssistantReviewCard';
import { TestEntry } from '../TestEntry';

const TITLE = "Save the automation \"Weekly enrolment confirmations\", disabled";

const handlers = () => ({
  onConfirm: jest.fn(),
  onCheckAgain: jest.fn(),
  onEdit: jest.fn(),
  onShowMeHow: jest.fn(),
  onCancel: jest.fn(),
  onUndo: jest.fn()
});

const renderCard = (extra = {}) => render(
  <TestEntry>
    <AssistantReviewCard card={{ ...mockAutomationReview("cs-automation"), ...extra }} {...handlers()} />
  </TestEntry>
);

describe("Automation drafts on the review card of the onCourse Assistant", () => {
  it("shows the name, the trigger, each block and the status it is saved with, all new", () => {
    renderCard();

    const card = screen.getByRole("region", { name: TITLE });
    const table = within(card).getByRole("table", { name: "Changes" });
    const rows = within(table).getAllByRole("row").slice(1);
    expect(rows.map(row => within(row).getAllByRole("cell")[1].textContent)).toEqual([
      "Name", "Trigger", "Block 1: Query", "Block 2: Message", "Status"
    ]);
    expect(rows.map(row => within(row).getAllByRole("cell")[3].textContent)).toEqual([
      "Weekly enrolment confirmations",
      "Schedule: Weekly (Monday about 7am)",
      "Enrolment records where createdOn last week",
      "Email template ish.email.enrolmentConfirmation to the records",
      "Installed but disabled"
    ]);
    // a new automation: nothing before
    rows.forEach(row => expect(within(row).getAllByRole("cell")[2].textContent).toBe(""));
  });

  it("says it is saved disabled and that enabling it stays the user's action, before Confirm", () => {
    renderCard();

    const card = screen.getByRole("region", { name: TITLE });
    expect(card).toHaveTextContent("Nothing runs now: the automation is saved disabled.");
    expect(card).toHaveTextContent("enables it on the Automations screen");
    expect(card).toHaveTextContent("Once enabled, it sends emails every time it runs");
    expect(card).toHaveTextContent("Undo isn't offered: to remove the automation, delete it yourself on the Automations screen.");
    expect(within(card).getByRole("button", { name: "Confirm" })).toBeInTheDocument();
  });

  it("shows every recipient and the whole text of a plain email, as plain text with its line breaks (SST-264)", () => {
    const record = "Automation \"Weekly enrolments email\"";
    const body = "Hello,\nthe enrolments are attached.\n\n<b>Not markup</b> https://example.com/x\nThanks";
    renderCard({
      changes: [
        { entity: "Script", record, field: "Name", after: "Weekly enrolments email" },
        { entity: "Script", record, field: "Block 1: Message", after: "Email to manager@example.edu, from office@example.edu: Weekly enrolments" },
        { entity: "Script", record, field: "Block 1: Email body", after: body },
        { entity: "Script", record, field: "Status", after: "Installed but disabled" }
      ]
    });

    const card = screen.getByRole("region", { name: TITLE });
    const rows = within(within(card).getByRole("table", { name: "Changes" })).getAllByRole("row").slice(1);
    const message = rows.find(row => within(row).getAllByRole("cell")[1].textContent === "Block 1: Message");
    expect(within(message).getAllByRole("cell")[3]).toHaveTextContent("manager@example.edu");
    expect(within(message).getAllByRole("cell")[3]).toHaveTextContent("office@example.edu");

    const bodyRow = rows.find(row => within(row).getAllByRole("cell")[1].textContent === "Block 1: Email body");
    const bodyCell = within(bodyRow).getAllByRole("cell")[3];
    // the whole text, line breaks included, and never read as markup
    expect(bodyCell.textContent).toBe(body);
    expect(bodyCell.querySelector("b")).toBeNull();
  });

  it("offers no Undo once saved", () => {
    renderCard({ status: "applied", canUndo: false });

    const card = screen.getByRole("region", { name: TITLE });
    expect(within(card).queryByRole("button", { name: "Undo" })).not.toBeInTheDocument();
    expect(within(card).queryByRole("button", { name: "Confirm" })).not.toBeInTheDocument();
  });
});
