/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  ASSISTANT_BUTTON_SIZE,
  ASSISTANT_EDGE_MARGIN,
  ASSISTANT_POSITION_STORAGE_KEY
} from '../../js/containers/assistant/constants';
import {
  clampPosition,
  DEFAULT_ASSISTANT_POSITION,
  getStoredPosition,
  restingButtonBox,
  storePosition
} from '../../js/containers/assistant/utils/position';

describe("assistant button and panel position", () => {
  afterEach(() => {
    localStorage.removeItem(ASSISTANT_POSITION_STORAGE_KEY);
  });

  it("keeps an element inside the window", () => {
    // jsdom's window is 1024 x 768
    expect(clampPosition({ right: -20, bottom: 5000 }, 44, 44)).toEqual({
      right: ASSISTANT_EDGE_MARGIN,
      bottom: 768 - 44 - ASSISTANT_EDGE_MARGIN
    });
    expect(clampPosition({ right: 5000, bottom: -20 }, 420, 600)).toEqual({
      right: 1024 - 420 - ASSISTANT_EDGE_MARGIN,
      bottom: ASSISTANT_EDGE_MARGIN
    });
    expect(clampPosition({ right: 100, bottom: 200 }, 44, 44)).toEqual({ right: 100, bottom: 200 });
  });

  it("stores the button's and the panel's positions apart", () => {
    storePosition("button", { right: 10, bottom: 20 });
    storePosition("panel", { right: 30, bottom: 40 });
    storePosition("button", { right: 50, bottom: 60 });

    expect(getStoredPosition("button")).toEqual({ right: 50, bottom: 60 });
    expect(getStoredPosition("panel")).toEqual({ right: 30, bottom: 40 });
  });

  it("has no position until one is stored, and ignores a broken one", () => {
    expect(getStoredPosition("button")).toBeNull();

    localStorage.setItem(ASSISTANT_POSITION_STORAGE_KEY, "not json");
    expect(getStoredPosition("button")).toBeNull();

    localStorage.setItem(ASSISTANT_POSITION_STORAGE_KEY, JSON.stringify({ button: { right: "far", bottom: 20 } }));
    expect(getStoredPosition("button")).toBeNull();
  });

  it("remembers a position that local storage refused until it can be stored", () => {
    const refuse = jest.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("QuotaExceededError");
    });
    const error = jest.spyOn(console, "error").mockImplementation(() => undefined);
    try {
      storePosition("button", { right: 10, bottom: 20 });
      expect(getStoredPosition("button")).toEqual({ right: 10, bottom: 20 });
    } finally {
      refuse.mockRestore();
      error.mockRestore();
    }

    // stored again once local storage works, the remembered one is forgotten
    storePosition("button", { right: 30, bottom: 40 });
    localStorage.removeItem(ASSISTANT_POSITION_STORAGE_KEY);
    expect(getStoredPosition("button")).toBeNull();
  });

  describe("the button's square with the icon", () => {
    const { innerWidth, innerHeight } = window;

    afterEach(() => {
      Object.defineProperty(window, "innerWidth", { configurable: true, writable: true, value: innerWidth });
      Object.defineProperty(window, "innerHeight", { configurable: true, writable: true, value: innerHeight });
    });

    it("is at the default position until the button is moved", () => {
      expect(restingButtonBox()).toEqual({
        left: 1024 - DEFAULT_ASSISTANT_POSITION.right - ASSISTANT_BUTTON_SIZE,
        top: 768 - DEFAULT_ASSISTANT_POSITION.bottom - ASSISTANT_BUTTON_SIZE,
        width: ASSISTANT_BUTTON_SIZE,
        height: ASSISTANT_BUTTON_SIZE
      });
    });

    it("is where the button was moved to, inside the window as it is now", () => {
      storePosition("button", { right: 900, bottom: 700 });

      expect(restingButtonBox()).toEqual({
        left: 1024 - 900 - ASSISTANT_BUTTON_SIZE,
        top: 768 - 700 - ASSISTANT_BUTTON_SIZE,
        width: ASSISTANT_BUTTON_SIZE,
        height: ASSISTANT_BUTTON_SIZE
      });

      Object.defineProperty(window, "innerWidth", { configurable: true, writable: true, value: 600 });
      Object.defineProperty(window, "innerHeight", { configurable: true, writable: true, value: 500 });

      expect(restingButtonBox()).toEqual({
        left: ASSISTANT_EDGE_MARGIN,
        top: ASSISTANT_EDGE_MARGIN,
        width: ASSISTANT_BUTTON_SIZE,
        height: ASSISTANT_BUTTON_SIZE
      });
    });
  });
});
