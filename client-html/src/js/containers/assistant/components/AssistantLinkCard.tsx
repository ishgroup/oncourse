/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import { alpha } from '@mui/material/styles';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { useAppDispatch } from '../../../common/utils/hooks/redux';
import history from '../../../constants/History';
import { assistantLinkOpened } from '../actions';
import { assistantAppearStyle } from '../utils/motion';

// the look follows the SST-268 mock: an outlined card with an IN-LINK label, the title with an arrow, and a note
const useStyles = makeAppStyles()(theme => ({
  card: {
    ...assistantAppearStyle("bottom left"),
    alignSelf: "flex-start",
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.25),
    maxWidth: "88%",
    padding: theme.spacing(1.25, 2),
    borderRadius: 12,
    textDecoration: "none",
    color: theme.palette.text.primary,
    backgroundColor: theme.palette.background.paper,
    border: `1px solid ${alpha(theme.palette.primary.main, 0.35)}`,
    cursor: "pointer",
    transition: theme.transitions.create(["background-color", "border-color"]),
    "&:hover, &:focus-visible": {
      backgroundColor: alpha(theme.palette.primary.main, 0.05),
      borderColor: theme.palette.primary.main
    },
    "&:focus-visible": {
      outline: `2px solid ${theme.palette.primary.main}`,
      outlineOffset: 2
    }
  },
  label: {
    fontSize: "0.6875rem",
    fontWeight: 700,
    letterSpacing: "0.08em",
    color: theme.palette.primary.main
  },
  title: {
    fontSize: "0.9rem",
    fontWeight: 600,
    lineHeight: 1.4,
    overflowWrap: "anywhere"
  },
  note: {
    fontSize: "0.75rem",
    color: theme.palette.text.secondary
  }
}));

/**
 * @return true if the route is a path inside the app: links never leave onCourse
 */
export const isAppRoute = (route: string): boolean => typeof route === "string" && /^\/(?![/\\])/.test(route);

// stops waiting for the link the user followed last to open
let stopWaiting: () => void = null;

/**
 * Calls back once the app shows the route. A screen with unsaved changes may block leaving it, and ask the user first:
 * the route is then shown only once the user confirms, or never when they stay. Only the link followed last waits.
 */
const onceShown = (route: string, callback: () => void) => {
  stopWaiting?.();
  const unlisten = history.listen(location => {
    unlisten();
    if (stopWaiting === unlisten) {
      stopWaiting = null;
    }
    // any other page the user went to instead ends the wait
    if (`${location.pathname}${location.search}` === route) {
      callback();
    }
  });
  stopWaiting = unlisten;
};

interface Props {
  card: AssistantCard;
  className?: string;
}

/**
 * A link the onCourse Assistant offers under its reply. It opens the record or the prefilled screen in the app,
 * without reloading, and the panel stays open with the conversation.
 */
const AssistantLinkCard = ({ card, className }: Props) => {
  const { classes } = useStyles();
  const dispatch = useAppDispatch();

  if (!isAppRoute(card.route)) {
    return null;
  }

  const onClick = (e: React.MouseEvent<HTMLAnchorElement>) => {
    // a click with a modifier opens it in a new tab or window, as any link
    if (e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) {
      return;
    }
    e.preventDefault();
    // the route first, so that the screen shown afresh reads it; nothing opens while the user stays on the screen
    onceShown(card.route, () => dispatch(assistantLinkOpened(card)));
    history.push(card.route);
  };

  return (
    <a href={card.route} onClick={onClick} className={clsx(classes.card, className)}>
      <span className={classes.label}>{$t("assistant_in_link")}</span>
      <span className={classes.title}>
        {card.title}
        <span aria-hidden="true"> →</span>
      </span>
      <span className={classes.note}>{$t("assistant_chat_stays_open")}</span>
    </a>
  );
};

export default AssistantLinkCard;
