/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import { darkTheme } from 'ish-ui';
import * as React from 'react';
import {
  AssistantApiMock,
  MOCK_CHANGE_SET_STATUS_URL,
  MOCK_FEE_REPLY,
  mockFeeReview
} from '../../dev/mock/api/assistant/AssistantApiMock';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import TestStore from '../../js/constants/Store';
import AssistantLauncher from '../../js/containers/assistant/components/AssistantLauncher';
import AssistantReviewCard from '../../js/containers/assistant/components/AssistantReviewCard';
import { assistantColors } from '../../js/containers/assistant/utils/styles';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { mockedAPI, TestEntry } from '../TestEntry';

const MESSAGE_URL = "/v1/assistant/message";
const CONFIRM_URL = "/v1/assistant/changeSet/confirm";
const CANCEL_URL = "/v1/assistant/changeSet/cancel";
const UNDO_URL = "/v1/assistant/changeSet/undo";
const STATUS_URL = "/v1/assistant/changeSet/mock-change-set-1";
const REQUEST = "Change the fee of ATT1-123 to 250";
const TITLE = "Change the fee of ATT1-123 Basic computer skills to 250.00";
// TestEntry renders in the dark theme: the assistant's colours for good and bad news in it
const GREEN = assistantColors(darkTheme).success;
const RED = assistantColors(darkTheme).error;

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
    mockedAPI.api.onPost(CONFIRM_URL).reply(409, {
      changeSetId: "mock-change-set-1", status: "applying", errorMessage: "This change is still being saved. Check again in a moment."
    });

    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));
    const checkAgain = await within(card).findByRole("button", { name: "Check again" });
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, { changeSetId: "mock-change-set-1", status: "applied" });
    fireEvent.click(checkAgain);

    await waitFor(() => expect(within(card).getByRole("status")).toHaveTextContent("Done: the changes are saved."));
    expect(within(card).queryByRole("button")).not.toBeInTheDocument();
    // only the first click confirmed: Check again only asked
    expect(posted(CONFIRM_URL)).toHaveLength(1);
    expect(mockedAPI.api.history.get.filter(request => request.url === STATUS_URL)).toHaveLength(1);
  });

  it("offers Confirm again when Check again finds the other request failed before saving", async () => {
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });
    mockedAPI.api.onPost(CONFIRM_URL).reply(409, {
      changeSetId: "mock-change-set-1", status: "applying", errorMessage: "This change is still being saved. Check again in a moment."
    });
    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));
    const checkAgain = await within(card).findByRole("button", { name: "Check again" });
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, { changeSetId: "mock-change-set-1", status: "proposed" });

    fireEvent.click(checkAgain);

    // back to the review: the user decides again
    const confirm = await within(card).findByRole("button", { name: "Confirm" });
    expect(confirm).toBeEnabled();
    expect(within(card).getByRole("button", { name: "Cancel" })).toBeEnabled();
    expect(within(card).queryByRole("button", { name: "Check again" })).not.toBeInTheDocument();
    expect(within(card).queryByRole("status")).not.toBeInTheDocument();
    expect(posted(CONFIRM_URL)).toHaveLength(1);
  });

  it("keeps Check again when the change is still being applied", async () => {
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });
    mockedAPI.api.onPost(CONFIRM_URL).reply(409, {
      changeSetId: "mock-change-set-1", status: "applying", errorMessage: "This change is still being saved. Check again in a moment."
    });
    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));
    const checkAgain = await within(card).findByRole("button", { name: "Check again" });
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(200, {
      changeSetId: "mock-change-set-1", status: "applying", errorMessage: "This change is still being saved. Check again in a moment."
    });

    fireEvent.click(checkAgain);

    await waitFor(() => expect(mockedAPI.api.history.get.filter(request => request.url === STATUS_URL)).toHaveLength(1));
    expect(await within(card).findByRole("button", { name: "Check again" })).toBeEnabled();
    expect(within(card).getByRole("status")).toHaveTextContent("This change is still being saved.");
  });

  it("shows an expired card when Check again finds the proposal gone", async () => {
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });
    mockedAPI.api.onPost(CONFIRM_URL).reply(409, {
      changeSetId: "mock-change-set-1", status: "applying", errorMessage: "This change is still being saved. Check again in a moment."
    });
    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));
    const checkAgain = await within(card).findByRole("button", { name: "Check again" });
    mockedAPI.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(404, { errorMessage: "This proposal of the onCourse Assistant has expired. Ask it again." });

    fireEvent.click(checkAgain);

    await waitFor(() => expect(within(card).getByRole("status")).toHaveTextContent("This proposal has expired."));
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

  it("offers Undo once the change is applied, and undoes it only when the user asks", async () => {
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });
    // what Undo can't reverse is said before Confirm already
    expect(card).toHaveTextContent("Undo can't reverse");
    expect(within(card).queryByRole("button", { name: "Undo" })).not.toBeInTheDocument();

    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));

    const undo = await within(card).findByRole("button", { name: "Undo" });
    expect(card).toHaveTextContent("enrolments made at the new fee before the undo keep the fee they were charged");
    expect(posted(UNDO_URL)).toHaveLength(0);

    fireEvent.click(undo);

    await waitFor(() => expect(within(card).getByRole("status")).toHaveTextContent("Undone: the records have their values from before the change again."));
    expect(posted(UNDO_URL)).toEqual([{ changeSetId: "mock-change-set-1" }]);
    expect(within(card).queryByRole("button", { name: "Undo" })).not.toBeInTheDocument();
    expect(card).not.toHaveTextContent("Undo can't reverse");
  });

  it("stops offering Undo when the server refuses it as the records changed since", async () => {
    const message = "Nothing was undone: some of these records changed since this change was made. Change them back yourself in onCourse.";
    mockedAPI.api.onPost(UNDO_URL).reply(409, { changeSetId: "mock-change-set-1", status: "applied", errorMessage: message, canUndo: false });
    const panel = openPanel();
    send(REQUEST);
    const card = await within(panel).findByRole("region", { name: TITLE });
    fireEvent.click(within(card).getByRole("button", { name: "Confirm" }));

    fireEvent.click(await within(card).findByRole("button", { name: "Undo" }));

    expect(await within(card).findByRole("alert")).toHaveTextContent(message);
    expect(within(card).getByRole("status")).toHaveTextContent("Done: the changes are saved.");
    expect(within(card).queryByRole("button", { name: "Undo" })).not.toBeInTheDocument();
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
    onCheckAgain: jest.fn(),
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

    // asks how it ended, never confirms
    fireEvent.click(within(card).getByRole("button", { name: "Check again" }));

    expect(props.onCheckAgain).toHaveBeenCalledTimes(1);
    expect(props.onConfirm).not.toHaveBeenCalled();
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

  it("offers Undo on an applied card the server says can be undone, and disables it while it undoes", () => {
    const props = { ...handlers(), onUndo: jest.fn() };
    const { rerender } = render(
      <TestEntry>
        <AssistantReviewCard card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), status: "applied", canUndo: true }} {...props} />
      </TestEntry>
    );

    const card = screen.getByRole("region", { name: TITLE });
    expect(within(card).queryByRole("button", { name: "Confirm" })).not.toBeInTheDocument();
    fireEvent.click(within(card).getByRole("button", { name: "Undo" }));
    expect(props.onUndo).toHaveBeenCalledTimes(1);

    rerender(
      <TestEntry>
        <AssistantReviewCard
          card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), status: "applied", canUndo: true }}
          review={{ pending: true }}
          {...props}
        />
      </TestEntry>
    );
    expect(screen.getByRole("button", { name: "Undo" })).toBeDisabled();
  });

  it("offers no Undo on an applied card that can't be undone", () => {
    render(
      <TestEntry>
        <AssistantReviewCard
          card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), status: "applied", canUndo: false }}
          {...handlers()}
          onUndo={jest.fn()}
        />
      </TestEntry>
    );

    const card = screen.getByRole("region", { name: TITLE });
    expect(within(card).getByRole("status")).toHaveTextContent("Done: the changes are saved.");
    expect(within(card).queryByRole("button")).not.toBeInTheDocument();
    expect(card).not.toHaveTextContent("Undo can't reverse");
  });

  it("offers Check again while the change is still being undone by another request", () => {
    const props = { ...handlers(), onUndo: jest.fn() };
    render(
      <TestEntry>
        <AssistantReviewCard card={{ ...mockFeeReview("ATT1-123", "250.00", "cs-1"), status: "undoing" }} {...props} />
      </TestEntry>
    );

    const card = screen.getByRole("region", { name: TITLE });
    expect(within(card).getByRole("status")).toHaveTextContent("This change is still being undone.");
    fireEvent.click(within(card).getByRole("button", { name: "Check again" }));
    expect(props.onCheckAgain).toHaveBeenCalledTimes(1);
    expect(props.onUndo).not.toHaveBeenCalled();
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

  it("shows what the clash check found for a new room or tutor after the new value, in green when it is free", () => {
    const review = mockFeeReview("ATT1-123", "250.00", "cs-1");
    render(
      <TestEntry>
        <AssistantReviewCard
          card={{
            ...review,
            changes: [
              ...review.changes,
              {
                entity: "CourseClass", entityId: 1, record: "HLTAID011-04", field: "Room", before: "Room 1", after: "Room 3", status: "free"
              },
              {
                entity: "CourseClass", entityId: 1, record: "HLTAID011-04", field: "Tutor", before: "J. Lee", after: "M. Nguyen", status: "available"
              },
              {
                entity: "CourseClass", entityId: 2, record: "HLTAID011-05", field: "Room", before: "Room 1", after: "Room 2", status: "clash"
              }
            ]
          }}
          {...handlers()}
        />
      </TestEntry>
    );

    const rows = within(screen.getByRole("table", { name: "Changes" })).getAllByRole("row").slice(1);
    const after = (row: HTMLElement) => within(row).getAllByRole("cell")[3];
    // the fee row has no clash check: its value alone, as before
    expect(after(rows[0]).textContent).toBe("250.00");
    expect(after(rows[1]).textContent).toBe("Room 3free");
    expect(after(rows[2]).textContent).toBe("M. Nguyenavailable");
    expect(after(rows[3]).textContent).toBe("Room 2clash");

    const free = within(after(rows[1])).getByText("free");
    expect(free).toHaveStyle({ color: GREEN });
    expect(within(free).getByTestId("CheckRoundedIcon")).toBeInTheDocument();
    expect(within(after(rows[2])).getByText("available")).toHaveStyle({ color: GREEN });
    const clash = within(after(rows[3])).getByText("clash");
    expect(clash).toHaveStyle({ color: RED });
    expect(within(clash).getByTestId("WarningRoundedIcon")).toBeInTheDocument();
    expect(within(after(rows[0])).queryByTestId("CheckRoundedIcon")).not.toBeInTheDocument();
  });
});
