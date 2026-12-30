/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  ASSISTANT_BUTTON_SIZE,
  ASSISTANT_EDGE_MARGIN,
  ASSISTANT_PANEL_LARGE_SIZE,
  ASSISTANT_PANEL_MIN_HEIGHT,
  ASSISTANT_PANEL_MIN_WIDTH,
  ASSISTANT_POSITION_STORAGE_KEY
} from '../../js/containers/assistant/constants';
import {
  clampPanelBox,
  clampPanelSize,
  clampPosition,
  DEFAULT_ASSISTANT_BUTTON_POSITION,
  enlargedPanelSize,
  getStoredPanelSize,
  getStoredPosition,
  isLargePanelSize,
  resizePanelBox,
  restingButtonBox,
  storePanelSize,
  storePosition
} from '../../js/containers/assistant/utils/position';
import { APP_BAR_HEIGHT } from '../../js/constants/Config';

const setWindowSize = (width: number, height: number) => {
  Object.defineProperty(window, "innerWidth", { configurable: true, writable: true, value: width });
  Object.defineProperty(window, "innerHeight", { configurable: true, writable: true, value: height });
};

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
    // an older position local storage did keep
    storePosition("button", { right: 1, bottom: 2 });
    const refuse = jest.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("QuotaExceededError");
    });
    try {
      storePosition("button", { right: 10, bottom: 20 });
      expect(getStoredPosition("button")).toEqual({ right: 10, bottom: 20 });
    } finally {
      refuse.mockRestore();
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
        left: 1024 - DEFAULT_ASSISTANT_BUTTON_POSITION.right - ASSISTANT_BUTTON_SIZE,
        top: 768 - DEFAULT_ASSISTANT_BUTTON_POSITION.bottom - ASSISTANT_BUTTON_SIZE,
        width: ASSISTANT_BUTTON_SIZE,
        height: ASSISTANT_BUTTON_SIZE
      });
    });

    it("is above the Save button of the three column view by default", () => {
      // measured in Chrome: Save ends 60px above the bottom app bar
      expect(DEFAULT_ASSISTANT_BUTTON_POSITION.bottom).toBeGreaterThan(APP_BAR_HEIGHT + 60);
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

  describe("the panel's size", () => {
    const { innerWidth, innerHeight } = window;

    afterEach(() => {
      setWindowSize(innerWidth, innerHeight);
    });

    it("has no size until one is stored, and ignores a broken one", () => {
      expect(getStoredPanelSize()).toBeNull();

      localStorage.setItem(ASSISTANT_POSITION_STORAGE_KEY, "not json");
      expect(getStoredPanelSize()).toBeNull();

      localStorage.setItem(ASSISTANT_POSITION_STORAGE_KEY, JSON.stringify({ panelSize: { width: "wide", height: 500 } }));
      expect(getStoredPanelSize()).toBeNull();

      localStorage.setItem(ASSISTANT_POSITION_STORAGE_KEY, JSON.stringify({ panelSize: { width: 0, height: 500 } }));
      expect(getStoredPanelSize()).toBeNull();
    });

    it("is stored next to the positions, and a drag keeps it", () => {
      storePosition("panel", { right: 30, bottom: 40 });
      storePanelSize({ width: 500, height: 600 });
      storePosition("panel", { right: 50, bottom: 60 });

      expect(getStoredPanelSize()).toEqual({ width: 500, height: 600 });
      expect(getStoredPosition("panel")).toEqual({ right: 50, bottom: 60 });
    });

    it("is cleared, keeping the positions", () => {
      storePosition("button", { right: 10, bottom: 20 });
      storePanelSize({ width: 500, height: 600 });
      storePanelSize(null);

      expect(getStoredPanelSize()).toBeNull();
      expect(getStoredPosition("button")).toEqual({ right: 10, bottom: 20 });
    });

    it("remembers a size that local storage refused until it can be stored", () => {
      storePanelSize({ width: 400, height: 450 });
      const refuse = jest.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
        throw new Error("QuotaExceededError");
      });
      try {
        storePanelSize({ width: 500, height: 600 });
        expect(getStoredPanelSize()).toEqual({ width: 500, height: 600 });
        // cleared, also while local storage still holds the older one
        storePanelSize(null);
        expect(getStoredPanelSize()).toBeNull();
      } finally {
        refuse.mockRestore();
      }

      // stored again once local storage works, the remembered one is forgotten
      storePanelSize({ width: 700, height: 500 });
      expect(getStoredPanelSize()).toEqual({ width: 700, height: 500 });
      localStorage.removeItem(ASSISTANT_POSITION_STORAGE_KEY);
      expect(getStoredPanelSize()).toBeNull();
    });

    it("is kept within its minimum and the window", () => {
      // jsdom's window is 1024 x 768
      expect(clampPanelSize({ width: 500, height: 600 })).toEqual({ width: 500, height: 600 });
      expect(clampPanelSize({ width: 10, height: 10 })).toEqual({
        width: ASSISTANT_PANEL_MIN_WIDTH,
        height: ASSISTANT_PANEL_MIN_HEIGHT
      });
      expect(clampPanelSize({ width: 5000, height: 5000 })).toEqual({
        width: 1024 - 2 * ASSISTANT_EDGE_MARGIN,
        height: 768 - 2 * ASSISTANT_EDGE_MARGIN
      });
    });

    it("fits a window smaller than its minimum", () => {
      setWindowSize(300, 350);

      expect(clampPanelSize({ width: 500, height: 600 })).toEqual({
        width: 300 - 2 * ASSISTANT_EDGE_MARGIN,
        height: 350 - 2 * ASSISTANT_EDGE_MARGIN
      });
    });
  });

  describe("the panel's box and the Larger size", () => {
    const { innerWidth, innerHeight } = window;

    afterEach(() => {
      setWindowSize(innerWidth, innerHeight);
    });

    it("keeps the box inside the window, its size first", () => {
      // jsdom's window is 1024 x 768: the Larger size fits 640 x 752, at the bottom edge
      expect(clampPanelBox({
        right: 50, bottom: 300, ...ASSISTANT_PANEL_LARGE_SIZE
      })).toEqual({
        right: 50, bottom: ASSISTANT_EDGE_MARGIN, width: 640, height: 768 - 2 * ASSISTANT_EDGE_MARGIN
      });
      expect(clampPanelBox({
        right: 900, bottom: 20, width: 500, height: 500
      })).toEqual({
        right: 1024 - 500 - ASSISTANT_EDGE_MARGIN, bottom: 20, width: 500, height: 500
      });
      expect(clampPanelBox({
        right: 24, bottom: 80, width: 420, height: 600
      })).toEqual({
        right: 24, bottom: 80, width: 420, height: 600
      });
    });

    it("enlarges to the Larger size inside the window, without making a side smaller", () => {
      expect(enlargedPanelSize(null)).toEqual({ width: 640, height: 752 });
      expect(enlargedPanelSize({ width: 430, height: 640 })).toEqual({ width: 640, height: 752 });
      expect(enlargedPanelSize({ width: 800, height: 500 })).toEqual({ width: 800, height: 752 });
      expect(enlargedPanelSize({ width: 5000, height: 300 })).toEqual({ width: 1024 - 2 * ASSISTANT_EDGE_MARGIN, height: 752 });
    });

    it("is large only at about the Larger size, or as large as the window lets it be", () => {
      expect(isLargePanelSize(null)).toBe(false);
      expect(isLargePanelSize({ width: 430, height: 640 })).toBe(false);
      expect(isLargePanelSize({ width: 600, height: 752 })).toBe(false);
      expect(isLargePanelSize({ width: 640, height: 752 })).toBe(true);
      expect(isLargePanelSize({ width: 635, height: 745 })).toBe(true);
      expect(isLargePanelSize({ width: 900, height: 760 })).toBe(true);

      setWindowSize(500, 450);
      expect(isLargePanelSize({ width: 484, height: 434 })).toBe(true);
      expect(isLargePanelSize({ width: 420, height: 434 })).toBe(false);
    });
  });

  describe("resizing the panel", () => {
    // 500 x 600 near the bottom right corner of jsdom's 1024 x 768 window: its left edge at 474, its top at 118
    const from = {
      right: 50, bottom: 50, width: 500, height: 600
    };

    it("grows by its left and top edges, keeping its right and bottom ones", () => {
      expect(resizePanelBox(from, { left: true, top: true }, -100, -50)).toEqual({
        right: 50, bottom: 50, width: 600, height: 650
      });
    });

    it("moves its right and bottom edges, which are its position", () => {
      expect(resizePanelBox(from, { right: true, bottom: true }, 20, 30)).toEqual({
        right: 30, bottom: 20, width: 520, height: 630
      });
      expect(resizePanelBox(from, { right: true }, -100, 0)).toEqual({
        right: 150, bottom: 50, width: 400, height: 600
      });
    });

    it("stops at its minimum size", () => {
      expect(resizePanelBox(from, { left: true, top: true }, 1000, 1000)).toEqual({
        right: 50, bottom: 50, width: ASSISTANT_PANEL_MIN_WIDTH, height: ASSISTANT_PANEL_MIN_HEIGHT
      });
      expect(resizePanelBox(from, { right: true, bottom: true }, -1000, -1000)).toEqual({
        right: 1024 - 474 - ASSISTANT_PANEL_MIN_WIDTH,
        bottom: 768 - 118 - ASSISTANT_PANEL_MIN_HEIGHT,
        width: ASSISTANT_PANEL_MIN_WIDTH,
        height: ASSISTANT_PANEL_MIN_HEIGHT
      });
    });

    it("stops at the edges of the window", () => {
      expect(resizePanelBox(from, { left: true, top: true }, -5000, -5000)).toEqual({
        right: 50,
        bottom: 50,
        width: 1024 - 50 - ASSISTANT_EDGE_MARGIN,
        height: 768 - 50 - ASSISTANT_EDGE_MARGIN
      });
      expect(resizePanelBox(from, { right: true, bottom: true }, 5000, 5000)).toEqual({
        right: ASSISTANT_EDGE_MARGIN,
        bottom: ASSISTANT_EDGE_MARGIN,
        width: 500 + 50 - ASSISTANT_EDGE_MARGIN,
        height: 600 + 50 - ASSISTANT_EDGE_MARGIN
      });
    });

    it("keeps the edges it doesn't move", () => {
      expect(resizePanelBox(from, { left: true }, -40, -500)).toEqual({ ...from, width: 540 });
      expect(resizePanelBox(from, { bottom: true }, 500, -40)).toEqual({ ...from, bottom: 90, height: 560 });
    });
  });
});
