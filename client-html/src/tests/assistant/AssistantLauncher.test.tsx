/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  act, fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import * as React from 'react';
import { change, destroy, initialize, isDirty } from 'redux-form';
import { AssistantApiMock, MOCK_REFUND_REPLY } from '../../dev/mock/api/assistant/AssistantApiMock';
import ConfirmProvider from '../../js/common/components/dialog/ConfirmProvider';
import RouteChangeConfirm from '../../js/common/components/dialog/RouteChangeConfirm';
import FullScreenEditView from '../../js/common/components/list-view/components/full-screen-edit-view/FullScreenEditView';
import { LIST_EDIT_VIEW_FORM_NAME } from '../../js/common/components/list-view/constants';
import { closeConfirm, GET_USER_PREFERENCES_FULFILLED, setNextLocation } from '../../js/common/actions';
import { useAppSelector } from '../../js/common/utils/hooks/redux';
import { ASSISTANT_AVAILABLE_KEY } from '../../js/constants/Config';
import { getLocation, navigate } from '../../js/constants/Navigation';
import TestStore from '../../js/constants/Store';
import { setAssistantOpen } from '../../js/containers/assistant/actions';
import AssistantLauncher from '../../js/containers/assistant/components/AssistantLauncher';
import {
  ASSISTANT_BUTTON_SIZE,
  ASSISTANT_EDGE_MARGIN,
  ASSISTANT_HOST_ID,
  ASSISTANT_PANEL_ID,
  ASSISTANT_POSITION_STORAGE_KEY
} from '../../js/containers/assistant/constants';
import { LINK_WAIT_MS } from '../../js/containers/assistant/utils/links';
import { DEFAULT_ASSISTANT_BUTTON_POSITION, DEFAULT_ASSISTANT_POSITION } from '../../js/containers/assistant/utils/position';
import { GET_IS_LOGGED_FULFILLED } from '../../js/containers/preferences/actions';
import { mockedAPI, TestEntry } from '../TestEntry';

const MESSAGE_URL = "/v1/assistant/message";
const CONVERSATION_URL = "/v1/assistant/conversation";

const availableState = {
  userPreferences: { [ASSISTANT_AVAILABLE_KEY]: "true" },
  systemUser: { firstName: "Ann" }
};

// the screen renders with the launcher, under the same router
const renderLauncher = (state: object = availableState, appScreen: React.ReactNode = null) => render(
  <TestEntry state={state}>
    {appScreen}
    <AssistantLauncher />
  </TestEntry>
);

const openPanel = (appScreen: React.ReactNode = null) => {
  renderLauncher(availableState, appScreen);
  fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
  return screen.getByRole("dialog", { name: /onCourse Assistant/ });
};

const input = () => screen.getByRole("textbox", { name: "Message to the onCourse Assistant" });

const postedTexts = () => mockedAPI.api.history.post
  .filter(request => request.url === MESSAGE_URL)
  .map(request => JSON.parse(request.data).text);

describe("Ask onCourse AI", () => {
  beforeEach(() => {
    // the conversation lives in the shared test store, start each test without one
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    mockedAPI.api.resetHistory();
  });

  afterEach(() => {
    AssistantApiMock.apply(mockedAPI);
  });

  it("is hidden when the assistant is not available to the user", () => {
    renderLauncher({ userPreferences: { [ASSISTANT_AVAILABLE_KEY]: "false" } });

    expect(screen.queryByRole("button", { name: "Ask onCourse AI" })).not.toBeInTheDocument();
  });

  it("opens the panel with a greeting and suggestions", () => {
    const panel = openPanel();

    expect(within(panel).getByText(/Hi Ann 👋 I can create courses, schedule classes/)).toBeInTheDocument();
    ["Create a new course", "Schedule classes", "Check conflicts", "Under-enrolled classes"].forEach(name => {
      expect(within(panel).getByRole("button", { name })).toBeInTheDocument();
    });
    expect(input()).toHaveFocus();
    expect(input()).toHaveAttribute("placeholder", "Describe a course, class or schedule…");
    expect(screen.queryByRole("button", { name: "Ask onCourse AI" })).not.toBeInTheDocument();
  });

  it("sends the message on Enter and announces the reply", async () => {
    openPanel();

    fireEvent.change(input(), { target: { value: "hi" } });
    fireEvent.keyDown(input(), { key: "Enter" });

    const log = screen.getByRole("log");
    expect(log).toHaveAttribute("aria-live", "polite");
    await waitFor(() => expect(within(log).getByText("Mock reply to: hi")).toBeInTheDocument());
    expect(within(log).getByText("hi")).toBeInTheDocument();
    expect(postedTexts()).toEqual(["hi"]);
    expect(input()).toHaveValue("");
  });

  it("adds a new line on Shift+Enter instead of sending", () => {
    openPanel();

    fireEvent.change(input(), { target: { value: "hi" } });
    fireEvent.keyDown(input(), { key: "Enter", shiftKey: true });

    expect(postedTexts()).toEqual([]);
    expect(input()).toHaveValue("hi");
  });

  it("sends a suggestion when it is chosen", async () => {
    openPanel();

    fireEvent.click(screen.getByRole("button", { name: "Check conflicts" }));

    await waitFor(() => expect(screen.getByText("Mock reply to: Check conflicts")).toBeInTheDocument());
    expect(postedTexts()).toEqual(["Check conflicts"]);
    expect(screen.queryByRole("button", { name: "Create a new course" })).not.toBeInTheDocument();
  });

  it("shows that the assistant is thinking until the reply comes", async () => {
    let answer: () => void;
    mockedAPI.api.onPost(MESSAGE_URL).reply(() => new Promise(resolve => {
      answer = () => resolve([200, { conversationId: "c1", text: "Done" }]);
    }));
    openPanel();

    fireEvent.change(input(), { target: { value: "hi" } });
    fireEvent.click(screen.getByRole("button", { name: "Send" }));

    await waitFor(() => expect(screen.getByRole("status")).toHaveTextContent("onCourse Assistant is thinking…"));
    fireEvent.change(input(), { target: { value: "more" } });
    expect(screen.getByRole("button", { name: "Send" })).toBeDisabled();

    await waitFor(() => expect(answer).toBeDefined());
    answer();

    await waitFor(() => expect(screen.getByText("Done")).toBeInTheDocument());
    expect(screen.getByRole("status")).toHaveTextContent("");
    expect(screen.getByRole("button", { name: "Send" })).toBeEnabled();
  });

  it("shows an error in the panel", async () => {
    mockedAPI.api.onPost(MESSAGE_URL).reply(403, { errorMessage: "The onCourse Assistant is not available to you" });
    openPanel();

    fireEvent.change(input(), { target: { value: "hi" } });
    fireEvent.keyDown(input(), { key: "Enter" });

    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("The onCourse Assistant is not available to you"));
  });

  it("hides when the assistant was turned off for the user meanwhile", async () => {
    // the availability comes from the store, as loaded at login, and the mocked server now says it is off
    TestStore.dispatch({
      type: GET_USER_PREFERENCES_FULFILLED,
      payload: { preferences: { [ASSISTANT_AVAILABLE_KEY]: "true" } }
    });
    mockedAPI.api.onPost(MESSAGE_URL).reply(403, { errorMessage: "The onCourse Assistant is not available to you" });
    renderLauncher({ systemUser: { firstName: "Ann" } });
    fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));

    fireEvent.change(input(), { target: { value: "hi" } });
    fireEvent.keyDown(input(), { key: "Enter" });

    await waitFor(() => expect(screen.queryByRole("dialog", { name: /onCourse Assistant/ })).not.toBeInTheDocument());
    expect(screen.queryByRole("button", { name: "Ask onCourse AI" })).not.toBeInTheDocument();
    expect(TestStore.getState().userPreferences[ASSISTANT_AVAILABLE_KEY]).toBe("false");
  });

  it("closes on Escape and returns focus to the button", async () => {
    openPanel();

    fireEvent.keyDown(input(), { key: "Escape" });

    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole("button", { name: "Ask onCourse AI" })).toHaveFocus());
  });

  it("works in a browser without ResizeObserver", () => {
    const { ResizeObserver } = global as any;
    delete (global as any).ResizeObserver;
    try {
      const panel = openPanel();
      expect(panel).toBeInTheDocument();
    } finally {
      (global as any).ResizeObserver = ResizeObserver;
    }
  });

  it("closes with the Close button", () => {
    openPanel();

    fireEvent.click(screen.getByRole("button", { name: "Close" }));

    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Ask onCourse AI" })).toBeInTheDocument();
  });

  describe("conversation history", () => {
    const keptConversation = {
      conversationId: "c1",
      messages: [{ role: "user", text: "Create a course" }, { role: "assistant", text: "What is it called?" }]
    };

    const sendMessage = async (text: string) => {
      fireEvent.change(input(), { target: { value: text } });
      fireEvent.keyDown(input(), { key: "Enter" });
      await waitFor(() => expect(screen.getByText(`Mock reply to: ${text}`)).toBeInTheDocument());
    };

    it("shows the conversation kept on the server after a reload or on another page", async () => {
      mockedAPI.api.onGet(CONVERSATION_URL).reply(200, keptConversation);
      const panel = openPanel();

      const log = within(panel).getByRole("log");
      await waitFor(() => expect(within(log).getByText("What is it called?")).toBeInTheDocument());
      expect(within(log).getByText("Create a course")).toBeInTheDocument();
      expect(within(panel).queryByRole("button", { name: "Create a new course" })).not.toBeInTheDocument();

      // the next message continues it
      await sendMessage("Pottery");
      expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual({ conversationId: "c1", text: "Pottery", guidanceOnly: false, page: expect.any(String) });
    });

    it("catches up with another tab when the tab is shown again", async () => {
      const panel = openPanel();
      await waitFor(() => expect(mockedAPI.api.history.get.filter(request => request.url === CONVERSATION_URL).length).toBeGreaterThan(0));

      mockedAPI.api.onGet(CONVERSATION_URL).reply(200, keptConversation);
      act(() => {
        document.dispatchEvent(new Event("visibilitychange"));
      });

      await waitFor(() => expect(within(panel).getByText("What is it called?")).toBeInTheDocument());
    });

    it("shows bold text and lists in the replies only, the user's messages as typed", async () => {
      mockedAPI.api.onPost(MESSAGE_URL).reply(200, { conversationId: "c1", text: "**Two** classes:\n- EXCEL-2\n- WHS-1", replyId: 1 });
      const panel = openPanel();
      fireEvent.change(input(), { target: { value: "- **which** classes?" } });
      fireEvent.keyDown(input(), { key: "Enter" });

      expect((await within(panel).findAllByRole("listitem")).map(item => item.textContent)).toEqual(["EXCEL-2", "WHS-1"]);
      expect(within(panel).getByText("Two").tagName).toBe("STRONG");
      expect(within(panel).getByText("- **which** classes?")).toBeInTheDocument();
    });

    it("marks a message that couldn't be sent and sends it again", async () => {
      mockedAPI.api.onPost(MESSAGE_URL).reply(503);
      const panel = openPanel();
      fireEvent.change(input(), { target: { value: "hi" } });
      fireEvent.keyDown(input(), { key: "Enter" });
      const tryAgain = await within(panel).findByRole("button", { name: "Try again" });
      expect(tryAgain).toHaveAccessibleDescription("hi");
      expect(within(panel).getByText("Not sent")).toBeInTheDocument();

      fireEvent.change(input(), { target: { value: "what I type meanwhile" } });
      mockedAPI.api.onPost(MESSAGE_URL).reply(200, { conversationId: "c1", text: "Hello Ann", replyId: 1 });
      fireEvent.click(tryAgain);

      await waitFor(() => expect(within(panel).getByText("Hello Ann")).toBeInTheDocument());
      expect(within(panel).getAllByText("hi")).toHaveLength(1);
      expect(within(panel).queryByText("Not sent")).not.toBeInTheDocument();
      expect(within(panel).queryByRole("alert")).not.toBeInTheDocument();
      expect(input()).toHaveValue("what I type meanwhile");
    });

    it("keeps a message that couldn't be sent and its error when the panel opens again or the tab is shown", async () => {
      mockedAPI.api.onPost(MESSAGE_URL).reply(503);
      openPanel();
      fireEvent.change(input(), { target: { value: "hi" } });
      fireEvent.keyDown(input(), { key: "Enter" });
      await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("The onCourse Assistant can't answer right now. Please try again."));
      const loads = () => mockedAPI.api.history.get.filter(request => request.url === CONVERSATION_URL).length;
      const loadsBefore = loads();

      fireEvent.click(screen.getByRole("button", { name: "Close" }));
      await waitFor(() => expect(screen.getByRole("button", { name: "Ask onCourse AI" })).toBeInTheDocument());
      fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
      act(() => {
        document.dispatchEvent(new Event("visibilitychange"));
      });
      await waitFor(() => expect(loads()).toBe(loadsBefore + 2));

      // the loads come back with no conversation: the server never kept the message
      await act(() => new Promise(resolve => {
        setTimeout(resolve, 50);
      }));
      const panel = screen.getByRole("dialog", { name: /onCourse Assistant/ });
      expect(within(panel).getByRole("log")).toHaveTextContent("hi");
      expect(within(panel).getByRole("alert")).toHaveTextContent("The onCourse Assistant can't answer right now. Please try again.");
    });

    it("loads the conversation once when it opens, not again when it closes", async () => {
      const loads = () => mockedAPI.api.history.get.filter(request => request.url === CONVERSATION_URL).length;
      renderLauncher();
      await waitFor(() => expect(loads()).toBe(1));

      fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
      await waitFor(() => expect(loads()).toBe(2));
      fireEvent.click(screen.getByRole("button", { name: "Close" }));

      expect(loads()).toBe(2);
    });

    it("loads the conversation once when it is shown with the panel open", async () => {
      const loads = () => mockedAPI.api.history.get.filter(request => request.url === CONVERSATION_URL).length;
      TestStore.dispatch(setAssistantOpen(true));
      renderLauncher();

      expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBeInTheDocument();
      await waitFor(() => expect(loads()).toBe(1));
      await act(() => new Promise(resolve => {
        setTimeout(resolve, 50);
      }));
      expect(loads()).toBe(1);
    });

    it("restarts the conversation after the user confirms", async () => {
      const panel = openPanel();
      await sendMessage("hi");

      fireEvent.click(within(panel).getByRole("button", { name: "Restart chat" }));

      const question = within(panel).getByRole("group", { name: "Restart chat?" });
      expect(question).toHaveTextContent("This clears the conversation. Your history is also cleared when you log out.");
      expect(within(question).getByRole("button", { name: "Cancel" })).toHaveFocus();
      expect(mockedAPI.api.history.delete).toHaveLength(0);

      fireEvent.click(within(question).getByRole("button", { name: "Restart chat" }));

      await waitFor(() => expect(within(panel).queryByText("Mock reply to: hi")).not.toBeInTheDocument());
      expect(mockedAPI.api.history.delete.map(request => request.url)).toEqual([CONVERSATION_URL]);
      expect(within(panel).queryByRole("group", { name: "Restart chat?" })).not.toBeInTheDocument();
      // the greeting and the suggestions show again
      expect(within(panel).getByText(/Hi Ann 👋 I can create courses/)).toBeInTheDocument();
      expect(within(panel).getByRole("button", { name: "Create a new course" })).toBeInTheDocument();
      expect(within(panel).getByRole("button", { name: "Restart chat" })).toBeDisabled();

      // the next message starts a new conversation
      await sendMessage("again");
      expect(JSON.parse(mockedAPI.api.history.post.at(-1).data)).toEqual({ text: "again", guidanceOnly: false, page: expect.any(String) });
    });

    it("keeps the conversation when the restart is cancelled", async () => {
      const panel = openPanel();
      await sendMessage("hi");
      const restartButton = within(panel).getByRole("button", { name: "Restart chat" });

      fireEvent.click(restartButton);
      fireEvent.click(within(panel).getByRole("button", { name: "Cancel" }));

      expect(within(panel).queryByRole("group", { name: "Restart chat?" })).not.toBeInTheDocument();
      expect(restartButton).toHaveFocus();

      // Escape dismisses the question before it closes the panel
      fireEvent.click(restartButton);
      fireEvent.keyDown(within(panel).getByRole("button", { name: "Cancel" }), { key: "Escape" });
      expect(within(panel).queryByRole("group", { name: "Restart chat?" })).not.toBeInTheDocument();
      expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBeInTheDocument();

      expect(within(panel).getByText("Mock reply to: hi")).toBeInTheDocument();
      expect(mockedAPI.api.history.delete).toHaveLength(0);
    });

    it("shows an error and keeps the conversation when it can't be cleared", async () => {
      mockedAPI.api.onDelete(CONVERSATION_URL).reply(500);
      const panel = openPanel();
      await sendMessage("hi");

      fireEvent.click(within(panel).getByRole("button", { name: "Restart chat" }));
      fireEvent.click(within(within(panel).getByRole("group", { name: "Restart chat?" })).getByRole("button", { name: "Restart chat" }));

      await waitFor(() => expect(within(panel).getByRole("alert")).toHaveTextContent("The conversation couldn't be cleared. Please try again."));
      expect(within(panel).getByText("Mock reply to: hi")).toBeInTheDocument();
    });
  });

  describe("on a record's full screen edit view", () => {
    const RecordContent = () => <input aria-label="Course name" />;

    const page = (editViewOpen: boolean, editViewMounted = true) => (
      <TestEntry state={availableState}>
        {editViewMounted && (
          <FullScreenEditView
            form="AssistantLauncherTestForm"
            rootEntity="Course"
            EditViewContent={RecordContent}
            fullScreenEditView={editViewOpen}
            toogleFullScreenEditView={jest.fn()}
            showConfirm={jest.fn()}
            creatingNew
            hideTitle
          />
        )}
        <AssistantLauncher />
      </TestEntry>
    );

    const editView = () => screen.getByRole("dialog", { name: "" });

    beforeEach(() => {
      window.performance.getEntriesByName = jest.fn(() => []);
    });

    it("shows the button over the edit view, not hidden by it", () => {
      render(page(true));

      // queries by role skip elements hidden with aria-hidden, as the modal edit view hides the page under it
      expect(screen.getByRole("textbox", { name: "Course name" })).toBeInTheDocument();
      const button = screen.getByRole("button", { name: "Ask onCourse AI" });
      expect(editView()).toContainElement(button);
      expect(button.closest("[aria-hidden='true']")).toBeNull();
    });

    it("lets the user type and send messages while the record is open", async () => {
      render(page(true));

      fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
      const panel = screen.getByRole("dialog", { name: /onCourse Assistant/ });

      expect(editView()).toContainElement(panel);
      await waitFor(() => expect(input()).toHaveFocus());

      fireEvent.change(input(), { target: { value: "hi" } });
      fireEvent.keyDown(input(), { key: "Enter" });

      await waitFor(() => expect(within(screen.getByRole("log")).getByText("Mock reply to: hi")).toBeInTheDocument());
      expect(postedTexts()).toEqual(["hi"]);
      // the edit view doesn't take the focus back
      expect(input()).toHaveFocus();
    });

    it("keeps the conversation when the record is closed", async () => {
      const { rerender } = render(page(true));

      fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
      fireEvent.change(input(), { target: { value: "draft" } });

      rerender(page(false));

      const panel = await screen.findByRole("dialog", { name: /onCourse Assistant/ });
      expect(document.getElementById(ASSISTANT_HOST_ID).parentElement).toBe(document.body);
      expect(panel.closest("[aria-hidden='true']")).toBeNull();
      expect(input()).toHaveValue("draft");
    });

    it("keeps the conversation scrolled where it is when a record is opened and closed", async () => {
      const { rerender } = render(page(false));
      fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
      const body = screen.getByRole("log").parentElement;
      const host = document.getElementById(ASSISTANT_HOST_ID);

      // browsers scroll what is moved to its start, jsdom doesn't
      const { appendChild } = Node.prototype;
      const append = jest.spyOn(Node.prototype, "appendChild").mockImplementation(function append(child) {
        const appended = appendChild.call(this, child);
        if (child === host) {
          body.scrollTop = 0;
        }
        return appended;
      });
      body.scrollTop = 1200;

      try {
        rerender(page(true));
        expect(editView()).toContainElement(host);
        expect(body.scrollTop).toBe(1200);

        rerender(page(false));
        expect(host.parentElement).toBe(document.body);
        expect(body.scrollTop).toBe(1200);
        expect(append).toHaveBeenCalledWith(host);
      } finally {
        append.mockRestore();
      }
    });

    it("keeps the panel on the page when the edit view is unmounted while it is open", async () => {
      const { rerender } = render(page(true));

      fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));
      fireEvent.change(input(), { target: { value: "draft" } });

      rerender(page(true, false));

      const host = document.getElementById(ASSISTANT_HOST_ID);
      expect(host.isConnected).toBe(true);
      expect(host.parentElement).toBe(document.body);
      const panel = await screen.findByRole("dialog", { name: /onCourse Assistant/ });
      expect(panel.closest("[aria-hidden='true']")).toBeNull();
      expect(input()).toHaveValue("draft");
    });

    it("moves the panel to the page when the edit view is taken off it before its cleanup", () => {
      const { rerender } = render(page(true));
      fireEvent.click(screen.getByRole("button", { name: "Ask onCourse AI" }));

      // the edit view's dialog leaves the page first, as it can while unmounting
      const host = document.getElementById(ASSISTANT_HOST_ID);
      const editViewRoot = [...document.body.children].find(child => child.contains(host));
      editViewRoot.remove();
      expect(host.isConnected).toBe(false);

      // the next render of the launcher places the host again
      rerender(page(true));

      expect(host.isConnected).toBe(true);
      expect(host.parentElement).toBe(document.body);
      expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBeInTheDocument();

      // back for React to unmount it
      document.body.appendChild(editViewRoot);
    });
  });

  describe("dragged over the window", () => {
    // jsdom has no pointer events, a mouse event with a pointer id stands in for them
    class TestPointerEvent extends MouseEvent {
      pointerId: number;

      isPrimary: boolean;

      constructor(type: string, init: any = {}) {
        super(type, init);
        this.pointerId = init.pointerId ?? 1;
        this.isPrimary = init.isPrimary ?? true;
      }
    }

    const storedPositions = () => JSON.parse(localStorage.getItem(ASSISTANT_POSITION_STORAGE_KEY));

    beforeAll(() => {
      (window as any).PointerEvent = TestPointerEvent;
    });

    afterAll(() => {
      delete (window as any).PointerEvent;
    });

    afterEach(() => {
      localStorage.removeItem(ASSISTANT_POSITION_STORAGE_KEY);
    });

    it("moves the button, keeps its position and doesn't open the panel at the end of the drag", () => {
      renderLauncher();
      const button = screen.getByRole("button", { name: "Ask onCourse AI" });

      fireEvent.pointerDown(button, { clientX: 900, clientY: 600 });
      fireEvent.pointerMove(button, { clientX: 800, clientY: 500, buttons: 1 });
      fireEvent.pointerUp(button, { clientX: 800, clientY: 500 });
      fireEvent.click(button);

      const moved = {
        right: DEFAULT_ASSISTANT_BUTTON_POSITION.right + 100,
        bottom: DEFAULT_ASSISTANT_BUTTON_POSITION.bottom + 100
      };
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
      expect(storedPositions()).toEqual({ button: moved });
      expect(button).toHaveStyle({ right: `${moved.right}px`, bottom: `${moved.bottom}px` });

      // a click without a drag still opens the panel
      fireEvent.click(button);
      expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBeInTheDocument();
    });

    it("puts the button where the user left it, growing towards the middle of the window", () => {
      // jsdom's window is 1024 pixels wide, so this is in its left half
      localStorage.setItem(ASSISTANT_POSITION_STORAGE_KEY, JSON.stringify({ button: { right: 900, bottom: 300 } }));

      renderLauncher();

      const button = screen.getByRole("button", { name: "Ask onCourse AI" });
      expect(button).toHaveStyle({ left: `${1024 - 900 - ASSISTANT_BUTTON_SIZE}px`, bottom: "300px" });
      expect(button).toHaveAttribute("data-grows", "right");
    });

    it("keeps the button inside the window by its square with the icon", () => {
      localStorage.setItem(ASSISTANT_POSITION_STORAGE_KEY, JSON.stringify({ button: { right: 5000, bottom: 300 } }));

      renderLauncher();

      expect(screen.getByRole("button", { name: "Ask onCourse AI" })).toHaveStyle({ left: `${ASSISTANT_EDGE_MARGIN}px` });
    });

    it("moves the panel by its header, but not by its Close button", () => {
      const panel = openPanel();
      const title = within(panel).getByRole("heading", { name: /onCourse Assistant/ });

      fireEvent.pointerDown(title, { clientX: 500, clientY: 300 });
      fireEvent.pointerMove(title, { clientX: 450, clientY: 280, buttons: 1 });
      fireEvent.pointerUp(title, { clientX: 450, clientY: 280 });

      const close = within(panel).getByRole("button", { name: "Close" });
      fireEvent.pointerDown(close, { clientX: 450, clientY: 280 });
      fireEvent.pointerMove(close, { clientX: 300, clientY: 100, buttons: 1 });
      fireEvent.pointerUp(close, { clientX: 300, clientY: 100 });

      const moved = {
        right: DEFAULT_ASSISTANT_POSITION.right + 50,
        bottom: DEFAULT_ASSISTANT_POSITION.bottom + 20
      };
      expect(storedPositions()).toEqual({ panel: moved });
      expect(panel).toHaveStyle({ right: `${moved.right}px`, bottom: `${moved.bottom}px` });
    });

    it("ends the drag when the browser takes the pointer away", () => {
      const panel = openPanel();
      const title = within(panel).getByRole("heading", { name: /onCourse Assistant/ });

      fireEvent.pointerDown(title, { clientX: 500, clientY: 300 });
      fireEvent.pointerMove(title, { clientX: 450, clientY: 280, buttons: 1 });
      fireEvent.lostPointerCapture(title);
      fireEvent.pointerMove(title, { clientX: 300, clientY: 100, buttons: 1 });

      const moved = {
        right: DEFAULT_ASSISTANT_POSITION.right + 50,
        bottom: DEFAULT_ASSISTANT_POSITION.bottom + 20
      };
      expect(storedPositions()).toEqual({ panel: moved });
      expect(panel).toHaveStyle({ right: `${moved.right}px`, bottom: `${moved.bottom}px` });
    });

    // the pointer events of an element that captured the pointer come to it, wherever the pointer is
    const withPointerCapture = (check: (captured: { element: Element; pointerId: number }[]) => void) => {
      const captured: { element: Element; pointerId: number }[] = [];
      (Element.prototype as any).setPointerCapture = function setPointerCapture(pointerId: number) {
        captured.push({ element: this, pointerId });
      };
      try {
        check(captured);
      } finally {
        delete (Element.prototype as any).setPointerCapture;
      }
    };

    it("follows a quick drag whose first move is outside the header already", () => withPointerCapture(captured => {
      const panel = openPanel();
      const title = within(panel).getByRole("heading", { name: /onCourse Assistant/ });

      fireEvent.pointerDown(title, { clientX: 500, clientY: 300, buttons: 1, pointerId: 7 });

      // captured from the press on, not from the first move over the header
      expect(captured).toEqual([{ element: title.parentElement, pointerId: 7 }]);
      const header = captured[0].element;
      fireEvent.pointerMove(header, { clientX: 300, clientY: 200, buttons: 1, pointerId: 7 });
      fireEvent.pointerUp(header, { clientX: 300, clientY: 200, pointerId: 7 });

      expect(storedPositions()).toEqual({
        panel: { right: DEFAULT_ASSISTANT_POSITION.right + 200, bottom: DEFAULT_ASSISTANT_POSITION.bottom + 100 }
      });
    }));

    it("doesn't follow a pointer without a pressed button when the release was missed", () => {
      const panel = openPanel();
      const title = within(panel).getByRole("heading", { name: /onCourse Assistant/ });
      const { right, bottom } = panel.style;

      fireEvent.pointerDown(title, { clientX: 500, clientY: 300, buttons: 1 });
      // the release never came to the header, then the pointer passes over it
      fireEvent.pointerMove(title, { clientX: 300, clientY: 200, buttons: 0 });
      fireEvent.pointerMove(title, { clientX: 250, clientY: 150, buttons: 1 });

      expect(panel.style.right).toBe(right);
      expect(panel.style.bottom).toBe(bottom);
      expect(storedPositions()).toBeNull();
    });

    it("doesn't resize the panel with a pointer without a pressed button when the release was missed", () => {
      const panel = openPanel();
      const handle = panel.querySelector("[data-resize-handle='left']");

      fireEvent.pointerDown(handle, { clientX: 500, clientY: 300, buttons: 1 });
      fireEvent.pointerMove(handle, { clientX: 100, clientY: 300, buttons: 0 });
      fireEvent.pointerMove(handle, { clientX: 50, clientY: 300, buttons: 1 });

      expect(panel.style.width).toBe("");
      expect(storedPositions()).toBeNull();
    });

    describe("with the Larger size", () => {
      const compactPosition = {
        right: `${DEFAULT_ASSISTANT_POSITION.right}px`, bottom: `${DEFAULT_ASSISTANT_POSITION.bottom}px`
      };

      it("goes back to where it was with the Compact size, also when it is opened again meanwhile", async () => {
        const panel = openPanel();
        expect(panel).toHaveStyle(compactPosition);

        fireEvent.click(within(panel).getByRole("button", { name: "Larger size" }));
        // moved down to stay inside jsdom's window, 1024 x 768
        expect(panel).toHaveStyle({ bottom: `${ASSISTANT_EDGE_MARGIN}px` });

        fireEvent.click(within(panel).getByRole("button", { name: "Close" }));
        fireEvent.click(await screen.findByRole("button", { name: "Ask onCourse AI" }));
        const opened = screen.getByRole("dialog", { name: /onCourse Assistant/ });
        fireEvent.click(within(opened).getByRole("button", { name: "Compact size" }));

        expect(opened).toHaveStyle(compactPosition);
      });

      it("stays where the user dragged it with the Compact size", () => {
        const panel = openPanel();
        fireEvent.click(within(panel).getByRole("button", { name: "Larger size" }));

        const title = within(panel).getByRole("heading", { name: /onCourse Assistant/ });
        fireEvent.pointerDown(title, { clientX: 500, clientY: 300 });
        fireEvent.pointerMove(title, { clientX: 400, clientY: 300, buttons: 1 });
        fireEvent.pointerUp(title, { clientX: 400, clientY: 300 });
        fireEvent.click(within(panel).getByRole("button", { name: "Compact size" }));

        expect(panel).toHaveStyle({
          right: `${DEFAULT_ASSISTANT_POSITION.right + 100}px`, bottom: `${ASSISTANT_EDGE_MARGIN}px`
        });
      });
    });

    describe("while the panel collapses", () => {
      beforeEach(() => {
        // the panel stays until its collapse animation ends, which it doesn't here
        (Element.prototype as any).animate = () => ({ onfinish: null, cancel: jest.fn() });
      });

      afterEach(() => {
        delete (Element.prototype as any).animate;
      });

      it("ends a drag of the panel that starts collapsing where the panel was moved to", () => {
        const panel = openPanel();
        const title = within(panel).getByRole("heading", { name: /onCourse Assistant/ });

        fireEvent.pointerDown(title, { clientX: 500, clientY: 300 });
        fireEvent.pointerMove(title, { clientX: 450, clientY: 280, buttons: 1 });
        fireEvent.keyDown(input(), { key: "Escape" });

        const moved = {
          right: DEFAULT_ASSISTANT_POSITION.right + 50,
          bottom: DEFAULT_ASSISTANT_POSITION.bottom + 20
        };
        expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBe(panel);
        expect(storedPositions()).toEqual({ panel: moved });

        // opened again before it has collapsed, the pointer that dragged it doesn't move it any more
        act(() => {
          TestStore.dispatch(setAssistantOpen(true));
        });
        fireEvent.pointerMove(title, { clientX: 300, clientY: 100, buttons: 1 });

        expect(panel).toHaveStyle({ right: `${moved.right}px`, bottom: `${moved.bottom}px` });
      });
    });
  });

  describe("where the browser animates", () => {
    const animations: {
      element: Element;
      keyframes: Keyframe[];
      animation: { onfinish: () => void; cancel: jest.Mock };
    }[] = [];

    beforeEach(() => {
      animations.length = 0;
      (Element.prototype as any).animate = function animate(keyframes: Keyframe[]) {
        const animation = { onfinish: null, cancel: jest.fn() };
        animations.push({ element: this, keyframes, animation });
        return animation;
      };
    });

    afterEach(() => {
      delete (Element.prototype as any).animate;
    });

    const panelAnimations = () => animations.filter(({ element }) => element.id === ASSISTANT_PANEL_ID);

    it("grows the panel out of the button and collapses it back before showing the button", async () => {
      const panel = openPanel();
      expect(panelAnimations()).toHaveLength(1);

      fireEvent.click(within(panel).getByRole("button", { name: "Close" }));

      // still there while it collapses
      expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBe(panel);
      expect(screen.queryByRole("button", { name: "Ask onCourse AI" })).not.toBeInTheDocument();

      act(() => panelAnimations()[1].animation.onfinish());

      expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
      await waitFor(() => expect(screen.getByRole("button", { name: "Ask onCourse AI" })).toHaveFocus());
    });

    it("stays open when it is opened again while it collapses", () => {
      openPanel();
      fireEvent.keyDown(input(), { key: "Escape" });
      const collapse = panelAnimations()[1].animation;

      act(() => {
        TestStore.dispatch(setAssistantOpen(true));
      });

      expect(collapse.cancel).toHaveBeenCalled();
      expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBeInTheDocument();
    });

    describe("in a window resized while the panel is open", () => {
      const { innerWidth, innerHeight } = window;

      const resizeWindow = (width: number, height: number) => {
        Object.defineProperty(window, "innerWidth", { configurable: true, writable: true, value: width });
        Object.defineProperty(window, "innerHeight", { configurable: true, writable: true, value: height });
      };

      afterEach(() => {
        resizeWindow(innerWidth, innerHeight);
      });

      it("collapses the panel into the button where it is in the resized window", () => {
        openPanel();
        resizeWindow(800, 600);

        fireEvent.keyDown(input(), { key: "Escape" });

        // the panel has no size in jsdom, so the collapse ends moved by the button's box from the panel's corner
        const button = {
          left: 800 - DEFAULT_ASSISTANT_BUTTON_POSITION.right - ASSISTANT_BUTTON_SIZE,
          top: 600 - DEFAULT_ASSISTANT_BUTTON_POSITION.bottom - ASSISTANT_BUTTON_SIZE
        };
        const { keyframes } = panelAnimations()[1];
        expect(keyframes[keyframes.length - 1].transform)
          .toMatch(new RegExp(`^translate\\(${button.left}px, ${button.top}px\\)`));
      });
    });
  });

  describe("links", () => {
    const UNSAVED_FORM = "AssistantLinkTestForm";

    // a screen with a form that guards leaving it with unsaved changes (RouteChangeConfirm), and the confirm it asks with
    const ScreenWithForm = () => {
      const dirty = useAppSelector(state => isDirty(UNSAVED_FORM)(state));
      return (
        <>
          <RouteChangeConfirm form={UNSAVED_FORM} when={dirty} />
          <ConfirmProvider />
        </>
      );
    };

    beforeEach(() => {
      // the router of the test starts on the location of the window
      window.history.pushState({}, "", "/class");
    });

    afterEach(() => {
      act(() => {
        TestStore.dispatch(destroy(UNSAVED_FORM));
        TestStore.dispatch(closeConfirm());
        TestStore.dispatch(setNextLocation(""));
      });
    });

    const askForRefund = async () => {
      const panel = openPanel(<ScreenWithForm />);
      fireEvent.change(input(), { target: { value: "Refund Invoice 304" } });
      fireEvent.keyDown(input(), { key: "Enter" });
      await waitFor(() => expect(within(panel).getByText(MOCK_REFUND_REPLY)).toBeInTheDocument());
      return panel;
    };

    it("shows the link under the reply as an IN-LINK card", async () => {
      const panel = await askForRefund();

      const link = within(panel).getByRole("link", { name: /Open refund for Invoice 304/ });
      expect(within(screen.getByRole("group", { name: "Links from the onCourse Assistant" })).getByRole("link")).toBe(link);
      expect(link).toHaveTextContent("IN-LINK");
      expect(link).toHaveTextContent("Open refund for Invoice 304 →");
      expect(link).toHaveTextContent("This chat stays open");
      expect(link).toHaveAttribute("href", "/paymentOut/new?invoiceId=304");
    });

    it("opens the prefilled screen in the app, and the panel stays open with the conversation", async () => {
      const panel = await askForRefund();

      fireEvent.click(within(panel).getByRole("link", { name: /Open refund for Invoice 304/ }));

      // the router navigated, without a reload
      expect(getLocation().pathname).toBe("/paymentOut/new");
      expect(getLocation().search).toBe("?invoiceId=304");
      expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBe(panel);
      expect(within(panel).getByText("Refund Invoice 304")).toBeInTheDocument();
      expect(within(panel).getByText(MOCK_REFUND_REPLY)).toBeInTheDocument();
      expect(TestStore.getState().assistant.open).toBe(true);
      expect(TestStore.getState().assistant.prefill).toEqual({
        pathname: "/paymentOut/new", screen: "refund", fields: ["payeeName", "invoices", "amount"]
      });
    });

    const REFUND_ROUTE = "/paymentOut/new?invoiceId=304";

    const followRefundLink = (panel: HTMLElement) => fireEvent.click(
      within(panel).getByRole("link", { name: /Open refund for Invoice 304/ })
    );

    /**
     * Leaves unsaved changes in the form of the screen: RouteChangeConfirm then asks the user about leaving for another
     * path.
     *
     * @return what the user chooses in the confirm it shows
     */
    const unsavedChanges = () => {
      act(() => {
        TestStore.dispatch(initialize(UNSAVED_FORM, { notes: "" }));
        TestStore.dispatch(change(UNSAVED_FORM, "notes", "Call back on Monday"));
      });
      const asked = () => screen.getByText("You have unsaved changes. Do you want to leave this page and discard them?");
      return {
        asked,
        leave: () => fireEvent.click(screen.getByRole("button", { name: "DISCARD CHANGES" })),
        stay: () => fireEvent.keyDown(asked(), { key: "Escape" })
      };
    };

    const linksOpened = () => TestStore.getState().assistant.linksOpened;

    it("opens the prefilled screen once the user confirms leaving a screen with unsaved changes", async () => {
      const panel = await askForRefund();
      const opened = linksOpened();
      const changes = unsavedChanges();
      followRefundLink(panel);

      expect(changes.asked()).toBeInTheDocument();
      expect(TestStore.getState().nextLocation).toBe(REFUND_ROUTE);
      expect(getLocation().pathname).toBe("/class");
      expect(linksOpened()).toBe(opened);

      changes.leave();

      expect(getLocation().pathname).toBe("/paymentOut/new");
      expect(getLocation().search).toBe("?invoiceId=304");
      expect(linksOpened()).toBe(opened + 1);
      expect(TestStore.getState().assistant.prefill).toEqual({
        pathname: "/paymentOut/new", screen: "refund", fields: ["payeeName", "invoices", "amount"]
      });
      // once the confirm has gone, which hides the rest of the page while it is shown
      await waitFor(() => expect(screen.queryByRole("heading", { name: "Are you sure?" })).not.toBeInTheDocument());
      expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBe(panel);
    });

    it("opens nothing when the user stays on a screen with unsaved changes, also when they go there later", async () => {
      const panel = await askForRefund();
      const opened = linksOpened();
      const changes = unsavedChanges();
      followRefundLink(panel);

      changes.stay();

      expect(TestStore.getState().nextLocation).toBeFalsy();
      expect(getLocation().pathname).toBe("/class");

      act(() => {
        TestStore.dispatch(destroy(UNSAVED_FORM));
      });
      act(() => {
        navigate(REFUND_ROUTE);
      });

      expect(getLocation().search).toBe("?invoiceId=304");
      expect(linksOpened()).toBe(opened);
      expect(TestStore.getState().assistant.prefill).toBeNull();
    });

    describe("from an edit view with unsaved changes", () => {
      const editViewChanged = () => act(() => {
        TestStore.dispatch(initialize(LIST_EDIT_VIEW_FORM_NAME, { privateNotes: "Paid by card" }));
        TestStore.dispatch(change(LIST_EDIT_VIEW_FORM_NAME, "privateNotes", "Paid by card, receipt sent"));
      });

      const askedToDiscard = () => screen.queryByRole("button", { name: "DISCARD CHANGES" });

      afterEach(() => {
        act(() => {
          TestStore.dispatch(destroy(LIST_EDIT_VIEW_FORM_NAME));
        });
      });

      it("asks first, and opens nothing when the user keeps the changes", async () => {
        const panel = await askForRefund();
        const opened = linksOpened();
        editViewChanged();

        followRefundLink(panel);

        expect(askedToDiscard()).toBeInTheDocument();
        expect(screen.getByText("You have unsaved changes. Do you want to discard them and proceed?")).toBeInTheDocument();
        expect(getLocation().pathname).toBe("/class");

        fireEvent.click(screen.getByRole("button", { name: "Cancel" }));

        expect(TestStore.getState().confirm.open).toBe(false);
        expect(getLocation().pathname).toBe("/class");
        expect(linksOpened()).toBe(opened);
        expect(isDirty(LIST_EDIT_VIEW_FORM_NAME)(TestStore.getState())).toBe(true);
        // nor later
        act(() => {
          navigate(REFUND_ROUTE);
        });
        expect(linksOpened()).toBe(opened);
      });

      it("opens the prefilled screen when the user discards the changes", async () => {
        const panel = await askForRefund();
        const opened = linksOpened();
        editViewChanged();

        followRefundLink(panel);
        fireEvent.click(askedToDiscard());

        expect(getLocation().pathname).toBe("/paymentOut/new");
        expect(getLocation().search).toBe("?invoiceId=304");
        expect(isDirty(LIST_EDIT_VIEW_FORM_NAME)(TestStore.getState())).toBe(false);
        expect(linksOpened()).toBe(opened + 1);
        expect(TestStore.getState().assistant.prefill).toEqual(expect.objectContaining({ screen: "refund" }));
      });

      it("doesn't ask when the edit view has no changes", async () => {
        const panel = await askForRefund();
        const opened = linksOpened();
        act(() => {
          TestStore.dispatch(initialize(LIST_EDIT_VIEW_FORM_NAME, { privateNotes: "Paid by card" }));
        });

        followRefundLink(panel);

        expect(askedToDiscard()).not.toBeInTheDocument();
        expect(TestStore.getState().confirm.open).toBe(false);
        expect(getLocation().search).toBe("?invoiceId=304");
        expect(linksOpened()).toBe(opened + 1);
      });
    });

    // RouteChangeConfirm asks only when the path changes: the link asks itself, or the screen would be shown afresh
    // and its changes lost
    describe("to the screen shown, with unsaved changes", () => {
      const discardAndProceed = "You have unsaved changes. Do you want to discard them and proceed?";

      const askOnRefundScreen = async () => {
        const panel = await askForRefund();
        act(() => {
          navigate("/paymentOut/new");
        });
        unsavedChanges();
        return panel;
      };

      it("asks first, and opens nothing when the user keeps the changes", async () => {
        const panel = await askOnRefundScreen();
        const opened = linksOpened();

        followRefundLink(panel);

        expect(screen.getByText(discardAndProceed)).toBeInTheDocument();
        expect(getLocation().search).toBe("");

        fireEvent.click(screen.getByRole("button", { name: "Cancel" }));

        expect(TestStore.getState().confirm.open).toBe(false);
        expect(getLocation().pathname).toBe("/paymentOut/new");
        expect(getLocation().search).toBe("");
        expect(isDirty(UNSAVED_FORM)(TestStore.getState())).toBe(true);
        expect(linksOpened()).toBe(opened);
      });

      it("opens the prefilled screen when the user discards the changes", async () => {
        const panel = await askOnRefundScreen();
        const opened = linksOpened();

        followRefundLink(panel);
        fireEvent.click(screen.getByRole("button", { name: "DISCARD CHANGES" }));

        expect(getLocation().pathname).toBe("/paymentOut/new");
        expect(getLocation().search).toBe("?invoiceId=304");
        expect(isDirty(UNSAVED_FORM)(TestStore.getState())).toBe(false);
        expect(linksOpened()).toBe(opened + 1);
        expect(TestStore.getState().assistant.prefill).toEqual(expect.objectContaining({ screen: "refund" }));
      });

      it("doesn't ask when the changes are on another screen's path", async () => {
        const panel = await askForRefund();
        unsavedChanges();

        followRefundLink(panel);

        // RouteChangeConfirm asks, as for any other path
        expect(screen.queryByText(discardAndProceed)).not.toBeInTheDocument();
        expect(screen.getByText("You have unsaved changes. Do you want to leave this page and discard them?"))
          .toBeInTheDocument();
      });
    });

    it("stops waiting after a while", async () => {
      const panel = await askForRefund();
      const opened = linksOpened();
      jest.useFakeTimers();
      try {
        const changes = unsavedChanges();
        followRefundLink(panel);

        act(() => {
          jest.advanceTimersByTime(LINK_WAIT_MS);
        });
        changes.leave();

        expect(getLocation().search).toBe("?invoiceId=304");
        expect(linksOpened()).toBe(opened);
      } finally {
        jest.useRealTimers();
      }
    });

    it("stays open when the user moves to another page, and stops marking the prefilled fields", async () => {
      const panel = await askForRefund();
      fireEvent.click(within(panel).getByRole("link", { name: /Open refund for Invoice 304/ }));

      act(() => {
        navigate("/contact");
      });

      expect(screen.getByRole("dialog", { name: /onCourse Assistant/ })).toBe(panel);
      expect(within(panel).getByText(MOCK_REFUND_REPLY)).toBeInTheDocument();
      expect(TestStore.getState().assistant.prefill).toBeNull();
    });
  });
});

describe("Scrolling of the assistant's conversation", () => {
  const PROMPT_TOP = 240;
  const SCROLL_HEIGHT = 2000;
  const originalOffsetTop = Object.getOwnPropertyDescriptor(HTMLElement.prototype, "offsetTop");

  beforeEach(() => {
    // the conversation lives in the shared test store, start each test without one
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    // jsdom has no layout: the user's message is put where a long conversation would have it
    Object.defineProperty(HTMLElement.prototype, "offsetTop", {
      configurable: true,
      get() {
        return this.textContent === "Tell me everything" ? PROMPT_TOP : 0;
      }
    });
  });

  afterEach(() => {
    Object.defineProperty(HTMLElement.prototype, "offsetTop", originalOffsetTop);
  });

  // what the panel scrolls its conversation to, in order
  const recordScrolls = (panel: HTMLElement): number[] => {
    const body = within(panel).getByRole("log").parentElement;
    const scrolls: number[] = [];
    Object.defineProperty(body, "scrollHeight", { configurable: true, get: () => SCROLL_HEIGHT });
    Object.defineProperty(body, "scrollTop", {
      configurable: true,
      get: () => scrolls[scrolls.length - 1] || 0,
      set: value => scrolls.push(value)
    });
    return scrolls;
  };

  it("shows the user's message at the bottom, then the reply from its start under that message", async () => {
    const panel = openPanel();
    const scrolls = recordScrolls(panel);
    const padding = parseFloat(getComputedStyle(within(panel).getByRole("log").parentElement).paddingTop) || 0;

    fireEvent.change(input(), { target: { value: "Tell me everything" } });
    fireEvent.keyDown(input(), { key: "Enter" });

    await waitFor(() => expect(within(panel).getByText("Mock reply to: Tell me everything")).toBeInTheDocument());
    expect(scrolls).toContain(SCROLL_HEIGHT);
    await waitFor(() => expect(scrolls[scrolls.length - 1]).toBe(PROMPT_TOP - padding));
  });
});

describe("Feedback on the assistant's replies", () => {
  const FEEDBACK_URL = "/v1/assistant/feedback";

  const postedFeedback = () => mockedAPI.api.history.post
    .filter(request => request.url === FEEDBACK_URL)
    .map(request => JSON.parse(request.data));

  const askAndWaitForReply = async () => {
    const panel = openPanel();
    fireEvent.change(input(), { target: { value: "hi" } });
    fireEvent.keyDown(input(), { key: "Enter" });
    await waitFor(() => expect(within(panel).getByText("Mock reply to: hi")).toBeInTheDocument());
    return panel;
  };

  beforeEach(() => {
    // the conversation lives in the shared test store, start each test without one
    TestStore.dispatch({ type: GET_IS_LOGGED_FULFILLED, payload: false });
    mockedAPI.api.resetHistory();
  });

  it("rates a reply with thumbs up and an optional comment", async () => {
    const panel = await askAndWaitForReply();

    fireEvent.click(within(panel).getByRole("button", { name: "Helpful" }));

    await waitFor(() => expect(postedFeedback()).toEqual([{ replyId: expect.any(Number), rating: "up" }]));
    expect(within(panel).getByRole("button", { name: "Helpful" })).toHaveAttribute("aria-pressed", "true");

    fireEvent.change(within(panel).getByRole("textbox", { name: "Comment on this reply" }), { target: { value: "Spot on" } });
    fireEvent.click(within(panel).getByRole("button", { name: "Send comment" }));

    await waitFor(() => expect(postedFeedback()[1]).toEqual(expect.objectContaining({ rating: "up", comment: "Spot on" })));
    expect(within(panel).getByText("Thanks for your feedback")).toBeInTheDocument();
    expect(within(panel).queryByRole("textbox", { name: "Comment on this reply" })).not.toBeInTheDocument();
  });

  it("rates a reply with thumbs down and skips the comment", async () => {
    const panel = await askAndWaitForReply();

    fireEvent.click(within(panel).getByRole("button", { name: "Not helpful" }));
    fireEvent.click(within(panel).getByRole("button", { name: "Skip" }));

    await waitFor(() => expect(postedFeedback()).toEqual([{ replyId: expect.any(Number), rating: "down" }]));
    expect(within(panel).getByText("Thanks for your feedback")).toBeInTheDocument();
    expect(within(panel).queryByRole("textbox", { name: "Comment on this reply" })).not.toBeInTheDocument();
  });

  it("sends a rating without a comment, as the comment is optional", async () => {
    const panel = await askAndWaitForReply();

    fireEvent.click(within(panel).getByRole("button", { name: "Not helpful" }));
    const send = within(panel).getByRole("button", { name: "Send comment" });
    expect(send).toBeEnabled();
    fireEvent.click(send);

    // the rating was saved when the user rated: an empty comment isn't sent
    await waitFor(() => expect(postedFeedback()).toEqual([{ replyId: expect.any(Number), rating: "down" }]));
    expect(within(panel).getByText("Thanks for your feedback")).toBeInTheDocument();
    expect(within(panel).queryByRole("textbox", { name: "Comment on this reply" })).not.toBeInTheDocument();
  });
});
