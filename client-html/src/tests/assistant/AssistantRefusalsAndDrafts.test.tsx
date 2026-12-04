/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import {
  act, fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import * as React from 'react';
import {
  AssistantApiMock,
  MOCK_DRAFT_REPLY,
  MOCK_REFUSAL_REPLY,
  mockDeleteClassRefusal,
  mockDraftMessage
} from '../../dev/mock/api/assistant/AssistantApiMock';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import history from '../../js/constants/History';
import TestStore from '../../js/constants/Store';
import AssistantDraftCard from '../../js/containers/assistant/components/AssistantDraftCard';
import AssistantLauncher from '../../js/containers/assistant/components/AssistantLauncher';
import AssistantStepsCard from '../../js/containers/assistant/components/AssistantStepsCard';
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

const send = (text: string) => {
  const input = screen.getByRole("textbox", { name: "Message to the onCourse Assistant" });
  fireEvent.change(input, { target: { value: text } });
  fireEvent.keyDown(input, { key: "Enter" });
};

const mockClipboard = (writeText: jest.Mock) => {
  Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
};

describe("Refusals and message drafts of the onCourse Assistant", () => {
  beforeEach(() => {
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    sessionStorage.clear();
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
    jest.restoreAllMocks();
  });

  it("shows a refusal with the reason, who can do it and the steps, and never offers to do it", async () => {
    const panel = openPanel();

    send("Delete class HLTAID011-04");

    const refusal = await within(panel).findByRole("region", { name: "Delete a class" });
    const card = mockDeleteClassRefusal();
    expect(within(panel).getByText(MOCK_REFUSAL_REPLY)).toBeInTheDocument();
    expect(refusal).toHaveTextContent("CAN'T DO THIS");
    expect(within(refusal).getByText(card.reason)).toBeInTheDocument();
    expect(within(refusal).getByRole("note")).toHaveTextContent(
      "It needs the Class: Delete access right. Roles with it: Registrar. Users with the Admin toggle on can do it too."
    );
    expect(within(refusal).getAllByRole("listitem").map(item => item.textContent)).toEqual(card.steps);
    expect(within(refusal).getByRole("link", { name: "Classes (opens in a new tab)" }))
      .toHaveAttribute("href", "https://ishoncourse.readme.io/docs/classes");
    // a refusal is never offered to be done, also under the latest reply with Guidance only off
    expect(within(refusal).queryByRole("button", { name: "Do it for me" })).not.toBeInTheDocument();
    // nor shown as a link
    expect(within(panel).queryByRole("group", { name: "Links from the onCourse Assistant" })).not.toBeInTheDocument();
  });

  it.each([
    [
      "only the Admin toggle allows it",
      { accessRight: undefined, accessRightStatus: "admin_only", roles: [] },
      "Only users with the Admin toggle on can do it."
    ],
    [
      "the access right couldn't be read",
      { accessRight: undefined, accessRightStatus: "unknown", roles: [] },
      "Ask an administrator who can do it. Users with the Admin toggle on can do it too."
    ],
    [
      "the roles couldn't be read",
      { accessRightStatus: "roles_unknown", roles: [] },
      "It needs the Class: Delete access right. Ask an administrator which roles have it. Users with the Admin toggle on can do it too."
    ],
    [
      "no role has the access right",
      { accessRightStatus: "known", roles: [] },
      "It needs the Class: Delete access right. No role has it yet: an administrator can add it to a role. "
      + "Users with the Admin toggle on can do it too."
    ]
  ] as [string, Partial<AssistantCard>, string][])("says who can do it when %s", (_, who, text) => {
    render(
      <TestEntry>
        <AssistantStepsCard card={{ ...mockDeleteClassRefusal(), ...who }} onDoItForMe={jest.fn()} />
      </TestEntry>
    );

    expect(screen.getByRole("note")).toHaveTextContent(text);
    // a refusal is never offered to be done
    expect(screen.queryByRole("button", { name: "Do it for me" })).not.toBeInTheDocument();
  });

  it("shows a message draft that the user copies, and sends nothing", async () => {
    const writeText = jest.fn(() => Promise.resolve());
    mockClipboard(writeText);
    const dispatch = jest.spyOn(TestStore, "dispatch");
    const panel = openPanel();

    send("Email the students of HLTAID011-04");

    const draft = await within(panel).findByRole("region", { name: "Draft message" });
    const card = mockDraftMessage("HLTAID011-04");
    expect(within(panel).getByText(MOCK_DRAFT_REPLY)).toBeInTheDocument();
    expect(draft).toHaveTextContent("DRAFT MESSAGE");
    expect(draft).toHaveTextContent("To: Students enrolled in HLTAID011-04");
    expect(within(draft).getByRole("heading", { name: card.subject })).toBeInTheDocument();
    expect(draft).toHaveTextContent("Nothing has been sent. Copy it into a message and send it yourself.");
    // the draft isn't shown as a link
    expect(within(panel).queryByRole("group", { name: "Links from the onCourse Assistant" })).not.toBeInTheDocument();

    const location = history.location;
    const dispatched = dispatch.mock.calls.length;
    await act(async () => {
      fireEvent.click(within(draft).getByRole("button", { name: "Copy" }));
    });

    expect(writeText).toHaveBeenCalledWith(`Subject: ${card.subject}\n\n${card.body}`);
    expect(within(draft).getByRole("button", { name: "Copied" })).toBeInTheDocument();
    // nothing is sent and no screen opens: no action, no other request, no route change
    expect(dispatch.mock.calls.length).toBe(dispatched);
    expect(mockedAPI.api.history.post.map(request => request.url)).toEqual([MESSAGE_URL]);
    expect(mockedAPI.api.history.put).toHaveLength(0);
    expect(history.location).toBe(location);
  });

  it("copies a draft without a subject as its text, and says when it can't copy", async () => {
    const writeText = jest.fn(() => Promise.reject(new Error("denied")));
    mockClipboard(writeText);
    render(
      <TestEntry>
        <AssistantDraftCard card={{ ...mockDraftMessage("HLTAID011-04"), subject: undefined }} />
      </TestEntry>
    );

    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Copy" }));
    });

    expect(writeText).toHaveBeenCalledWith(mockDraftMessage("HLTAID011-04").body);
    await waitFor(() => expect(screen.getByRole("status"))
      .toHaveTextContent("Couldn't copy: select the text and copy it instead."));
    expect(screen.getByRole("button", { name: "Copy" })).toBeInTheDocument();
  });
});
