/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { LSGetItem } from '../../../common/utils/storage';
import { APP_BAR_HEIGHT } from '../../../constants/Config';
import {
  ASSISTANT_BUTTON_SIZE,
  ASSISTANT_EDGE_MARGIN,
  ASSISTANT_PANEL_LARGE_SIZE,
  ASSISTANT_PANEL_MIN_HEIGHT,
  ASSISTANT_PANEL_MIN_WIDTH,
  ASSISTANT_POSITION_STORAGE_KEY
} from '../constants';
import { Box } from './motion';

/**
 * Distances from the right and bottom edges of the window, so the button and the panel stay in their corner
 * when the window is resized.
 */
export interface AssistantPosition {
  right: number;
  bottom: number;
}

export type AssistantDraggable = "button" | "panel";

/**
 * The size the user resized the panel to
 */
export interface AssistantSize {
  width: number;
  height: number;
}

// the panel's size is kept apart from its position, so a drag, which stores the position, keeps it; compactPosition is
// where the panel was before the Larger size moved it to stay inside the window, until the user moves or resizes it
type StoredPositions = Partial<Record<AssistantDraggable, AssistantPosition>> & {
  panelSize?: AssistantSize;
  compactPosition?: AssistantPosition;
};

// above the bottom app bar of lists, so it doesn't cover its buttons
export const DEFAULT_ASSISTANT_POSITION: AssistantPosition = { right: 24, bottom: APP_BAR_HEIGHT + 16 };

// the Save button of a record in the three column view is in the same corner, about 60px high from the app bar with its
// margin (see EditView): the assistant's button is above it
export const DEFAULT_ASSISTANT_BUTTON_POSITION: AssistantPosition = {
  right: DEFAULT_ASSISTANT_POSITION.right,
  bottom: APP_BAR_HEIGHT + 72
};

export const getDefaultPosition = (item: AssistantDraggable): AssistantPosition =>
  (item === "button" ? DEFAULT_ASSISTANT_BUTTON_POSITION : DEFAULT_ASSISTANT_POSITION);

const isPosition = (value: any): value is AssistantPosition =>
  Boolean(value) && Number.isFinite(value.right) && Number.isFinite(value.bottom);

const isSize = (value: any): value is AssistantSize =>
  Boolean(value) && Number.isFinite(value.width) && Number.isFinite(value.height) && value.width > 0 && value.height > 0;

const readPositions = (): StoredPositions => {
  try {
    const stored = JSON.parse(LSGetItem(ASSISTANT_POSITION_STORAGE_KEY));
    return stored && typeof stored === "object" ? stored : {};
  } catch {
    return {};
  }
};

// positions that local storage refused to keep (private mode, full or blocked storage), until the page is reloaded,
// so the button comes back where it was dragged to and the panel collapses into it there. Only a later drag of the same
// element that storage keeps replaces one: a position stored meanwhile by another tab is not seen here, which is
// accepted, as storage that refuses a write rarely starts keeping them again while the page is open
const notStored: StoredPositions = {};

export const getStoredPosition = (item: AssistantDraggable): AssistantPosition => {
  // newer than what local storage still holds
  const position = notStored[item] || readPositions()[item];
  return isPosition(position) ? { right: position.right, bottom: position.bottom } : null;
};

export const storePosition = (item: AssistantDraggable, position: AssistantPosition) => {
  const moved = item === "panel";
  try {
    const stored = { ...readPositions(), [item]: position };
    if (moved) {
      delete stored.compactPosition;
    }
    // not LSSetItem: it swallows the error, and a refused position must be kept in notStored instead
    localStorage.setItem(ASSISTANT_POSITION_STORAGE_KEY, JSON.stringify(stored));
    delete notStored[item];
    if (moved) {
      delete notStored.compactPosition;
    }
  } catch {
    notStored[item] = position;
    if (moved) {
      notStored.compactPosition = null;
    }
  }
};

/**
 * @return the size the user resized the panel to, null while it has its own size
 */
export const getStoredPanelSize = (): AssistantSize => {
  // newer than what local storage still holds, also when the size was cleared
  const size = "panelSize" in notStored ? notStored.panelSize : readPositions().panelSize;
  return isSize(size) ? { width: size.width, height: size.height } : null;
};

/**
 * @return where the panel goes back to with the Compact size, null to stay where it is
 */
export const getCompactPosition = (): AssistantPosition => {
  const position = "compactPosition" in notStored ? notStored.compactPosition : readPositions().compactPosition;
  return isPosition(position) ? { right: position.right, bottom: position.bottom } : null;
};

/**
 * Stores the size the user resized the panel to, or null to give the panel its own size again
 *
 * @param compactPosition where the Compact size takes the panel back to, when the Larger size moved it
 */
export const storePanelSize = (size: AssistantSize, compactPosition: AssistantPosition = null) => {
  try {
    const stored = readPositions();
    delete stored.panelSize;
    delete stored.compactPosition;
    if (size) {
      stored.panelSize = { width: size.width, height: size.height };
    }
    if (compactPosition) {
      stored.compactPosition = compactPosition;
    }
    localStorage.setItem(ASSISTANT_POSITION_STORAGE_KEY, JSON.stringify(stored));
    delete notStored.panelSize;
    delete notStored.compactPosition;
  } catch {
    notStored.panelSize = size;
    notStored.compactPosition = compactPosition;
  }
};

const clamp = (value: number, min: number, max: number) => Math.max(min, Math.min(value, Math.max(min, max)));

/**
 * @return the position that keeps an element of the size inside the window
 */
export const clampPosition = (position: AssistantPosition, width: number, height: number): AssistantPosition => ({
  right: clamp(position.right, ASSISTANT_EDGE_MARGIN, window.innerWidth - width - ASSISTANT_EDGE_MARGIN),
  bottom: clamp(position.bottom, ASSISTANT_EDGE_MARGIN, window.innerHeight - height - ASSISTANT_EDGE_MARGIN)
});

/**
 * @return the box in the window of the button as it is when nobody points at it, the square with the icon: at its
 * stored position, kept inside the window as it is now
 */
export const restingButtonBox = (): Box => {
  const { right, bottom } = clampPosition(
    getStoredPosition("button") || DEFAULT_ASSISTANT_BUTTON_POSITION,
    ASSISTANT_BUTTON_SIZE,
    ASSISTANT_BUTTON_SIZE
  );
  return {
    left: window.innerWidth - right - ASSISTANT_BUTTON_SIZE,
    top: window.innerHeight - bottom - ASSISTANT_BUTTON_SIZE,
    width: ASSISTANT_BUTTON_SIZE,
    height: ASSISTANT_BUTTON_SIZE
  };
};

/**
 * @return the size within the panel's minimum and the window: the window wins when it is smaller than the minimum
 */
export const clampPanelSize = (size: AssistantSize): AssistantSize => {
  const maxWidth = Math.max(window.innerWidth - 2 * ASSISTANT_EDGE_MARGIN, 0);
  const maxHeight = Math.max(window.innerHeight - 2 * ASSISTANT_EDGE_MARGIN, 0);
  return {
    width: Math.min(Math.max(size.width, ASSISTANT_PANEL_MIN_WIDTH), maxWidth),
    height: Math.min(Math.max(size.height, ASSISTANT_PANEL_MIN_HEIGHT), maxHeight)
  };
};

/**
 * The panel's place and size in the window
 */
export type AssistantPanelBox = AssistantPosition & AssistantSize;

/**
 * @return the box with its size kept within the panel's minimum and the window, then its position keeping it inside
 * the window
 */
export const clampPanelBox = (box: AssistantPanelBox): AssistantPanelBox => {
  const size = clampPanelSize(box);
  return { ...clampPosition(box, size.width, size.height), ...size };
};

// how much smaller than the Larger size the panel may be and still count as large
const LARGE_SIZE_TOLERANCE = 8;

/**
 * @return the size of the Larger size button: the Larger size, kept inside the window, without making a side smaller
 * than it is
 */
export const enlargedPanelSize = (size: AssistantSize): AssistantSize => clampPanelSize({
  width: Math.max(size?.width || 0, ASSISTANT_PANEL_LARGE_SIZE.width),
  height: Math.max(size?.height || 0, ASSISTANT_PANEL_LARGE_SIZE.height)
});

/**
 * @return true if the panel is about as large as the Larger size, or as the window lets it be, so the size button gives
 * it back its own size; null, the panel's own size, is never large
 */
export const isLargePanelSize = (size: AssistantSize): boolean => {
  if (!size) {
    return false;
  }
  const large = clampPanelSize(ASSISTANT_PANEL_LARGE_SIZE);
  return size.width >= large.width - LARGE_SIZE_TOLERANCE && size.height >= large.height - LARGE_SIZE_TOLERANCE;
};

/**
 * The edges of the panel a resize handle moves
 */
export interface AssistantResizeEdges {
  left?: boolean;
  right?: boolean;
  top?: boolean;
  bottom?: boolean;
}

/**
 * @param from the panel's box when the resize started
 * @param edges the edges the handle moves; the others stay where they are
 * @param dx how far the pointer moved right since the resize started
 * @param dy how far the pointer moved down
 * @return the panel's box with the edges moved by the pointer, no smaller than the panel's minimum and inside the
 * window; the window wins when it is smaller than the minimum
 */
export const resizePanelBox = (from: AssistantPanelBox, edges: AssistantResizeEdges, dx: number, dy: number): AssistantPanelBox => {
  const windowWidth = window.innerWidth;
  const windowHeight = window.innerHeight;
  let right = windowWidth - from.right;
  let bottom = windowHeight - from.bottom;
  let left = right - from.width;
  let top = bottom - from.height;
  if (edges.left) {
    left = Math.max(ASSISTANT_EDGE_MARGIN, Math.min(left + dx, right - ASSISTANT_PANEL_MIN_WIDTH));
  }
  if (edges.right) {
    right = Math.min(windowWidth - ASSISTANT_EDGE_MARGIN, Math.max(right + dx, left + ASSISTANT_PANEL_MIN_WIDTH));
  }
  if (edges.top) {
    top = Math.max(ASSISTANT_EDGE_MARGIN, Math.min(top + dy, bottom - ASSISTANT_PANEL_MIN_HEIGHT));
  }
  if (edges.bottom) {
    bottom = Math.min(windowHeight - ASSISTANT_EDGE_MARGIN, Math.max(bottom + dy, top + ASSISTANT_PANEL_MIN_HEIGHT));
  }
  return {
    right: windowWidth - right,
    bottom: windowHeight - bottom,
    width: right - left,
    height: bottom - top
  };
};
