/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import { format } from 'date-fns';
import * as React from 'react';
import {
  AssistantApiMock,
  MOCK_STUDENT_QUESTION_REPLY,
  MOCK_STUDENT_REPLY,
  mockStudentChoices,
  mockStudentTable
} from '../../dev/mock/api/assistant/AssistantApiMock';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import TestStore from '../../js/constants/Store';
import AssistantChoicesCard from '../../js/containers/assistant/components/AssistantChoicesCard';
import AssistantLauncher from '../../js/containers/assistant/components/AssistantLauncher';
import AssistantTableCard, { formatAsOf } from '../../js/containers/assistant/components/AssistantTableCard';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { mockedAPI, TestEntry } from '../TestEntry';

const MESSAGE_URL = "/v1/assistant/message";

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

const input = () => screen.getByRole("textbox", { name: "Message to the onCourse Assistant" });

const send = (text: string) => {
  fireEvent.change(input(), { target: { value: text } });
  fireEvent.keyDown(input(), { key: "Enter" });
};

const postedTexts = () => mockedAPI.api.history.post
  .filter(request => request.url === MESSAGE_URL)
  .map(request => JSON.parse(request.data).text);

describe("Student lookup of the onCourse Assistant", () => {
  beforeEach(() => {
    // the conversation lives in the shared test store, start each test without it
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("asks which student with chips, and a chip sends the choice as the next message", async () => {
    const panel = openPanel();

    send("Show me Jane Smith's enrolments");

    const choices = await within(panel).findByRole("region", { name: "Which student?" });
    expect(within(panel).getByText(MOCK_STUDENT_QUESTION_REPLY)).toBeInTheDocument();
    expect(choices).toHaveTextContent("WHICH ONE?");
    const chip = within(choices).getByRole("button", { name: "Jane Smith · b. 1992 · Parramatta" });
    expect(within(choices).getByRole("button", { name: "Jane Smith · b. 1978 · Sydney" })).toBeInTheDocument();

    // what the user is typing stays
    fireEvent.change(input(), { target: { value: "draft" } });
    fireEvent.click(chip);

    await waitFor(() => expect(postedTexts()).toHaveLength(2));
    expect(postedTexts()[1]).toBe("Jane Smith · b. 1992 · Parramatta (contact 1)");
    expect(input()).toHaveValue("draft");

    const table = await within(panel).findByRole("region", { name: "Jane Smith · 1992" });
    expect(within(panel).getByText(MOCK_STUDENT_REPLY)).toBeInTheDocument();
    expect(within(table).getAllByRole("columnheader").map(cell => cell.textContent))
      .toEqual(["Class", "Date", "Status", "Paid", "Result"]);
    expect(within(table).getAllByRole("row")).toHaveLength(4);
    expect(within(table).getByRole("cell", { name: "$120.00 owing" })).toBeInTheDocument();
    expect(table).toHaveTextContent(`Source: Jane Smith contact record · as of ${formatAsOf("2026-11-18T10:42:00+11:00")}`);

    // the earlier question is answered: its chips can't be clicked any more
    expect(within(choices).getByRole("button", { name: "Jane Smith · b. 1978 · Sydney" })).toHaveAttribute("aria-disabled", "true");
  });

  it("shows the table with the source and the time it is as of", () => {
    render(<TestEntry><AssistantTableCard card={mockStudentTable()} /></TestEntry>);

    const table = screen.getByRole("region", { name: "Jane Smith · 1992" });
    expect(within(table).getByRole("heading", { name: "Jane Smith · 1992" })).toBeInTheDocument();
    const rows = within(table).getAllByRole("row").slice(1)
      .map(row => within(row).getAllByRole("cell").map(cell => cell.textContent));
    expect(rows).toEqual(mockStudentTable().rows);
    expect(table).toHaveTextContent("Source: Jane Smith contact record");
    expect(table).toHaveTextContent(`as of ${formatAsOf("2026-11-18T10:42:00+11:00")}`);
  });

  it("formats the as-of time, and keeps text that isn't a time", () => {
    // the server's own time; its offset only where the browser's time zone differs
    expect(formatAsOf("2026-11-18T10:42:00+11:00")).toMatch(/^18 Nov 2026, 10:42 AM( \(UTC\+11:00\))?$/);
    expect(formatAsOf("2026-11-18T10:42:00+01:15")).toBe("18 Nov 2026, 10:42 AM (UTC+01:15)");
    const here = format(new Date(2026, 10, 18, 10, 42), "yyyy-MM-dd'T'HH:mm:ssxxx");
    expect(formatAsOf(here)).toBe("18 Nov 2026, 10:42 AM");
    expect(formatAsOf("now")).toBe("now");
    expect(formatAsOf(undefined)).toBe("");
  });

  it("shows nothing for a table without columns or choices without any", () => {
    render(
      <TestEntry>
        <AssistantTableCard card={{ ...mockStudentTable(), columns: [] }} />
        <AssistantChoicesCard card={{ ...mockStudentChoices(), choices: [] }} onChoose={() => undefined} />
      </TestEntry>
    );
    expect(screen.queryByRole("region")).not.toBeInTheDocument();
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
    expect(screen.queryByText("WHICH ONE?")).not.toBeInTheDocument();
  });

  it("sends a choice only while one can be chosen", () => {
    const onChoose = jest.fn();
    const { rerender } = render(<TestEntry><AssistantChoicesCard card={mockStudentChoices()} onChoose={onChoose} /></TestEntry>);

    fireEvent.click(screen.getByRole("button", { name: "Jane Smith · b. 1978 · Sydney" }));
    expect(onChoose).toHaveBeenCalledWith("Jane Smith · b. 1978 · Sydney (contact 2)");

    rerender(<TestEntry><AssistantChoicesCard card={mockStudentChoices()} onChoose={onChoose} disabled /></TestEntry>);
    fireEvent.click(screen.getByRole("button", { name: "Jane Smith · b. 1978 · Sydney" }));
    expect(onChoose).toHaveBeenCalledTimes(1);
  });
});
