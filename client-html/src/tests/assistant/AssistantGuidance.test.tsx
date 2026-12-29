/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import {
  fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import * as React from 'react';
import {
  AssistantApiMock,
  MOCK_CANCEL_CLASS_REPLY,
  MOCK_OPEN_PREFERENCES_REPLY,
  mockCancelClassSteps,
  mockRefundCard,
  mockSchedule
} from '../../dev/mock/api/assistant/AssistantApiMock';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import TestStore from '../../js/constants/Store';
import AssistantLauncher from '../../js/containers/assistant/components/AssistantLauncher';
import AssistantStepsCard from '../../js/containers/assistant/components/AssistantStepsCard';
import { ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY } from '../../js/containers/assistant/constants';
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

const postedBodies = () => mockedAPI.api.history.post
  .filter(request => request.url === MESSAGE_URL)
  .map(request => JSON.parse(request.data));

describe("Guidance mode of the onCourse Assistant", () => {
  beforeEach(() => {
    // the conversation and the switch live in the shared test store, start each test without them
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    sessionStorage.clear();
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("shows how-to steps with the help link and offers to do it", async () => {
    const panel = openPanel();

    send("How do I cancel a class?");

    const steps = await within(panel).findByRole("region", { name: "Cancel a class" });
    expect(within(panel).getByText(MOCK_CANCEL_CLASS_REPLY)).toBeInTheDocument();
    expect(within(steps).getAllByRole("listitem").map(item => item.textContent)).toEqual(mockCancelClassSteps().steps);
    const help = within(steps).getByRole("link", { name: "Cancelling a Class (opens in a new tab)" });
    expect(help).toHaveAttribute("href", "https://ishoncourse.readme.io/docs/cancelling-a-class");
    expect(help).toHaveAttribute("target", "_blank");
    expect(help).toHaveAttribute("rel", "noopener noreferrer");
    expect(steps).toHaveTextContent("Read more: Cancelling a Class (onCourse help, release 124.2)");
    // the steps card has no route, so it is never shown as an in-link
    expect(within(panel).queryByRole("group", { name: "Links from the onCourse Assistant" })).not.toBeInTheDocument();
    expect(within(panel).queryByText("IN-LINK")).not.toBeInTheDocument();

    fireEvent.click(within(steps).getByRole("button", { name: "Do it for me" }));

    await waitFor(() => expect(postedBodies()).toHaveLength(2));
    expect(postedBodies()[1]).toEqual(expect.objectContaining({ text: "Do it for me: Cancel a class", guidanceOnly: false }));
    // the offer is only under the latest reply
    await waitFor(() => expect(within(panel).getByText("Mock reply to: Do it for me: Cancel a class")).toBeInTheDocument());
    expect(within(steps).queryByRole("button", { name: "Do it for me" })).not.toBeInTheDocument();
  });

  it("doesn't offer to do what the assistant can only explain", async () => {
    const panel = openPanel();

    send("How do I open Preferences?");

    const steps = await within(panel).findByRole("region", { name: "Open Preferences" });
    expect(within(panel).getByText(MOCK_OPEN_PREFERENCES_REPLY)).toBeInTheDocument();
    expect(within(steps).getAllByRole("listitem")).toHaveLength(2);
    // the assistant can't open screens: an offer would only end in a refusal
    expect(within(steps).queryByRole("button", { name: "Do it for me" })).not.toBeInTheDocument();
  });

  it("switches Guidance only on for every message and stops offers to act", async () => {
    const panel = openPanel();
    const toggle = within(panel).getByRole("button", { name: "Guidance only" });
    expect(toggle).toHaveAttribute("aria-pressed", "false");

    fireEvent.click(toggle);

    expect(toggle).toHaveAttribute("aria-pressed", "true");
    expect(sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY)).toBe("true");

    send("How do I cancel a class?");

    const steps = await within(panel).findByRole("region", { name: "Cancel a class" });
    expect(postedBodies()[0]).toEqual({ text: "How do I cancel a class?", guidanceOnly: true, page: expect.any(String) });
    expect(within(steps).queryByRole("button", { name: "Do it for me" })).not.toBeInTheDocument();

    // switched off again: the offer comes back and the next message isn't Guidance only
    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute("aria-pressed", "false");
    expect(sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY)).toBeNull();
    expect(within(steps).getByRole("button", { name: "Do it for me" })).toBeInTheDocument();

    send("hi");
    await waitFor(() => expect(postedBodies()).toHaveLength(2));
    expect(postedBodies()[1]).toEqual(expect.objectContaining({ text: "hi", guidanceOnly: false }));
  });

  describe("Show me how on a proposal", () => {
    const FILTER: AssistantCard = {
      type: "filter",
      title: "Classes",
      entity: "CourseClass",
      route: "/class",
      search: "startDateTime > today",
      explanation: "Classes that start after today",
      count: 12,
      prefilledFields: []
    };
    const RECORD: AssistantCard = {
      type: "link", title: "Open Jane Smith", route: "/contact/1", entity: "Contact", entityId: 1, prefilledFields: []
    };

    const replyWith = (cards: AssistantCard[]) => {
      mockedAPI.api.onPost(MESSAGE_URL).reply(200, {
        conversationId: "mock-conversation", text: "Here it is.", replyId: 1, cards
      });
    };

    const proposals: [string, AssistantCard, string][] = [
      ["a schedule", mockSchedule(), "create a class of HLTAID011 Provide First Aid with this schedule"],
      ["a filter", FILTER, "search the Classes list: Classes that start after today"],
      ["a prefilled screen", mockRefundCard("123"), "Open refund for Invoice 123"]
    ];

    it.each(proposals)("asks for the steps of %s, with Guidance only for that message", async (name, card, what) => {
      replyWith([card]);
      const panel = openPanel();
      send("Do it");

      fireEvent.click(await within(panel).findByRole("button", { name: "Show me how" }));

      await waitFor(() => expect(postedBodies()).toHaveLength(2));
      expect(postedBodies()[1]).toEqual(expect.objectContaining({ text: `Show me how: ${what}`, guidanceOnly: true }));
      expect(within(panel).getByRole("button", { name: "Guidance only" })).toHaveAttribute("aria-pressed", "false");
    });

    it("isn't offered for a record, nor while Guidance only is on", async () => {
      replyWith([RECORD, mockRefundCard("123")]);
      const panel = openPanel();
      send("Do it");

      expect(await within(panel).findAllByRole("button", { name: "Show me how" })).toHaveLength(1);
      expect(within(panel).getAllByText("IN-LINK")).toHaveLength(2);

      fireEvent.click(within(panel).getByRole("button", { name: "Guidance only" }));

      expect(within(panel).queryByRole("button", { name: "Show me how" })).not.toBeInTheDocument();
      expect(within(panel).getAllByText("IN-LINK")).toHaveLength(2);
    });
  });

  it("keeps Guidance only on after a restart of the chat, and turns it off on logout", async () => {
    const panel = openPanel();
    fireEvent.click(within(panel).getByRole("button", { name: "Guidance only" }));
    send("hi");
    await waitFor(() => expect(within(panel).getByText("Mock reply to: hi")).toBeInTheDocument());

    fireEvent.click(within(panel).getByRole("button", { name: "Restart chat" }));
    const question = within(panel).getByRole("group", { name: "Restart chat?" });
    fireEvent.click(within(question).getByRole("button", { name: "Restart chat" }));

    await waitFor(() => expect(within(panel).queryByText("Mock reply to: hi")).not.toBeInTheDocument());
    expect(within(panel).getByRole("button", { name: "Guidance only" })).toHaveAttribute("aria-pressed", "true");

    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });

    expect(TestStore.getState().assistant.guidanceOnly).toBe(false);
    expect(sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY)).toBeNull();
  });
});

describe("Steps card of the onCourse Assistant", () => {
  const renderCard = (props: React.ComponentProps<typeof AssistantStepsCard>) => render(
    <TestEntry>
      <AssistantStepsCard {...props} />
    </TestEntry>
  );

  it("says when there are no help docs for the release", () => {
    renderCard({
      card: {
        ...mockCancelClassSteps(), helpUrl: undefined, helpTitle: undefined, helpRelease: "125.0.1", docsAvailable: false
      }
    });

    const card = screen.getByRole("region", { name: "Cancel a class" });
    expect(within(card).getByRole("note")).toHaveTextContent(
      "There are no onCourse help docs for release 125.0.1, so these steps weren't checked against them."
    );
    expect(within(card).queryByRole("link")).not.toBeInTheDocument();
    expect(within(card).queryByRole("button")).not.toBeInTheDocument();
  });

  it("opens only https help pages", () => {
    renderCard({ card: { ...mockCancelClassSteps(), helpUrl: "javascript:alert(1)" } });

    expect(screen.queryByRole("link")).not.toBeInTheDocument();
    expect(screen.queryByText(/Read more/)).not.toBeInTheDocument();
  });

  it("offers to do it while a message can be sent", () => {
    const onDoItForMe = jest.fn();
    const { rerender } = renderCard({ card: mockCancelClassSteps(), onDoItForMe });

    fireEvent.click(screen.getByRole("button", { name: "Do it for me" }));
    expect(onDoItForMe).toHaveBeenCalledTimes(1);

    rerender(
      <TestEntry>
        <AssistantStepsCard card={mockCancelClassSteps()} onDoItForMe={onDoItForMe} disabled />
      </TestEntry>
    );
    expect(screen.getByRole("button", { name: "Do it for me" })).toBeDisabled();
  });

  it("shows nothing without steps", () => {
    renderCard({ card: { ...mockCancelClassSteps(), steps: [] } });

    expect(screen.queryByRole("region")).not.toBeInTheDocument();
  });
});
