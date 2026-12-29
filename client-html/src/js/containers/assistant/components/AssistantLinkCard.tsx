/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import Button from '@mui/material/Button';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { useStore } from 'react-redux';
import { isDirty, reset } from 'redux-form';
import { showConfirm } from '../../../common/actions';
import { LIST_EDIT_VIEW_FORM_NAME } from '../../../common/components/list-view/constants';
import { useAppDispatch } from '../../../common/utils/hooks/redux';
import {
  getLocation, getUnsavedGuardedForms, isNavigationBlocked, navigate
} from '../../../constants/Navigation';
import { State } from '../../../reducers/state';
import { assistantLinkOpened } from '../actions';
import { onceLinkShown, stopWaitingForLink } from '../utils/links';
import { assistantAppearStyle } from '../utils/motion';
import { assistantButtonStyles, assistantColors, assistantLabelStyle } from '../utils/styles';

// the look follows the SST-268 mock: an outlined card with an IN-LINK label, the title with an arrow, and a note
const useStyles = makeAppStyles()(theme => ({
  ...assistantButtonStyles(theme),
  withAction: {
    display: "flex",
    flexDirection: "column",
    alignItems: "flex-start",
    gap: theme.spacing(0.75)
  },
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
    border: `1px solid ${assistantColors(theme).proposalBorder}`,
    cursor: "pointer",
    transition: theme.transitions.create(["background-color", "border-color"]),
    "&:hover, &:focus-visible": {
      backgroundColor: assistantColors(theme).proposal,
      borderColor: assistantColors(theme).accentLine
    },
    "&:focus-visible": {
      outline: `2px solid ${assistantColors(theme).accentLine}`,
      outlineOffset: 2
    }
  },
  label: assistantLabelStyle(theme),
  title: {
    fontSize: "0.9rem",
    fontWeight: 600,
    lineHeight: 1.4,
    overflowWrap: "anywhere"
  },
  note: {
    fontSize: "0.75rem",
    color: assistantColors(theme).mutedText
  }
}));

/**
 * @return true if the route is a path inside the app: links never leave onCourse
 */
export const isAppRoute = (route: string): boolean => typeof route === "string" && /^\/(?![/\\])/.test(route);

/**
 * @return the path of the route, without its query or hash, decoded and without a trailing slash
 */
const pathOf = (route: string): string => {
  const path = route.split(/[?#]/)[0].replace(/\/+$/, "") || "/";
  try {
    return decodeURI(path);
  } catch (e) {
    return path;
  }
};

/**
 * @return true if the link opens a screen with values filled in, not a record as it is
 */
export const isPrefilledLink = (card: AssistantCard): boolean => Boolean(card.screen && card.prefilledFields?.length);

interface Props {
  card: AssistantCard;
  className?: string;
  // a message can't be sent now
  disabled?: boolean;
  // asks for the steps to fill in the screen themselves; absent: the card doesn't offer it
  onShowMeHow?: () => void;
}

/**
 * @return a click handler for a link of the onCourse Assistant: it opens the link's route in the app, without
 * reloading, and the panel stays open with the conversation. A click with a modifier opens it as any link does.
 */
export const useOpenAssistantLink = () => {
  const dispatch = useAppDispatch();
  const store = useStore<State>();

  return (e: React.MouseEvent<HTMLAnchorElement>, card: AssistantCard) => {
    // a click with a modifier opens it in a new tab or window, as any link
    if (e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) {
      return;
    }
    e.preventDefault();
    // a link followed before stops waiting to open
    stopWaitingForLink();

    const open = () => {
      // the route first, so that the screen shown afresh reads it; nothing opens while the user stays on the screen
      onceLinkShown(card.route, () => dispatch(assistantLinkOpened(card)));
      const before = getLocation();
      // a route without loaders is shown at once, or held by RouteChangeConfirm while it asks the user
      navigate(card.route);
      // a screen with unsaved changes refused to be left without asking the user: the link doesn't open, also not later
      if (getLocation() === before && !isNavigationBlocked() && !store.getState().nextLocation) {
        stopWaitingForLink();
      }
    };

    // the edit views of records don't guard leaving them, and the screen a link opens is shown afresh: their unsaved
    // changes would be lost without a word, so the user is asked first, as the list views ask. Other screens with
    // forms guard leaving them themselves (RouteChangeConfirm), but only for another path: a link to the screen shown,
    // with another query, asks here too
    const editViewDirty = isDirty(LIST_EDIT_VIEW_FORM_NAME)(store.getState());
    const guardedForms = pathOf(card.route) === pathOf(getLocation().pathname) ? getUnsavedGuardedForms() : [];
    if (editViewDirty || guardedForms.length) {
      dispatch(showConfirm({
        cancelButtonText: "DISCARD CHANGES",
        onCancelCustom: () => {
          if (editViewDirty) {
            dispatch(reset(LIST_EDIT_VIEW_FORM_NAME));
          }
          guardedForms.forEach(form => dispatch(reset(form)));
          open();
        },
        confirmButtonText: $t("cancel"),
        // the user stays with their changes, and nothing opens
        onConfirm: () => undefined
      }));
      return;
    }
    open();
  };
};

/**
 * A link the onCourse Assistant offers under its reply. It opens the record or the prefilled screen in the app,
 * without reloading, and the panel stays open with the conversation.
 */
const AssistantLinkCard = ({
  card, className, disabled = false, onShowMeHow
}: Props) => {
  const { classes } = useStyles();
  const openLink = useOpenAssistantLink();

  // only a link has a route: a steps or conflicts card shows as its own card
  if (card.type === "steps" || card.type === "conflicts" || !isAppRoute(card.route)) {
    return null;
  }

  const link = (
    <a href={card.route} onClick={e => openLink(e, card)} className={clsx(classes.card, className)}>
      <span className={classes.label}>{$t("assistant_in_link")}</span>
      <span className={classes.title}>
        {card.title}
        <span aria-hidden="true"> →</span>
      </span>
      <span className={classes.note}>{$t("assistant_chat_stays_open")}</span>
    </a>
  );
  if (!onShowMeHow) {
    return link;
  }
  return (
    <div className={classes.withAction}>
      {link}
      <Button size="small" variant="outlined" color="primary" disabled={disabled} onClick={onShowMeHow} className={classes.secondaryButton}>
        {$t("assistant_show_me_how")}
      </Button>
    </div>
  );
};

export default AssistantLinkCard;
