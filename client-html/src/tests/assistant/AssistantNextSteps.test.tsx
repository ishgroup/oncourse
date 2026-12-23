/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import * as React from 'react';
import { AssistantApiMock } from '../../dev/mock/api/assistant/AssistantApiMock';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import TestStore from '../../js/constants/Store';
import AssistantLauncher from '../../js/containers/assistant/components/AssistantLauncher';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { mockedAPI, TestEntry } from '../TestEntry';

const MESSAGE_URL = "/v1/assistant/message";
const CONVERSATION_URL = "/v1/assistant/conversation";

const NEXT_STEPS = ["Show these classes", "Check their conflicts"];

const openPanel = () => {
  render(
    <TestEntry state={{ userPreferences: { [ASSISTANT_AVAILABLE_KEY]: "true" }, systemUser: { firstName: "Ann" } }}>
      <AssistantLauncher />
    </TestEntry>
  );
  fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
  return screen.getByRole("dialog", { name: /onCourse Assistant/ });
};

const input = () => screen.getByRole("textbox", { name: "Message to the onCourse Assistant" });

const postedTexts = () => mockedAPI.api.history.post
  .filter(request => request.url === MESSAGE_URL)
  .map(request => JSON.parse(request.data).text);

const nextSteps = () => screen.queryByRole("group", { name: "Suggested next steps" });

const ask = (text: string) => {
  fireEvent.change(input(), { target: { value: text } });
  fireEvent.keyDown(input(), { key: "Enter" });
};

describe("Next steps of the onCourse Assistant", () => {
  beforeEach(() => {
    // the conversation lives in the shared test store, start each test without one
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("shows the reply's suggestions under it, outside the conversation read out", async () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(200, { conversationId: "c1", text: "There are 3 classes.", suggestions: NEXT_STEPS });
    const panel = openPanel();

    ask("How many classes start next week?");

    await waitFor(() => expect(nextSteps()).toBeInTheDocument());
    expect(within(nextSteps()).getAllByRole("button").map(chip => chip.textContent)).toEqual(NEXT_STEPS);
    expect(within(within(panel).getByRole("log")).queryByText("Show these classes")).not.toBeInTheDocument();
    // the starter chips stay gone
    expect(within(panel).queryByRole("button", { name: "Create a new course" })).not.toBeInTheDocument();
  });

  it("sends a suggestion as the user's message, and its chips go until the next reply", async () => {
    let answer: () => void;
    let calls = 0;
    // the first message is answered at once, the second when the test says so
    mockedAPI.api.onPost(MESSAGE_URL).reply(() => {
      calls++;
      if (calls === 1) {
        return [200, { conversationId: "c1", text: "There are 3 classes.", suggestions: NEXT_STEPS }];
      }
      return new Promise(resolve => {
        answer = () => resolve([200, { conversationId: "c1", text: "Here they are.", suggestions: ["Email their tutors"] }]);
      });
    });
    openPanel();
    ask("How many classes start next week?");
    await waitFor(() => expect(nextSteps()).toBeInTheDocument());

    fireEvent.change(input(), { target: { value: "half typed" } });
    fireEvent.click(within(nextSteps()).getByRole("button", { name: "Show these classes" }));

    await waitFor(() => expect(postedTexts()).toEqual(["How many classes start next week?", "Show these classes"]));
    expect(nextSteps()).not.toBeInTheDocument();
    // what the user was typing stays
    expect(input()).toHaveValue("half typed");

    await waitFor(() => expect(answer).toBeDefined());
    answer();

    await waitFor(() => expect(screen.getByText("Here they are.")).toBeInTheDocument());
    expect(within(nextSteps()).getAllByRole("button").map(chip => chip.textContent)).toEqual(["Email their tutors"]);
  });

  it("shows no chips for a reply without suggestions", async () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(200, { conversationId: "c1", text: "Hello", suggestions: [] });
    openPanel();

    ask("hi");

    await waitFor(() => expect(screen.getByText("Hello")).toBeInTheDocument());
    expect(nextSteps()).not.toBeInTheDocument();
  });

  it("shows the suggestions of the latest reply of a conversation kept on the server", async () => {
    mockedAPI.api.onGet(CONVERSATION_URL).reply(200, {
      conversationId: "c1",
      messages: [
        { role: "user", text: "Create a course" },
        { role: "assistant", text: "What is it called?", suggestions: ["It's called Pottery"] },
        { role: "user", text: "Pottery" },
        { role: "assistant", text: "Here's the course screen.", suggestions: NEXT_STEPS }
      ]
    });
    const panel = openPanel();

    await waitFor(() => expect(within(panel).getByText("Here's the course screen.")).toBeInTheDocument());
    expect(within(nextSteps()).getAllByRole("button").map(chip => chip.textContent)).toEqual(NEXT_STEPS);
    expect(within(panel).queryByRole("button", { name: "It's called Pottery" })).not.toBeInTheDocument();
  });
});
