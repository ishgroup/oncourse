/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import React, { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { ASSISTANT_PANEL_HEIGHT, ASSISTANT_PANEL_LARGE_SIZE, ASSISTANT_PANEL_WIDTH } from '../constants';
import {
  AssistantPanelBox,
  AssistantPosition,
  AssistantResizeEdges,
  AssistantSize,
  clampPanelSize,
  getStoredPanelSize,
  resizePanelBox,
  storePanelSize
} from './position';

export type AssistantResizeHandle =
  "top" | "right" | "bottom" | "left" | "top-left" | "top-right" | "bottom-left" | "bottom-right";

export const ASSISTANT_RESIZE_HANDLES: AssistantResizeHandle[] = [
  "top", "right", "bottom", "left", "top-left", "top-right", "bottom-left", "bottom-right"
];

// the cursor of each handle, also shown on the whole page while it resizes the panel
export const ASSISTANT_RESIZE_CURSORS: Record<AssistantResizeHandle, string> = {
  top: "ns-resize",
  bottom: "ns-resize",
  left: "ew-resize",
  right: "ew-resize",
  "top-left": "nwse-resize",
  "bottom-right": "nwse-resize",
  "top-right": "nesw-resize",
  "bottom-left": "nesw-resize"
};

const edgesOf = (handle: AssistantResizeHandle): AssistantResizeEdges => ({
  top: handle.startsWith("top"),
  bottom: handle.startsWith("bottom"),
  left: handle.endsWith("left"),
  right: handle.endsWith("right")
});

interface Resize {
  pointerId: number;
  x: number;
  y: number;
  handle: AssistantResizeHandle;
  from: AssistantPanelBox;
  last: AssistantPanelBox;
}

/**
 * Lets the user resize the onCourse Assistant's panel by its edges and corners, with the mouse or a finger. The size is
 * kept inside the window, also when it is resized, and stored in local storage, next to the panel's position, when a
 * resize ends. Until the user resizes it, the panel has its own size.
 *
 * @param elementRef the panel, measured when a resize starts
 * @param position the panel's position, as useDraggable keeps it inside the window
 * @param moveTo moves the panel, as its right and bottom edges are its position
 * @param disabled true while the panel can't be resized, e.g. while it takes the whole width or collapses; it also ends
 * a resize in progress
 * @return the size, null for the panel's own one, whether it is being resized, the pointer handlers of each handle,
 * whether the panel is larger than its own size, and toggleLarge, which switches between the Larger size and its own
 */
export const useResizable = (
  elementRef: React.RefObject<HTMLElement>,
  position: AssistantPosition,
  moveTo: (position: AssistantPosition, store?: boolean) => void,
  disabled = false
) => {
  // read before the first layout, which the panel's opening animation measures
  const [size, setSize] = useState<AssistantSize>(() => getStoredPanelSize());
  const [resizing, setResizing] = useState<AssistantResizeHandle>(null);
  const [, setWindowSize] = useState<AssistantSize>(null);
  const resize = useRef<Resize>(null);

  // the size is kept inside the window as it is now
  useEffect(() => {
    const onWindowResize = () => setWindowSize({ width: window.innerWidth, height: window.innerHeight });
    window.addEventListener("resize", onWindowResize);
    return () => window.removeEventListener("resize", onWindowResize);
  }, []);

  // no text is selected and the cursor stays the handle's while the pointer is anywhere on the page
  useEffect(() => {
    if (!resizing) {
      return undefined;
    }
    const { style } = document.body;
    const before = { userSelect: style.userSelect, cursor: style.cursor };
    style.userSelect = "none";
    style.cursor = ASSISTANT_RESIZE_CURSORS[resizing];
    return () => {
      style.userSelect = before.userSelect;
      style.cursor = before.cursor;
    };
  }, [resizing]);

  const current = size ? clampPanelSize(size) : null;

  const endResize = () => {
    const started = resize.current;
    if (!started) {
      return;
    }
    resize.current = null;
    setResizing(null);
    const { last, from } = started;
    if (last !== from) {
      storePanelSize({ width: last.width, height: last.height });
      if (last.right !== from.right || last.bottom !== from.bottom) {
        moveTo({ right: last.right, bottom: last.bottom }, true);
      }
    }
  };

  useLayoutEffect(() => {
    if (disabled) {
      endResize();
    }
  }, [disabled]);

  const handlers = (handle: AssistantResizeHandle) => (disabled ? {} : {
    onPointerDown: (e: React.PointerEvent<HTMLElement>) => {
      const element = elementRef.current;
      if (!element || e.button !== 0 || !e.isPrimary) {
        return;
      }
      // the handles are in the panel, over its header: they never start a drag of the panel
      e.preventDefault();
      e.stopPropagation();
      const from = {
        right: position.right,
        bottom: position.bottom,
        width: element.offsetWidth,
        height: element.offsetHeight
      };
      resize.current = { pointerId: e.pointerId, x: e.clientX, y: e.clientY, handle, from, last: from };
      setResizing(handle);
      try {
        e.currentTarget.setPointerCapture?.(e.pointerId);
      } catch {
        // the pointer is gone already, the resize ends with its next event
      }
    },
    onPointerMove: (e: React.PointerEvent<HTMLElement>) => {
      const started = resize.current;
      if (!started || started.pointerId !== e.pointerId) {
        return;
      }
      const box = resizePanelBox(started.from, edgesOf(started.handle), e.clientX - started.x, e.clientY - started.y);
      started.last = box;
      setSize({ width: box.width, height: box.height });
      if (box.right !== started.from.right || box.bottom !== started.from.bottom) {
        moveTo({ right: box.right, bottom: box.bottom });
      }
    },
    onPointerUp: (e: React.PointerEvent<HTMLElement>) => {
      if (resize.current?.pointerId === e.pointerId) {
        endResize();
      }
    },
    onPointerCancel: (e: React.PointerEvent<HTMLElement>) => {
      if (resize.current?.pointerId === e.pointerId) {
        endResize();
      }
    },
    onLostPointerCapture: (e: React.PointerEvent<HTMLElement>) => {
      if (resize.current?.pointerId === e.pointerId) {
        endResize();
      }
    }
  });

  // larger than the panel's own size, which the size button then gives back
  const large = Boolean(current) && (current.width > ASSISTANT_PANEL_WIDTH || current.height > ASSISTANT_PANEL_HEIGHT);

  const toggleLarge = () => {
    const next = large ? null : clampPanelSize(ASSISTANT_PANEL_LARGE_SIZE);
    setSize(next);
    storePanelSize(next);
  };

  return {
    size: current,
    resizing,
    large,
    toggleLarge,
    handlers
  };
};
