/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import * as React from 'react';
import { AssistantApiMock, MOCK_FEE_REPLY, mockFeeReview } from '../../dev/mock/api/assistant/AssistantApiMock';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import TestStore from '../../js/constants/Store';
import AssistantLauncher from '../../js/containers/assistant/components/AssistantLauncher';
import AssistantReviewCard from '../../js/containers/assistant/components/AssistantReviewCard';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { mockedAPI, TestEntry } from '../TestEntry';

const MESSAGE_URL = "/v1/assistant/message";
const CONFIRM_URL = "/v1/assistant/changeSet/confirm";
const CANCEL_URL = "/v1/assistant/changeSet/cancel";
const REQUEST = "Change the fee of ATT1-123 to 250";
const TITLE = "Change the fee of ATT1-123 Basic computer skills to 250.00";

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

const input = () => screen.getByRole("textbox", { name: "Message to the onCourse Assistant" }) as HTMLTextAreaElement;

const send = (text: string) => {
  fireEvent.change(input(), { target: { value: text } });
  fireEvent.keyDown(input(), { key: "Enter" });
};

const posted = (url: string) => mockedAPI.api.history.post
  .filter(request => request.url === url)
  .map(request => JSON.parse(request.data));

describe("Review card of the onCourse Assistant in the panel", () => {
  beforeEach(() => {
    // the conversation lives in the shared test store, start each test without it
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    sessionStorage.clear();
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("shows the change before and after, and applies it only when the user confirms", async () => {
    const panel = openPanel();

    send(REQUEST);

    const card = await within(panel).findByRole("region", { name: TITLE });
    expect(within(panel).getByText(MOCK_FEE_REPLY)).toBeInTheDocument();
    const rows = within(within(card).getByRole("table", { name: "Changes" })).getAllByRole("row");
    expect(rows[1]).toHaveTextContent("ATT1-123 Basic computer skillsFee (inc tax)220.00250.00");
    expect(card).toHaveTextContent("Not affected");
    expect(card).toHaveTextContent("The 3 existing enrolments and their invoices keep the fees the students were charged.");
    expect(posted(CONFIRM_URL)).toHaveLength(0);

    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));

    await waitFor(() => expect(within(card).getByRole("status")).toHaveTextContent("Done: the changes are saved."));
    expect(posted(CONFIRM_URL)).toEqual([{ changeSetId: "mock-change-set-1" }]);
    // nothing more to decide
    expect(within(card).queryByRole("button", { name: "Confirm" })).not.toBeInTheDocument();
    expect(within(card).queryByRole("button", { name: "Cancel" })).not.toBeInTheDocument();
  });

  it("stops offering Confirm when the server refuses the change as out of date", async () => {
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });
    mockedAPI.api.onPost(CONFIRM_URL).reply(409, {
      changeSetId: "mock-change-set-1",
      status: "stale",
      errorMessage: "Nothing was changed: some of these records changed since the proposal. Ask the onCourse Assistant again."
    });

    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));

    await waitFor(() => expect(within(card).getByRole("status"))
      .toHaveTextContent("This proposal is out of date and can no longer be confirmed."));
    expect(within(card).getByRole("alert")).toHaveTextContent("some of these records changed since the proposal");
    expect(within(card).queryByRole("button")).not.toBeInTheDocument();
  });

  it("shows the outcome when Check again finds the change applied", async () => {
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });
    mockedAPI.api.onPost(CONFIRM_URL).replyOnce(409, {
      changeSetId: "mock-change-set-1", status: "applying", errorMessage: "This change is still being saved. Check again in a moment."
    });

    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));
    const checkAgain = await within(card).findByRole("button", { name: "Check again" });
    mockedAPI.api.onPost(CONFIRM_URL).replyOnce(409, {
      changeSetId: "mock-change-set-1", status: "applied", errorMessage: "This change was made already."
    });
    fireEvent.click(checkAgain);

    await waitFor(() => expect(within(card).getByRole("status")).toHaveTextContent("Done: the changes are saved."));
    expect(within(card).queryByRole("button")).not.toBeInTheDocument();
  });

  it("cancels the change", async () => {
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });

    fireEvent.click(within(card).getByRole("button", { name: "Cancel" }));

    await waitFor(() => expect(within(card).getByRole("status")).toHaveTextContent("Cancelled: nothing was changed."));
    expect(posted(CANCEL_URL)).toEqual([{ changeSetId: "mock-change-set-1" }]);
    expect(posted(CONFIRM_URL)).toHaveLength(0);
  });

  it("asks how to do it with Guidance only for that message", async () => {
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });

    fireEvent.click(within(card).getByRole("button", { name: "Show me how" }));

    await waitFor(() => expect(posted(MESSAGE_URL)).toHaveLength(2));
    expect(posted(MESSAGE_URL)[1]).toEqual(expect.objectContaining({ text: `Show me how: ${TITLE}`, guidanceOnly: true }));
  });

  it("puts the request back in the input to edit it", async () => {
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });

    fireEvent.click(within(card).getByRole("button", { name: "Edit" }));

    expect(input().value).toBe(REQUEST);
    expect(input()).toHaveFocus();
    expect(posted(MESSAGE_URL)).toHaveLength(1);
  });
});

describe("Review card of the onCourse Assistant", () => {
  const handlers = () => ({
    onConfirm: jest.fn(),
    onEdit: jest.fn(),
    onShowMeHow: jest.fn(),
    onCancel: jest.fn()
  });

  it("offers no Confirm when the user may not make every change, and says why", () => {
    render(
      <TestEntry>
        <AssistantReviewCard
          card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), canConfirm: false, problems: ["Your role doesn't allow changing class fees."] }}
          {...handlers()}
        />
      </TestEntry>
    );

    const card = screen.getByRole("region", { name: TITLE });
    expect(within(card).queryByRole("button", { name: "Confirm" })).not.toBeInTheDocument();
    expect(card).toHaveTextContent("This change can't be confirmed");
    expect(card).toHaveTextContent("Your role doesn't allow changing class fees.");
    expect(within(card).getByRole("button", { name: "Show me how" })).toBeInTheDocument();
  });

  it("shows the warnings and disables the buttons while it is confirmed", () => {
    const props = handlers();
    render(
      <TestEntry>
        <AssistantReviewCard
          card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), warnings: ["ATT1-123 Basic computer skills is cancelled."] }}
          review={{ pending: true }}
          {...props}
        />
      </TestEntry>
    );

    const card = screen.getByRole("region", { name: TITLE });
    expect(card).toHaveTextContent("Before you confirm");
    expect(card).toHaveTextContent("ATT1-123 Basic computer skills is cancelled.");
    expect(within(card).getByRole("button", { name: "Confirm" })).toBeDisabled();
    expect(within(card).getByRole("button", { name: "Cancel" })).toBeDisabled();
  });

  it("offers Check again while the change is still being applied by another request", () => {
    const props = handlers();
    render(
      <TestEntry>
        <AssistantReviewCard card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), status: "applying" }} {...props} />
      </TestEntry>
    );

    const card = screen.getByRole("region", { name: TITLE });
    expect(within(card).getByRole("status")).toHaveTextContent("This change is still being saved.");
    expect(within(card).queryByRole("button", { name: "Confirm" })).not.toBeInTheDocument();
    expect(within(card).queryByRole("button", { name: "Cancel" })).not.toBeInTheDocument();

    // sends Confirm again, which waits for the other request and answers how it ended
    fireEvent.click(within(card).getByRole("button", { name: "Check again" }));

    expect(props.onConfirm).toHaveBeenCalledTimes(1);
  });

  it("disables Check again while it asks", () => {
    render(
      <TestEntry>
        <AssistantReviewCard
          card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), status: "applying" }}
          review={{ pending: true }}
          {...handlers()}
        />
      </TestEntry>
    );

    expect(screen.getByRole("button", { name: "Check again" })).toBeDisabled();
  });

  it("shows a stale card without the buttons", () => {
    render(
      <TestEntry>
        <AssistantReviewCard card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), status: "stale" }} {...handlers()} />
      </TestEntry>
    );

    const card = screen.getByRole("region", { name: TITLE });
    expect(within(card).getByRole("status")).toHaveTextContent("This proposal is out of date and can no longer be confirmed.");
    expect(within(card).queryByRole("button")).not.toBeInTheDocument();
  });
});
