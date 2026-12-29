/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import CloseIcon from '@mui/icons-material/Close';
import RestartAltIcon from '@mui/icons-material/RestartAlt';
import Button from '@mui/material/Button';
import Chip from '@mui/material/Chip';
import IconButton from '@mui/material/IconButton';
import Paper from '@mui/material/Paper';
import { alpha, useTheme } from '@mui/material/styles';
import SvgIcon, { SvgIconProps } from '@mui/material/SvgIcon';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import useMediaQuery from '@mui/material/useMediaQuery';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React, { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { useAppDispatch, useAppSelector } from '../../../common/utils/hooks/redux';
import { APP_BAR_HEIGHT } from '../../../constants/Config';
import {
  cancelAssistantChangeSet,
  checkAssistantChangeSet,
  confirmAssistantChangeSet,
  resendAssistantMessage,
  restartAssistantConversation,
  sendAssistantMessage,
  setAssistantGuidanceOnly,
  undoAssistantChangeSet
} from '../actions';
import {
  ASSISTANT_EDGE_MARGIN,
  ASSISTANT_MAX_TEXT,
  ASSISTANT_PANEL_HEIGHT,
  ASSISTANT_PANEL_ID,
  ASSISTANT_PANEL_MIN_HEIGHT,
  ASSISTANT_PANEL_TITLE_ID,
  ASSISTANT_PANEL_WIDTH,
  ASSISTANT_SUGGESTIONS
} from '../constants';
import { AssistantChatMessage, AssistantRole } from '../model';
import { isFilterCard } from '../utils/filters';
import { assistantDoItForMe, assistantShowMeHow } from '../utils/guidance';
import {
  ASSISTANT_COLLAPSE_MS,
  ASSISTANT_EASING_IN,
  ASSISTANT_EASING_OUT,
  ASSISTANT_EXPAND_MS,
  assistantAppearStyle,
  assistantWorkingStyle,
  canAnimate,
  MorphSource,
  morphKeyframes
} from '../utils/motion';
import {
  assistantButtonStyles,
  assistantChipStyle,
  assistantColors,
  assistantInputStyle
} from '../utils/styles';
import { useDraggable } from '../utils/useDraggable';
import { ASSISTANT_RESIZE_CURSORS, ASSISTANT_RESIZE_HANDLES, AssistantResizeHandle, useResizable } from '../utils/useResizable';
import AssistantChoicesCard from './AssistantChoicesCard';
import AssistantConflictsCard from './AssistantConflictsCard';
import AssistantDraftCard from './AssistantDraftCard';
import AssistantFeedback from './AssistantFeedback';
import AssistantFilterCard from './AssistantFilterCard';
import AssistantLinkCard, { isPrefilledLink } from './AssistantLinkCard';
import AssistantReplyText from './AssistantReplyText';
import AssistantReviewCard from './AssistantReviewCard';
import AssistantScheduleCard from './AssistantScheduleCard';
import AssistantSideEffectsCard from './AssistantSideEffectsCard';
import AssistantStepsCard from './AssistantStepsCard';
import AssistantTableCard from './AssistantTableCard';

// steps and refusals show their steps; a refusal never offers to do it
const isStepsCard = (card: AssistantCard): boolean => card.type === "steps" || card.type === "refusal";

const isDraftCard = (card: AssistantCard): boolean => card.type === "draft";

const isTableCard = (card: AssistantCard): boolean => card.type === "table";

const isChoicesCard = (card: AssistantCard): boolean => card.type === "choices";

const isConflictsCard = (card: AssistantCard): boolean => card.type === "conflicts";

const isReviewCard = (card: AssistantCard): boolean => card.type === "review";

const isScheduleCard = (card: AssistantCard): boolean => card.type === "schedule";

/**
 * @return of a batch of a change split into batches, the nearest batch before it that still waits for the user, who
 * confirms or cancels it first, as the server requires; otherwise undefined
 */
const earlierBatchOf = (cards: AssistantCard[], card: AssistantCard): number => {
  if (!card.batch || card.batch <= 1) {
    return undefined;
  }
  const waiting = cards
    .filter(other => isReviewCard(other) && other.batchCount === card.batchCount && other.batch < card.batch
      && (!other.status || other.status === "proposed" || other.status === "applying"))
    .map(other => other.batch);
  return waiting.length ? Math.max(...waiting) : undefined;
};

// what else happens when the user does an action themselves, worked out by onCourse from the records
const isSideEffectsCard = (card: AssistantCard): boolean => card.type === "side_effects";

// a link card: links have no type in replies kept from before the other cards; never steps, a refusal, a draft, a
// filter, conflicts, a table, choices, a review, a schedule or side effects, also not a filter card that can't be shown
const isLinkCard = (card: AssistantCard): boolean => !card.type || card.type === "link";

/**
 * @return the user's message the reply answers, the one before it
 */
const requestOf = (messages: AssistantChatMessage[], reply: AssistantChatMessage): string => {
  for (let i = messages.indexOf(reply) - 1; i >= 0; i--) {
    if (messages[i].role === "user") {
      return messages[i].text;
    }
  }
  return "";
};

/**
 * @return what to show how to do for a schedule card: the sessions stay in the reply above, so the course is enough
 */
const showScheduleText = ({ title, schedule }: AssistantCard): string => $t("assistant_show_schedule", [
  [schedule?.courseCode, schedule?.courseName].filter(Boolean).join(" ") || title || ""
]);

/**
 * @return what to show how to do for a filter card: the list, and what the search finds
 */
const showFilterText = ({ title, entity, explanation }: AssistantCard): string =>
  [$t("assistant_show_filter", [title || entity]), explanation].filter(Boolean).join(": ");

// an arrow into the bottom right corner, as in the mock's header; turned around, an arrow out of it
const DockIcon = (props: SvgIconProps) => (
  <SvgIcon {...props}>
    <path
      d="M6 6l9.5 9.5M15.5 9v6.5H9M19 4v15H4"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.8}
      strokeLinecap="round"
      strokeLinejoin="round"
    />
  </SvgIcon>
);

// how far into the panel its edges can be grabbed to resize it, and its corners
const RESIZE_EDGE = 6;
const RESIZE_CORNER = 14;

const resizeHandleStyle = (handle: AssistantResizeHandle) => {
  const corner = handle.includes("-");
  const vertical = handle.startsWith("top") || handle.startsWith("bottom");
  const horizontal = handle.endsWith("left") || handle.endsWith("right");
  return {
    position: "absolute" as const,
    zIndex: corner ? 2 : 1,
    cursor: ASSISTANT_RESIZE_CURSORS[handle],
    touchAction: "none",
    ...(handle.startsWith("top") && { top: 0 }),
    ...(handle.startsWith("bottom") && { bottom: 0 }),
    ...(handle.endsWith("left") && { left: 0 }),
    ...(handle.endsWith("right") && { right: 0 }),
    width: corner ? RESIZE_CORNER : horizontal ? RESIZE_EDGE : "auto",
    height: corner ? RESIZE_CORNER : vertical ? RESIZE_EDGE : "auto",
    ...(!corner && vertical && { left: RESIZE_CORNER, right: RESIZE_CORNER }),
    ...(!corner && horizontal && { top: RESIZE_CORNER, bottom: RESIZE_CORNER })
  };
};

// the greeting and the suggestions come in one after another as the panel opens
const GREETING_DELAY_MS = ASSISTANT_EXPAND_MS / 2;
const SUGGESTION_DELAY_MS = GREETING_DELAY_MS + 80;
const SUGGESTION_STAGGER_MS = 50;

// the look follows the SST-260 mocks: a white card, grey assistant bubbles, orange user bubbles, outlined chips; the
// colours and the cards' and buttons' styles are shared in utils/styles
const useStyles = makeAppStyles()(theme => ({
  ...assistantButtonStyles(theme),
  panel: {
    position: "fixed",
    right: theme.spacing(3),
    bottom: APP_BAR_HEIGHT + 16,
    // the size the user resized it to comes inline, see useResizable
    width: ASSISTANT_PANEL_WIDTH,
    maxWidth: `calc(100vw - ${2 * ASSISTANT_EDGE_MARGIN}px)`,
    // under the app bar with its buttons, e.g. Save and Close of an edit view, and above the bottom app bar of lists; a
    // short window keeps the panel usable and lets it cover them
    height: `min(${ASSISTANT_PANEL_HEIGHT}px, max(${ASSISTANT_PANEL_MIN_HEIGHT}px, 100vh - ${2 * APP_BAR_HEIGHT + 16 + ASSISTANT_EDGE_MARGIN}px))`,
    maxHeight: `calc(100vh - ${2 * ASSISTANT_EDGE_MARGIN}px)`,
    display: "flex",
    flexDirection: "column",
    overflow: "hidden",
    // above page content and app bars, below drawers and dialogs; full screen edit views host it (see AssistantHost)
    zIndex: theme.zIndex.appBar + 1,
    borderRadius: 12,
    backgroundColor: theme.palette.background.paper,
    // without the lighter tint of raised papers in the dark theme: the assistant's colours are chosen for the paper's own
    backgroundImage: "none",
    border: `1px solid ${alpha(theme.palette.text.primary, 0.06)}`,
    boxShadow: `0 12px 32px ${alpha(theme.palette.common.black, 0.12)}, 0 2px 6px ${alpha(theme.palette.common.black, 0.06)}`,
    [theme.breakpoints.down("sm")]: {
      left: theme.spacing(1),
      right: theme.spacing(1),
      bottom: theme.spacing(1),
      width: "auto",
      maxWidth: "none",
      height: `calc(100vh - ${APP_BAR_HEIGHT + 16}px)`
    }
  },
  resizeHandle: {
    // over the panel's content, invisible
    background: "transparent"
  },
  header: {
    display: "flex",
    alignItems: "center",
    justifyContent: "space-between",
    gap: theme.spacing(0.75),
    minHeight: 56,
    padding: theme.spacing(1, 1, 1, 2),
    borderBottom: `1px solid ${theme.palette.divider}`
  },
  // above the resize handles in the panel's corners, so a click anywhere on a button reaches it
  headerButtons: {
    position: "relative",
    zIndex: 3,
    display: "flex",
    alignItems: "center",
    // narrowed before the title, down to the smallest Guidance only switch
    flexShrink: 1000,
    minWidth: 0,
    gap: theme.spacing(0.25)
  },
  headerButton: {
    flexShrink: 0,
    color: assistantColors(theme).mutedText
  },
  // turned around: an arrow out of the corner
  enlargeIcon: {
    transform: "rotate(180deg)"
  },
  // the Guidance only switch, highlighted while it is on
  guidanceOnly: {
    height: 26,
    minWidth: 72,
    marginRight: theme.spacing(0.5),
    fontSize: "0.75rem",
    fontWeight: 600
  },
  guidanceOnlyOn: {
    "&, &:hover, &.Mui-focusVisible": {
      color: assistantColors(theme).accentContrast,
      backgroundColor: assistantColors(theme).accent,
      border: `1px solid ${assistantColors(theme).accentLine}`
    },
    "&:hover, &.Mui-focusVisible": {
      backgroundColor: assistantColors(theme).accentHover
    }
  },
  // the panel is moved by its header, also with a finger
  draggableHeader: {
    cursor: "grab",
    touchAction: "none",
    userSelect: "none"
  },
  dragging: {
    cursor: "grabbing"
  },
  collapsing: {
    pointerEvents: "none"
  },
  appear: assistantAppearStyle(),
  // whole at the panel's own width; shortened last when the panel is narrower
  title: {
    minWidth: 0,
    overflow: "hidden",
    textOverflow: "ellipsis",
    whiteSpace: "nowrap",
    fontSize: "1rem",
    fontWeight: 600,
    color: theme.palette.text.primary
  },
  sparkle: {
    color: assistantColors(theme).accent,
    marginRight: theme.spacing(0.75)
  },
  body: {
    flex: 1,
    overflowY: "auto",
    // the messages' offsetTop is measured from here, which the panel's open animation doesn't change
    position: "relative",
    padding: theme.spacing(2.5),
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(1.5)
  },
  log: {
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(1.5)
  },
  bubble: {
    maxWidth: "88%",
    padding: theme.spacing(1.25, 2),
    borderRadius: 12,
    whiteSpace: "pre-wrap",
    overflowWrap: "anywhere",
    fontSize: "0.9rem",
    lineHeight: 1.55
  },
  assistantBubble: {
    alignSelf: "flex-start",
    color: theme.palette.text.primary,
    backgroundColor: assistantColors(theme).bubble,
    border: `1px solid ${assistantColors(theme).bubbleBorder}`
  },
  userBubble: {
    alignSelf: "flex-end",
    color: assistantColors(theme).accentContrast,
    backgroundColor: assistantColors(theme).accent,
    fontWeight: 500
  },
  // under the user's message that wasn't sent
  notSent: {
    alignSelf: "flex-end",
    display: "flex",
    alignItems: "center",
    gap: theme.spacing(1),
    marginTop: theme.spacing(-0.75),
    fontSize: "0.75rem",
    color: assistantColors(theme).error
  },
  tryAgain: {
    height: 28
  },
  // links under a reply
  cards: {
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(1)
  },
  // a card already there when the panel opened doesn't come in again
  shown: {
    animation: "none"
  },
  // a new message comes from its side of the conversation
  assistantAppear: assistantAppearStyle("bottom left"),
  userAppear: assistantAppearStyle("bottom right"),
  suggestions: {
    display: "flex",
    flexWrap: "wrap",
    gap: theme.spacing(1)
  },
  suggestion: assistantChipStyle(theme),
  // asks before the conversation is cleared, in the panel under its header
  confirm: {
    margin: theme.spacing(1.5, 2.5, 0),
    padding: theme.spacing(1.5, 2),
    borderRadius: 12,
    backgroundColor: assistantColors(theme).bubble,
    border: `1px solid ${assistantColors(theme).bubbleBorder}`
  },
  confirmTitle: {
    fontSize: "0.9rem",
    fontWeight: 600,
    color: theme.palette.text.primary
  },
  confirmText: {
    marginTop: theme.spacing(0.5),
    fontSize: "0.8125rem",
    lineHeight: 1.5,
    color: assistantColors(theme).mutedText
  },
  confirmButtons: {
    display: "flex",
    justifyContent: "flex-end",
    gap: theme.spacing(1),
    marginTop: theme.spacing(1.5)
  },
  // a line between the earlier messages and a new conversation the server started
  newConversation: {
    display: "flex",
    alignItems: "center",
    gap: theme.spacing(1),
    color: assistantColors(theme).mutedText,
    fontSize: "0.75rem",
    textAlign: "center",
    "&::before, &::after": {
      content: '""',
      flex: 1,
      borderTop: `1px solid ${theme.palette.divider}`
    }
  },
  status: {
    display: "block",
    fontStyle: "italic",
    color: assistantColors(theme).mutedText,
    fontSize: "0.875rem"
  },
  working: assistantWorkingStyle,
  error: {
    color: assistantColors(theme).error
  },
  footer: {
    display: "flex",
    alignItems: "flex-end",
    gap: theme.spacing(1.5),
    padding: theme.spacing(2, 2.5),
    borderTop: `1px solid ${theme.palette.divider}`
  },
  input: {
    ...assistantInputStyle(theme),
    "& .MuiOutlinedInput-root": {
      borderRadius: 8,
      fontSize: "0.9rem",
      backgroundColor: theme.palette.background.paper
    }
  },
  send: {
    height: 40,
    minWidth: 64,
    flexShrink: 0
  }
}));

interface Props {
  onClose: () => void;
  // the panel shrinks back into the button, then onCollapsed is called
  collapsing?: boolean;
  // the button it grows out of when it opens, null to show it at once
  expandFrom?: MorphSource;
  // the button it shrinks into when it closes, null to hide it at once
  collapseInto?: MorphSource;
  onCollapsed?: () => void;
}

const AssistantPanel = ({
  onClose, collapsing = false, expandFrom = null, collapseInto = null, onCollapsed = () => undefined
}: Props) => {
  const { classes } = useStyles();
  const dispatch = useAppDispatch();
  const theme = useTheme();

  const messages = useAppSelector(state => state.assistant.messages);
  const pending = useAppSelector(state => state.assistant.pending);
  const error = useAppSelector(state => state.assistant.error);
  const restarting = useAppSelector(state => state.assistant.restarting);
  const firstName = useAppSelector(state => state.systemUser?.firstName);
  const guidanceOnly = useAppSelector(state => state.assistant.guidanceOnly);
  const reviews = useAppSelector(state => state.assistant.reviews);

  const [text, setText] = useState("");
  // the user is asked before the conversation is cleared
  const [confirmingRestart, setConfirmingRestart] = useState(false);
  const busy = pending || restarting;
  // the next steps the latest reply suggests; they go when the user sends a message, as the reply is no longer the latest
  const latest = messages[messages.length - 1];
  const nextSteps = latest?.role === "assistant" && latest.suggestions?.length ? latest.suggestions : [];
  const panelRef = useRef<HTMLElement>(null);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const restartButtonRef = useRef<HTMLButtonElement>(null);
  const cancelRestartRef = useRef<HTMLButtonElement>(null);
  const bodyRef = useRef<HTMLDivElement>(null);
  // the user's latest message, which the reply to it is scrolled under
  const lastPromptId = [...messages].reverse().find(message => message.role === "user")?.id;
  const lastPromptRef = useRef<HTMLDivElement>(null);
  // messages already there when the panel opened don't come in again
  const shownMessages = useRef(new Set(messages.map(message => message.id)));

  // on narrow screens the panel takes the whole width and stays at the bottom
  const fullWidth = useMediaQuery(theme.breakpoints.down("sm"));
  const draggable = !fullWidth && !collapsing;
  const {
    position, dragging, handlers, moveTo
  } = useDraggable("panel", panelRef, !draggable);
  const {
    size, large, toggleLarge, handlers: resizeHandlers
  } = useResizable(panelRef, position, moveTo, !draggable);

  useEffect(() => {
    inputRef.current?.focus();
  }, []);

  useLayoutEffect(() => {
    const panel = panelRef.current;
    if (!expandFrom || !canAnimate(panel)) {
      return;
    }
    panel.animate(morphKeyframes(expandFrom, panel), { duration: ASSISTANT_EXPAND_MS, easing: ASSISTANT_EASING_IN });
    // the content fades in once the panel is big enough to show it
    Array.from(panel.children).forEach(child => child.animate([{ opacity: 0 }, { opacity: 1 }], {
      duration: ASSISTANT_EXPAND_MS / 2,
      delay: ASSISTANT_EXPAND_MS / 2,
      fill: "backwards"
    }));
  }, []);

  useLayoutEffect(() => {
    const panel = panelRef.current;
    if (!collapsing) {
      return undefined;
    }
    if (!collapseInto || !canAnimate(panel)) {
      onCollapsed();
      return undefined;
    }
    const shrink = panel.animate(morphKeyframes(collapseInto, panel).reverse(), {
      duration: ASSISTANT_COLLAPSE_MS,
      easing: ASSISTANT_EASING_OUT,
      fill: "forwards"
    });
    const fadeOut = Array.from(panel.children).map(child => child.animate([{ opacity: 1 }, { opacity: 0 }], {
      duration: ASSISTANT_COLLAPSE_MS / 2,
      fill: "forwards"
    }));
    shrink.onfinish = () => onCollapsed();
    // opened again before it has collapsed
    return () => [shrink, ...fadeOut].forEach(animation => animation.cancel());
  }, [collapsing]);

  useEffect(() => {
    if (confirmingRestart) {
      cancelRestartRef.current?.focus();
    }
  }, [confirmingRestart]);

  // the question goes when there is nothing left to restart or the panel closes, so it doesn't come back later
  useEffect(() => {
    if (!messages.length || collapsing) {
      setConfirmingRestart(false);
    }
  }, [messages.length, collapsing]);

  // a reply is shown from its start, with the user's message it answers at the top, so a long one isn't scrolled past;
  // the user's own message, the wait for the reply and an error are shown at the bottom
  useEffect(() => {
    const body = bodyRef.current;
    if (!body) {
      return;
    }
    const prompt = lastPromptRef.current;
    if (latest?.role === "assistant" && prompt && !pending && !error) {
      body.scrollTop = prompt.offsetTop - (parseFloat(getComputedStyle(body).paddingTop) || 0);
    } else {
      body.scrollTop = body.scrollHeight;
    }
  }, [messages.length, pending, error]);

  const send = (value: string) => {
    const message = value.trim();
    if (!message || busy) {
      return;
    }
    dispatch(sendAssistantMessage(message));
    setText("");
    inputRef.current?.focus();
  };

  // a choice is sent as the user's next message, and what they are typing stays
  const choose = (message: string) => {
    if (!busy) {
      dispatch(sendAssistantMessage(message));
    }
  };

  const doItForMe = (card: AssistantCard) => {
    if (busy) {
      return;
    }
    dispatch(assistantDoItForMe(card.title || $t("assistant_steps")));
    inputRef.current?.focus();
  };

  // Edit on a review card: the user's message comes back into the input, to change it and send it again
  const editRequest = (reply: AssistantChatMessage) => {
    setText(requestOf(messages, reply));
    inputRef.current?.focus();
  };

  // the failed message goes, and what the user is typing stays
  const tryAgain = (message: AssistantChatMessage) => {
    if (busy) {
      return;
    }
    dispatch(resendAssistantMessage(message));
    inputRef.current?.focus();
  };

  const showMeHow = (what: string) => {
    if (busy) {
      return;
    }
    dispatch(assistantShowMeHow(what));
    inputRef.current?.focus();
  };

  const onInputKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      send(text);
    }
  };

  const cancelRestart = () => {
    setConfirmingRestart(false);
    restartButtonRef.current?.focus();
  };

  const restart = () => {
    setConfirmingRestart(false);
    dispatch(restartAssistantConversation());
    inputRef.current?.focus();
  };

  const onPanelKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === "Escape") {
      e.stopPropagation();
      // Escape first dismisses the question, then closes the panel
      if (confirmingRestart) {
        cancelRestart();
      } else {
        onClose();
      }
    }
  };

  const bubbleClass = (role: AssistantRole) => clsx(classes.bubble, role === "user" ? classes.userBubble : classes.assistantBubble);

  const appearClass = (role: AssistantRole) => (role === "user" ? classes.userAppear : classes.assistantAppear);

  return (
    <Paper
      component="section"
      ref={panelRef}
      id={ASSISTANT_PANEL_ID}
      role="dialog"
      aria-modal="false"
      aria-labelledby={ASSISTANT_PANEL_TITLE_ID}
      elevation={8}
      className={clsx(classes.panel, collapsing && classes.collapsing)}
      style={fullWidth ? undefined : {
        right: position.right,
        bottom: position.bottom,
        ...(size && { width: size.width, height: size.height })
      }}
      onKeyDown={onPanelKeyDown}
    >
      {draggable && ASSISTANT_RESIZE_HANDLES.map(handle => (
        <div
          key={handle}
          aria-hidden="true"
          data-resize-handle={handle}
          className={classes.resizeHandle}
          style={resizeHandleStyle(handle)}
          {...resizeHandlers(handle)}
        />
      ))}
      <div className={clsx(classes.header, draggable && classes.draggableHeader, dragging && classes.dragging)} {...handlers}>
        <Typography id={ASSISTANT_PANEL_TITLE_ID} component="h2" className={classes.title}>
          <span aria-hidden="true" className={classes.sparkle}>✦</span>
          {$t("oncourse_assistant")}
        </Typography>
        <div className={classes.headerButtons}>
          <Chip
            component="button"
            size="small"
            label={$t("assistant_guidance_only")}
            variant={guidanceOnly ? "filled" : "outlined"}
            color={guidanceOnly ? "primary" : "default"}
            onClick={() => dispatch(setAssistantGuidanceOnly(!guidanceOnly))}
            aria-pressed={guidanceOnly}
            title={$t("assistant_guidance_only_hint")}
            className={clsx(classes.guidanceOnly, guidanceOnly && classes.guidanceOnlyOn)}
          />
          {/* the panel takes the whole width of a narrow window, which has no other size */}
          {!fullWidth && (
            <IconButton
              size="small"
              onClick={toggleLarge}
              aria-label={large ? $t("assistant_compact_size") : $t("assistant_larger_size")}
              title={large ? $t("assistant_compact_size") : $t("assistant_larger_size")}
              className={classes.headerButton}
            >
              <DockIcon fontSize="small" className={large ? undefined : classes.enlargeIcon} />
            </IconButton>
          )}
          <IconButton
            ref={restartButtonRef}
            size="small"
            onClick={() => setConfirmingRestart(true)}
            disabled={!messages.length || restarting}
            aria-label={$t("restart_chat")}
            aria-expanded={confirmingRestart}
            className={classes.headerButton}
          >
            <RestartAltIcon fontSize="small" />
          </IconButton>
          <IconButton size="small" onClick={onClose} aria-label={$t("close")} className={classes.headerButton}>
            <CloseIcon fontSize="small" />
          </IconButton>
        </div>
      </div>

      {confirmingRestart && messages.length > 0 && (
        <div
          role="group"
          aria-labelledby="assistant-restart-title"
          aria-describedby="assistant-restart-text"
          className={clsx(classes.confirm, classes.appear)}
        >
          <Typography id="assistant-restart-title" component="h3" className={classes.confirmTitle}>
            {$t("restart_chat_question")}
          </Typography>
          <Typography id="assistant-restart-text" className={classes.confirmText}>
            {$t("assistant_restart_clears_history")}
          </Typography>
          <div className={classes.confirmButtons}>
            <Button
              ref={cancelRestartRef}
              size="small"
              variant="outlined"
              color="inherit"
              onClick={cancelRestart}
              className={classes.tertiaryButton}
            >
              {$t("cancel")}
            </Button>
            <Button
              size="small"
              variant="contained"
              color="primary"
              disableElevation
              onClick={restart}
              className={classes.primaryButton}
            >
              {$t("restart_chat")}
            </Button>
          </div>
        </div>
      )}

      <div className={classes.body} ref={bodyRef}>
        <div className={clsx(bubbleClass("assistant"), classes.assistantAppear)} style={{ animationDelay: `${GREETING_DELAY_MS}ms` }}>
          {firstName ? $t("assistant_greeting", [firstName]) : $t("assistant_greeting_no_name")}
        </div>

        {!messages.length && (
          <div className={classes.suggestions}>
            {ASSISTANT_SUGGESTIONS.map((key, index) => (
              <Chip
                key={key}
                label={$t(key)}
                variant="outlined"
                clickable
                disabled={busy}
                onClick={() => send($t(key))}
                className={clsx(classes.suggestion, classes.appear)}
                style={{ animationDelay: `${SUGGESTION_DELAY_MS + index * SUGGESTION_STAGGER_MS}ms` }}
              />
            ))}
          </div>
        )}

        <div className={classes.log} role="log" aria-live="polite" aria-relevant="additions" aria-label={$t("assistant_conversation")}>
          {messages.map(message => (
            <React.Fragment key={message.id}>
              {message.startsNewConversation && (
                <div
                  role="separator"
                  className={clsx(classes.newConversation, !shownMessages.current.has(message.id) && classes.appear)}
                >
                  {$t("assistant_new_conversation")}
                </div>
              )}
              <div
                id={message.id}
                ref={message.id === lastPromptId ? lastPromptRef : undefined}
                className={clsx(bubbleClass(message.role), !shownMessages.current.has(message.id) && appearClass(message.role))}
              >
                {message.role === "assistant" ? <AssistantReplyText text={message.text} /> : message.text}
              </div>
              {message.notSent && (
                <div className={classes.notSent}>
                  {$t("assistant_not_sent")}
                  <Button
                    size="small"
                    variant="outlined"
                    color="inherit"
                    disabled={busy}
                    onClick={() => tryAgain(message)}
                    aria-describedby={message.id}
                    className={clsx(classes.tertiaryButton, classes.tryAgain)}
                  >
                    {$t("try_again")}
                  </Button>
                </div>
              )}
              {message.cards?.filter(isStepsCard).map((card, index) => (
                <AssistantStepsCard
                  key={`steps-${index}`}
                  card={card}
                  className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                  // offers to act only when the assistant can do it, under the latest reply, never with Guidance only on,
                  // and never for a refusal
                  onDoItForMe={!guidanceOnly && card.type === "steps" && card.canDoForUser
                  && message === messages[messages.length - 1]
                    ? () => doItForMe(card)
                    : undefined}
                  disabled={busy}
                />
              ))}
              {message.cards?.filter(isDraftCard).map((card, index) => (
                <AssistantDraftCard
                  key={`draft-${index}`}
                  card={card}
                  className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                />
              ))}
              {message.cards?.filter(isFilterCard).map((card, index) => (
                <AssistantFilterCard
                  key={`filter-${index}`}
                  card={card}
                  cardKey={`${message.id}-filter-${index}`}
                  className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                  disabled={busy}
                  // saving is proposed on a review card, which Guidance only never shows
                  onSave={guidanceOnly ? undefined : choose}
                  // with Guidance only on, the reply explains it already
                  onShowMeHow={guidanceOnly ? undefined : () => showMeHow(showFilterText(card))}
                />
              ))}
              {message.cards?.filter(isConflictsCard).map((card, index) => (
                <AssistantConflictsCard
                  key={`conflicts-${index}`}
                  card={card}
                  className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                />
              ))}
              {message.cards?.filter(isScheduleCard).map((card, index) => (
                <AssistantScheduleCard
                  key={`schedule-${index}`}
                  card={card}
                  className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                  disabled={busy}
                  onShowMeHow={guidanceOnly ? undefined : () => showMeHow(showScheduleText(card))}
                />
              ))}
              {message.cards?.filter(isTableCard).map((card, index) => (
                <AssistantTableCard
                  key={`table-${index}`}
                  card={card}
                  className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                />
              ))}
              {message.cards?.filter(isSideEffectsCard).map((card, index) => (
                <AssistantSideEffectsCard
                  key={`side-effects-${index}`}
                  card={card}
                  className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                />
              ))}
              {message.cards?.filter(isChoicesCard).map((card, index) => (
                <AssistantChoicesCard
                  key={`choices-${index}`}
                  card={card}
                  className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                  // a choice answers the latest reply only
                  onChoose={message === messages[messages.length - 1] ? choose : undefined}
                  disabled={busy}
                />
              ))}
              {message.cards?.filter(isReviewCard).map(card => (
                <AssistantReviewCard
                  key={`review-${card.changeSetId}`}
                  card={card}
                  className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                  review={reviews?.[card.changeSetId]}
                  disabled={busy}
                  // confirmed only here, by the user: the assistant can't
                  onConfirm={() => dispatch(confirmAssistantChangeSet(card.changeSetId))}
                  onCheckAgain={() => dispatch(checkAssistantChangeSet(card.changeSetId))}
                  onEdit={() => editRequest(message)}
                  onShowMeHow={() => showMeHow(card.title || $t("assistant_review"))}
                  onCancel={() => dispatch(cancelAssistantChangeSet(card.changeSetId))}
                  // undone only here, by the user: the assistant can't
                  onUndo={() => dispatch(undoAssistantChangeSet(card.changeSetId))}
                  earlierBatch={earlierBatchOf(message.cards, card)}
                />
              ))}
              {message.cards?.some(isLinkCard) && (
                <div role="group" aria-label={$t("assistant_links")} className={classes.cards}>
                  {message.cards.filter(isLinkCard).map((card, index) => (
                    <AssistantLinkCard
                      key={`${card.route}-${index}`}
                      card={card}
                      className={shownMessages.current.has(message.id) ? classes.shown : undefined}
                      disabled={busy}
                      // not for a record, which there is nothing to do in
                      onShowMeHow={guidanceOnly || !isPrefilledLink(card) ? undefined : () => showMeHow(card.title)}
                    />
                  ))}
                </div>
              )}
              {message.role === "assistant" && Boolean(message.replyId) && <AssistantFeedback message={message} />}
            </React.Fragment>
          ))}
        </div>

        {Boolean(nextSteps.length) && (
          // outside the log, so that screen readers don't read them out as part of the reply
          <div role="group" aria-label={$t("assistant_next_steps")} className={classes.suggestions}>
            {nextSteps.map((suggestion, index) => (
              <Chip
                key={`${latest.id}-${suggestion}`}
                // the model's text, shown as it is and sent as the user's message, never run
                label={suggestion}
                variant="outlined"
                clickable
                disabled={busy}
                onClick={() => choose(suggestion)}
                className={clsx(classes.suggestion, !shownMessages.current.has(latest.id) && classes.appear)}
                style={{ animationDelay: `${index * SUGGESTION_STAGGER_MS}ms` }}
              />
            ))}
          </div>
        )}

        <div role="status">
          {pending && (
            <span className={clsx(classes.status, classes.appear)}>
              <span className={classes.working}>{$t("assistant_thinking")}</span>
            </span>
          )}
        </div>

        {error && (
          <Typography key={error} role="alert" variant="body2" className={clsx(classes.error, classes.appear)}>
            {error}
          </Typography>
        )}
      </div>

      <div className={classes.footer}>
        <TextField
          value={text}
          onChange={e => setText(e.target.value)}
          onKeyDown={onInputKeyDown}
          inputRef={inputRef}
          placeholder={$t("describe_a_course_class_or_schedule")}
          slotProps={{ htmlInput: { "aria-label": $t("message_to_assistant"), maxLength: ASSISTANT_MAX_TEXT } }}
          variant="outlined"
          size="small"
          className={classes.input}
          multiline
          maxRows={4}
          fullWidth
        />
        <Button
          variant="contained"
          color="primary"
          disableElevation
          className={clsx(classes.primaryButton, classes.send)}
          onClick={() => send(text)}
          disabled={busy || !text.trim()}
        >
          {$t("send")}
        </Button>
      </div>
    </Paper>
  );
};

export default AssistantPanel;
