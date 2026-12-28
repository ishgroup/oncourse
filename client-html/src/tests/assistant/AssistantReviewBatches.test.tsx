/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen, within } from '@testing-library/react';
import * as React from 'react';
import { mockFeeReview } from '../../dev/mock/api/assistant/AssistantApiMock';
import AssistantReviewCard from '../../js/containers/assistant/components/AssistantReviewCard';
import { TestEntry } from '../TestEntry';

const TITLE = "Change the fee of ATT1-124 Basic computer skills to 250.00 (batch 2 of 2)";
const SUMMARY = "Batch 2 of 2: classes 26 to 50 of the 50 whose fee changes to 250.00. Confirm the batches one at a time, "
  + "in order: each is checked again when confirmed, and undone on its own.";

const renderCard = (earlierBatch?: number) => {
  const onConfirm = jest.fn();
  render(
    <TestEntry>
      <AssistantReviewCard
        card={{
          ...mockFeeReview("ATT1-124", "250.00", "cs-2"), title: TITLE, batch: 2, batchCount: 2, batchSummary: SUMMARY
        }}
        earlierBatch={earlierBatch}
        onConfirm={onConfirm}
        onCheckAgain={jest.fn()}
        onEdit={jest.fn()}
        onShowMeHow={jest.fn()}
        onCancel={jest.fn()}
      />
    </TestEntry>
  );
  return onConfirm;
};

describe("Batches of a large change on the review card of the onCourse Assistant", () => {
  it("shows the batch's summary, and waits for the batch before it to be confirmed or cancelled", () => {
    const onConfirm = renderCard(1);

    const card = screen.getByRole("region", { name: TITLE });
    expect(card).toHaveTextContent(SUMMARY);
    expect(card).toHaveTextContent("Confirm or cancel batch 1 first");
    expect(within(card).getByRole("button", { name: "Confirm" })).toBeDisabled();
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it("offers Confirm once the batch before it is decided", () => {
    renderCard(undefined);

    const card = screen.getByRole("region", { name: TITLE });
    expect(card).toHaveTextContent(SUMMARY);
    expect(card).not.toHaveTextContent("Confirm or cancel batch");
    expect(within(card).getByRole("button", { name: "Confirm" })).toBeEnabled();
  });
});
