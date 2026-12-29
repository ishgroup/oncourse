/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import React, { useLayoutEffect, useRef, useState } from 'react';
import {
  AssistantDraggable,
  AssistantPosition,
  clampPosition,
  DEFAULT_ASSISTANT_POSITION,
  getStoredPosition,
  storePosition
} from './position';

// a press that moves less is a click
const DRAG_THRESHOLD = 4;

// controls in the part to drag by keep working as usual
const CONTROLS = "button, a, input, textarea";

interface Size {
  width: number;
  height: number;
}

interface Drag {
  pointerId: number;
  x: number;
  y: number;
  from: AssistantPosition;
  last: AssistantPosition;
  dragging: boolean;
}

/**
 * Lets the user move a fixed element of the onCourse Assistant over the window with the mouse or a finger.
 * The position is kept inside the window, also when it is resized, and stored in local storage when a drag ends.
 *
 * @param item which element it is, each has its own position
 * @param elementRef the element, measured to keep it inside the window
 * @param disabled true to keep the element where it is, it also ends a drag in progress
 * @param fixedSize the size to keep inside the window instead of the element's measured one
 * @return the position, the pointer handlers for the part to drag by, whether it is being dragged, wasDragged,
 * which tells once whether the last press moved the element, so its click isn't a click, and moveTo, which moves the
 * element without a drag, e.g. while its right or bottom edge is resized, and stores the position if asked to
 */
export const useDraggable = (
  item: AssistantDraggable,
  elementRef: React.RefObject<HTMLElement>,
  disabled = false,
  fixedSize: Size = null
) => {
  const [position, setPosition] = useState<AssistantPosition>(() => getStoredPosition(item) || DEFAULT_ASSISTANT_POSITION);
  const [size, setSize] = useState<Size>(null);
  const [dragging, setDragging] = useState(false);
  const drag = useRef<Drag>(null);
  const dragged = useRef(false);

  useLayoutEffect(() => {
    // measured again when the window or the element itself is resized, which also keeps the element inside the window
    const measure = () => {
      const element = elementRef.current;
      if (element) {
        setSize({ width: element.offsetWidth, height: element.offsetHeight });
      }
    };
    measure();
    window.addEventListener("resize", measure);
    // the element must be rendered with the hook's component and stay the same while it is mounted, as the button and
    // the panel are; a fixed size doesn't need it measured, and
    // browsers without ResizeObserver still re-measure on window resizes
    const observer = !fixedSize && elementRef.current && typeof ResizeObserver !== "undefined"
      ? new ResizeObserver(measure)
      : null;
    observer?.observe(elementRef.current);
    return () => {
      window.removeEventListener("resize", measure);
      observer?.disconnect();
    };
  }, []);

  const bounds = fixedSize || size;

  const inWindow = (value: AssistantPosition) => (bounds ? clampPosition(value, bounds.width, bounds.height) : value);

  const current = inWindow(position);

  const onPointerDown = (e: React.PointerEvent<HTMLElement>) => {
    const control = (e.target as Element).closest(CONTROLS);
    if (disabled || e.button !== 0 || !e.isPrimary || (control && control !== e.currentTarget)) {
      return;
    }
    drag.current = { pointerId: e.pointerId, x: e.clientX, y: e.clientY, from: current, last: current, dragging: false };
    dragged.current = false;
    // from the press on, the element gets the moves and the release also when the pointer has left it already, e.g. when
    // a quick first move ends outside the panel's header
    try {
      e.currentTarget.setPointerCapture?.(e.pointerId);
    } catch {
      // the pointer is gone already, the drag ends with its next event
    }
  };

  const endDrag = () => {
    const started = drag.current;
    if (!started) {
      return;
    }
    drag.current = null;
    if (started.dragging) {
      setDragging(false);
      storePosition(item, started.last);
    }
  };

  const onPointerMove = (e: React.PointerEvent<HTMLElement>) => {
    const started = drag.current;
    if (!started || started.pointerId !== e.pointerId) {
      return;
    }
    // no button is pressed any more: the release was missed, and the element doesn't follow a pointer that only passes
    if (e.buttons === 0) {
      endDrag();
      return;
    }
    const dx = e.clientX - started.x;
    const dy = e.clientY - started.y;
    if (!started.dragging) {
      if (Math.abs(dx) < DRAG_THRESHOLD && Math.abs(dy) < DRAG_THRESHOLD) {
        return;
      }
      started.dragging = true;
      dragged.current = true;
      setDragging(true);
    }
    started.last = inWindow({ right: started.from.right - dx, bottom: started.from.bottom - dy });
    setPosition(started.last);
  };

  const onPointerEnd = (e: React.PointerEvent<HTMLElement>) => {
    if (drag.current?.pointerId === e.pointerId) {
      endDrag();
    }
  };

  // the handlers are gone once it is disabled, so a drag in progress ends where the element is, e.g. when the panel
  // starts collapsing while it is dragged
  useLayoutEffect(() => {
    if (disabled) {
      endDrag();
    }
  }, [disabled]);

  const moveTo = (value: AssistantPosition, store = false) => {
    setPosition(value);
    if (store) {
      storePosition(item, value);
    }
  };

  const wasDragged = () => {
    const was = dragged.current;
    dragged.current = false;
    return was;
  };

  return {
    position: current,
    dragging,
    wasDragged,
    moveTo,
    handlers: disabled ? {} : {
      onPointerDown,
      onPointerMove,
      onPointerUp: onPointerEnd,
      onPointerCancel: onPointerEnd,
      // the browser took the pointer away, e.g. when the page lost the focus
      onLostPointerCapture: onPointerEnd
    }
  };
};
