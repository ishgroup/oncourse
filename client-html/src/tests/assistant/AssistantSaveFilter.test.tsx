/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import {
  fireEvent, render, screen, within
} from '@testing-library/react';
import * as React from 'react';
import AssistantFilterCard from '../../js/containers/assistant/components/AssistantFilterCard';
import AssistantReviewCard from '../../js/containers/assistant/components/AssistantReviewCard';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import TestStore from '../../js/constants/Store';
import { mockedAPI, TestEntry } from '../TestEntry';

const SEARCH = "isCancelled is true";

const filterCard: AssistantCard = {
  type: "filter",
  title: "Classes",
  route: "/class",
  entity: "CourseClass",
  search: SEARCH,
  count: 2,
  explanation: "Cancelled classes",
  canSave: true,
  prefilledFields: []
};

const TITLE = 'Save the filter "Cancelled classes" of the Classes list';

const savedFilterReview: AssistantCard = {
  type: "review",
  title: TITLE,
  changeSetId: "cs-1",
  // a new record: no id, and nothing before
  changes: [{
    entity: "SavedFind", record: 'Filter "Cancelled classes" of the Classes list', field: "Search", after: SEARCH
  }],
  notAffected: ["No records change: the filter saves only the search."],
  warnings: [],
  problems: [],
  canConfirm: true,
  status: "proposed",
  prefilledFields: []
};

// anything sent to the server would save something: the card only asks the assistant
const changingRequests = () => [
  ...mockedAPI.api.history.post,
  ...mockedAPI.api.history.put,
  ...mockedAPI.api.history.patch,
  ...mockedAPI.api.history.delete
];

const renderFilterCard = (props: Partial<React.ComponentProps<typeof AssistantFilterCard>> = {}) => {
  render(
    <TestEntry>
      <AssistantFilterCard card={filterCard} cardKey="message-1-filter-0" {...props} />
    </TestEntry>
  );
  return screen.getByRole("region", { name: filterCard.title });
};

describe("Save as filter on a filter card of the onCourse Assistant", () => {
  beforeEach(() => {
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    mockedAPI.api.resetHistory();
  });

  it("asks the assistant to save the search, and saves nothing itself", () => {
    const onSave = jest.fn();
    const card = renderFilterCard({ onSave });

    fireEvent.click(within(card).getByRole("button", { name: "Save as filter" }));

    expect(onSave).toHaveBeenCalledWith(`Save this search as a filter of the Classes list (CourseClass): ${SEARCH}`);
    expect(changingRequests()).toEqual([]);
  });

  it("sends the search as the user edited it", () => {
    const onSave = jest.fn();
    const card = renderFilterCard({ onSave });

    fireEvent.change(within(card).getByRole("textbox", { name: "AQL search" }), { target: { value: " isCancelled is false " } });
    fireEvent.click(within(card).getByRole("button", { name: "Save as filter" }));

    expect(onSave).toHaveBeenCalledWith("Save this search as a filter of the Classes list (CourseClass): isCancelled is false");
  });

  it("isn't offered when the server can't propose it", () => {
    const withoutPermission = renderFilterCard({ card: { ...filterCard, canSave: false }, onSave: jest.fn() });
    expect(within(withoutPermission).queryByRole("button", { name: "Save as filter" })).not.toBeInTheDocument();
  });

  it("isn't offered without a way to ask the assistant", () => {
    const card = renderFilterCard();
    expect(within(card).queryByRole("button", { name: "Save as filter" })).not.toBeInTheDocument();
    expect(within(card).getByRole("button", { name: "Apply to list" })).toBeInTheDocument();
  });

  it("is disabled while a message can't be sent", () => {
    const card = renderFilterCard({ onSave: jest.fn(), disabled: true });
    expect(within(card).getByRole("button", { name: "Save as filter" })).toBeDisabled();
  });
});

describe("Review card of a saved filter", () => {
  it("shows the new filter's search and offers Confirm", () => {
    const onConfirm = jest.fn();
    render(
      <TestEntry>
        <AssistantReviewCard
          card={savedFilterReview}
          onConfirm={onConfirm}
          onCheckAgain={jest.fn()}
          onEdit={jest.fn()}
          onShowMeHow={jest.fn()}
          onCancel={jest.fn()}
        />
      </TestEntry>
    );

    const card = screen.getByRole("region", { name: TITLE });
    const row = within(within(card).getByRole("table")).getAllByRole("row")[1];
    expect(row).toHaveTextContent('Filter "Cancelled classes" of the Classes list');
    expect(row).toHaveTextContent(SEARCH);
    expect(card).toHaveTextContent("No records change: the filter saves only the search.");

    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));
    expect(onConfirm).toHaveBeenCalled();
  });
});
