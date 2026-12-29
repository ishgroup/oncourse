/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import { render, screen, within } from '@testing-library/react';
import * as React from 'react';
import AssistantSideEffectsCard from '../../js/containers/assistant/components/AssistantSideEffectsCard';
import { formatAsOf } from '../../js/containers/assistant/components/AssistantTableCard';
import { TestEntry } from '../TestEntry';

const NO_ENROLMENT = "No enrolment is cancelled: the class has no successful enrolment with an invoice.";
const NOTIFICATION = "Automation \"Send class cancellation\" runs when the class is cancelled and sends messages: "
  + "it may notify up to 12 enrolled students.";
const WEBSITE = "The website lists this class now: it comes off the website once cancelled.";

const card = (extra: Partial<AssistantCard> = {}): AssistantCard => ({
  type: "side_effects",
  title: "If you cancel ATT1-123 Basic computer skills",
  entity: "CourseClass",
  entityId: 1,
  sideEffects: [NO_ENROLMENT, NOTIFICATION, WEBSITE],
  sideEffectTypes: ["other", "message", "website"],
  asOf: "2026-12-28T10:42:00+11:00",
  prefilledFields: [],
  ...extra
});

const renderCard = (value: AssistantCard) => render(
  <TestEntry>
    <AssistantSideEffectsCard card={value} />
  </TestEntry>
);

describe("Side effects card of the onCourse Assistant", () => {
  it("lists what else happens, with the server's numbers and icons, and the time they are as of", () => {
    renderCard(card());

    const region = screen.getByRole("region", { name: "What else happens" });
    expect(region).toHaveTextContent("If you cancel ATT1-123 Basic computer skills");
    const items = within(region).getAllByRole("listitem");
    expect(items.map(item => item.textContent)).toEqual([NO_ENROLMENT, NOTIFICATION, WEBSITE]);
    expect(items[1]).toHaveTextContent("up to 12 enrolled students");
    // other keeps its bullet; a message and a website listing get their icons
    expect(items.map(item => item.getAttribute("data-side-effect-type"))).toEqual([null, "message", "website"]);
    // in the browser's time zone, as the table card shows it
    expect(region).toHaveTextContent(`Worked out by onCourse from the records as of ${formatAsOf("2026-12-28T10:42:00+11:00")}`);
    // it only informs: nothing to click
    expect(within(region).queryByRole("button")).not.toBeInTheDocument();
  });

  it("shows bullets without icons when the kinds don't match the side effects", () => {
    renderCard(card({ sideEffectTypes: [] }));

    expect(screen.getByRole("region", { name: "What else happens" }).querySelector("svg")).toBeNull();
  });

  it("shows nothing without side effects", () => {
    renderCard(card({ sideEffects: [] }));

    expect(screen.queryByRole("region", { name: "What else happens" })).not.toBeInTheDocument();
  });
});
