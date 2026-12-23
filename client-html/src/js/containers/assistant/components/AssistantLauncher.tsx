/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import React, { useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useAppDispatch, useAppSelector } from '../../../common/utils/hooks/redux';
import { ASSISTANT_AVAILABLE_KEY } from '../../../constants/Config';
import { getLocation, subscribeToRouter } from '../../../constants/Navigation';
import { clearAssistantPrefill, getAssistantConversation, setAssistantOpen } from '../actions';
import { samePath, stopWaitingForLink } from '../utils/links';
import { MorphSource, morphSourceOf } from '../utils/motion';
import { restingButtonBox } from '../utils/position';
import AssistantButton from './AssistantButton';
import { getAssistantHost } from './AssistantHost';
import AssistantPanel from './AssistantPanel';

const AssistantLauncher = () => {
  const dispatch = useAppDispatch();

  const available = useAppSelector(state => state.userPreferences[ASSISTANT_AVAILABLE_KEY] === "true");
  const open = useAppSelector(state => state.assistant.open);
  const prefilledPath = useAppSelector(state => state.assistant.prefill?.pathname);

  const buttonRef = useRef<HTMLButtonElement>(null);
  // the panel grows out of the button and collapses back into it
  const expandFrom = useRef<MorphSource>(null);

  // the panel stays until it has collapsed into the button
  const [panelShown, setPanelShown] = useState(open);
  const showPanel = available && (open || panelShown);
  const wasPanelShown = useRef(showPanel);

  useEffect(() => {
    if (!available && open) {
      dispatch(setAssistantOpen(false));
    }
    if (!available) {
      setPanelShown(false);
    }
  }, [available, open]);

  useEffect(() => {
    if (open) {
      setPanelShown(true);
    }
  }, [open]);

  // the conversation is kept on the server for the login session: it is loaded when the app starts and the panel
  // opens, and again when the tab is shown, so a reload or another tab catches up
  const loaded = useRef(false);

  useEffect(() => {
    if (!available) {
      loaded.current = false;
      return;
    }
    // once when the assistant is shown, and whenever the panel opens, but not when it closes
    if (open || !loaded.current) {
      loaded.current = true;
      dispatch(getAssistantConversation());
    }
  }, [available, open]);

  useEffect(() => {
    if (!available) {
      return undefined;
    }
    const onVisibilityChange = () => {
      if (document.visibilityState === "visible") {
        dispatch(getAssistantConversation());
      }
    };
    document.addEventListener("visibilitychange", onVisibilityChange);
    return () => document.removeEventListener("visibilitychange", onVisibilityChange);
  }, [available]);

  // the fields a link prefilled are marked until the user leaves its screen; the panel and the conversation stay
  useEffect(() => {
    if (!prefilledPath) {
      return undefined;
    }
    const left = (pathname: string) => !samePath(pathname, prefilledPath);
    if (left(getLocation().pathname)) {
      dispatch(clearAssistantPrefill());
      return undefined;
    }
    // the router's own location, at once: a link sets the prefill as its screen is shown
    return subscribeToRouter(({ location }) => {
      if (left(location.pathname)) {
        dispatch(clearAssistantPrefill());
      }
    });
  }, [prefilledPath]);

  // the location a screen with unsaved changes asks the user about leaving for (RouteChangeConfirm): when the user
  // stays, it is cleared before any other navigation, and a link that waits to open stops waiting
  const askedToLeaveFor = useAppSelector(state => state.nextLocation);
  const wasAskedToLeave = useRef(Boolean(askedToLeaveFor));

  useEffect(() => {
    if (wasAskedToLeave.current && !askedToLeaveFor) {
      stopWaitingForLink();
    }
    wasAskedToLeave.current = Boolean(askedToLeaveFor);
  }, [askedToLeaveFor]);

  // taken once when the panel starts to collapse, as the window may have been resized since it opened, and kept while
  // it collapses; the button shows only its icon when it comes back, in the colour it had when the panel opened
  const collapseInto = useMemo<MorphSource>(
    () => (open || !expandFrom.current ? null : { ...expandFrom.current, rect: restingButtonBox() }),
    [open]
  );

  useEffect(() => {
    // focus returns to the button once the panel has collapsed into it
    if (wasPanelShown.current && !showPanel) {
      buttonRef.current?.focus();
    }
    wasPanelShown.current = showPanel;
  }, [showPanel]);

  if (!available) {
    return null;
  }

  const openPanel = () => {
    const button = buttonRef.current;
    expandFrom.current = morphSourceOf(button);
    dispatch(setAssistantOpen(true));
  };

  return createPortal(
    showPanel
      ? (
        <AssistantPanel
          onClose={() => dispatch(setAssistantOpen(false))}
          collapsing={!open}
          expandFrom={expandFrom.current}
          collapseInto={collapseInto}
          onCollapsed={() => setPanelShown(false)}
        />
      )
      : <AssistantButton ref={buttonRef} onClick={openPanel} />,
    getAssistantHost()
  );
};

export default AssistantLauncher;
