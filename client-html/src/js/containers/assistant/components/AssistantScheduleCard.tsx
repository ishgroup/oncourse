/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard, AssistantConflict, AssistantConflictType } from '@api/model';
import LockRoundedIcon from '@mui/icons-material/LockRounded';
import WarningRoundedIcon from '@mui/icons-material/WarningRounded';
import Button from '@mui/material/Button';
import $t from '@t';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React, { useState } from 'react';
import { assistantAppearStyle } from '../utils/motion';
import {
  assistantButtonStyles,
  assistantCardStyle,
  assistantColors,
  assistantInlineIconStyle,
  assistantLabelStyle,
  assistantLinkStyle,
  assistantNoteStyle,
  assistantTitleStyle,
  assistantWarningStyle
} from '../utils/styles';
import { classLink, formatDay } from './AssistantConflictsCard';
import { isAppRoute, useOpenAssistantLink } from './AssistantLinkCard';

const useStyles = makeAppStyles()(theme => ({
  card: {
    ...assistantAppearStyle("bottom left"),
    alignSelf: "flex-start",
    ...assistantCardStyle(theme),
    maxWidth: "88%"
  },
  ...assistantButtonStyles(theme),
  label: assistantLabelStyle(theme),
  title: assistantTitleStyle,
  summary: {
    fontSize: "0.8125rem",
    color: assistantColors(theme).mutedText
  },
  sessions: {
    margin: 0,
    padding: 0,
    listStyle: "none",
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.25),
    fontSize: "0.8125rem",
    lineHeight: 1.5
  },
  session: {
    paddingLeft: theme.spacing(1),
    borderLeft: "2px solid transparent",
    overflowWrap: "anywhere"
  },
  // a session not as the pattern asked: moved, or in another room or with another tutor
  changed: {
    borderLeftColor: assistantColors(theme).warningBorder
  },
  unresolved: {
    borderLeftColor: assistantColors(theme).error
  },
  date: {
    fontWeight: 600
  },
  details: {
    color: assistantColors(theme).mutedText
  },
  clashLeft: {
    color: assistantColors(theme).error,
    fontWeight: 600
  },
  // M-10: each change in a highlighted warning, with Show conflicts
  changesCallout: assistantWarningStyle(theme),
  calloutIcon: {
    ...assistantInlineIconStyle,
    color: theme.palette.text.primary
  },
  calloutBody: {
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.5),
    minWidth: 0,
    flex: 1
  },
  calloutHeading: {
    margin: 0,
    fontSize: "0.8125rem",
    fontWeight: 700
  },
  calloutList: {
    margin: 0,
    paddingLeft: theme.spacing(2.25),
    fontSize: "0.8125rem",
    lineHeight: 1.5,
    overflowWrap: "anywhere"
  },
  showConflicts: {
    alignSelf: "flex-start"
  },
  conflicts: {
    margin: 0,
    padding: 0,
    listStyle: "none",
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.5),
    fontSize: "0.8125rem"
  },
  conflictSession: {
    display: "flex",
    alignItems: "baseline",
    gap: theme.spacing(0.75),
    color: assistantColors(theme).mutedText
  },
  open: assistantLinkStyle(theme),
  actions: {
    display: "flex",
    marginTop: theme.spacing(0.5)
  },
  note: assistantNoteStyle(theme),
  noteIcon: assistantInlineIconStyle
}));

// the label of each kind of clash under Show conflicts
const CONFLICT_LABELS: Record<AssistantConflictType, "assistant_schedule_conflict_room" | "assistant_schedule_conflict_tutor"
  | "assistant_schedule_conflict_holiday" | "assistant_schedule_conflict_unavailable"> = {
  room: "assistant_schedule_conflict_room",
  tutor: "assistant_schedule_conflict_tutor",
  holiday: "assistant_schedule_conflict_holiday",
  unavailable: "assistant_schedule_conflict_unavailable"
};

interface Props {
  card: AssistantCard;
  className?: string;
  // a message can't be sent now
  disabled?: boolean;
  // asks for the steps to create the class themselves; absent: the card doesn't offer it
  onShowMeHow?: () => void;
}

/**
 * The sessions of a new class the onCourse Assistant proposed (M-07): the days, times, rooms and tutors, each change it
 * made to resolve a clash with its reason in a highlighted warning (M-08, M-09, M-10), and the clashes it found under
 * Show conflicts, with links to their classes. Nothing is saved: the user creates the class.
 */
const AssistantScheduleCard = ({
  card, className, disabled = false, onShowMeHow
}: Props) => {
  const { classes } = useStyles();
  const openLink = useOpenAssistantLink();
  const [showConflicts, setShowConflicts] = useState(false);

  const schedule = card.schedule;
  if (card.type !== "schedule" || !schedule) {
    return null;
  }

  const sessions = schedule.sessions || [];
  const changes = schedule.changes || [];
  const conflicts: AssistantConflict[] = (schedule.conflicts || []).filter(conflict => conflict && CONFLICT_LABELS[conflict.type]);
  const conflictCount = typeof schedule.conflictCount === "number" ? schedule.conflictCount : conflicts.length;
  const conflictsId = `assistant-schedule-conflicts-${schedule.courseId}-${sessions[0]?.date || ""}`;

  return (
    <section aria-label={card.title || $t("assistant_schedule")} className={clsx(classes.card, className)}>
      <span className={classes.label}>{$t("assistant_schedule")}</span>
      {card.title && <h3 className={classes.title}>{card.title}</h3>}
      <span className={classes.summary}>
        {sessions.length === 1 ? $t("assistant_schedule_sessions_one") : $t("assistant_schedule_sessions", [sessions.length])}
        {typeof schedule.places === "number" && ` · ${$t("assistant_schedule_places", [schedule.places])}`}
        {schedule.siteName && ` · ${schedule.siteName}`}
      </span>
      <ol aria-label={$t("assistant_schedule_sessions_label")} className={classes.sessions}>
        {sessions.map(session => (
          <li
            key={session.sessionNumber}
            className={clsx(classes.session, session.unresolved ? classes.unresolved : session.changed && classes.changed)}
          >
            <span className={classes.date}>{`${session.sessionNumber}. ${formatDay(session.date, "EEE d MMM yyyy")}`}</span>
            {" "}
            <span className={classes.details}>
              {`${session.start}–${session.end}`}
              {` · ${session.roomName || $t("assistant_schedule_no_room")}`}
              {` · ${session.tutorName || $t("assistant_schedule_no_tutor")}`}
            </span>
            {session.unresolved && (
              <span className={classes.clashLeft}>{` · ${$t("assistant_schedule_clash_left")}`}</span>
            )}
          </li>
        ))}
      </ol>
      {(changes.length > 0 || conflicts.length > 0) && (
        <div role="note" className={classes.changesCallout}>
          <WarningRoundedIcon aria-hidden="true" className={classes.calloutIcon} />
          <div className={classes.calloutBody}>
            <h4 className={classes.calloutHeading}>
              {schedule.unresolvedCount === 1 && $t("assistant_schedule_changes_unresolved_one")}
              {schedule.unresolvedCount > 1 && $t("assistant_schedule_changes_unresolved", [schedule.unresolvedCount])}
              {!(schedule.unresolvedCount > 0) && $t("assistant_schedule_changes")}
            </h4>
            {changes.length > 0 && (
              <ul className={classes.calloutList}>
                {changes.map((change, index) => <li key={index}>{change}</li>)}
              </ul>
            )}
            {conflicts.length > 0 && (
              <Button
                size="small"
                variant="outlined"
                color="primary"
                aria-expanded={showConflicts}
                aria-controls={conflictsId}
                onClick={() => setShowConflicts(!showConflicts)}
                className={clsx(classes.secondaryButton, classes.showConflicts)}
              >
                {showConflicts ? $t("assistant_schedule_hide_conflicts") : $t("assistant_schedule_show_conflicts")}
              </Button>
            )}
            {showConflicts && (
              <ul id={conflictsId} aria-label={$t("assistant_schedule_conflicts_label")} className={classes.conflicts}>
                {conflicts.map((conflict, index) => (
                  <li key={index}>
                    <span className={classes.date}>{formatDay(conflict.date, "EEE d MMM")}</span>
                    {" "}
                    <span>{`${$t(CONFLICT_LABELS[conflict.type])}: ${conflict.name || ""}`}</span>
                    {(conflict.sessions || []).map((session, sessionIndex) => (
                      <div key={sessionIndex} className={classes.conflictSession}>
                        <span>
                          {session.classCode}
                          {session.start && session.end && ` ${session.start}–${session.end}`}
                          {session.roomName && ` · ${session.roomName}`}
                        </span>
                        {isAppRoute(session.route) && (
                          <a
                            href={session.route}
                            onClick={e => openLink(e, classLink(session))}
                            aria-label={$t("assistant_open_class", [session.classCode])}
                            className={classes.open}
                          >
                            {$t("assistant_open")}
                          </a>
                        )}
                      </div>
                    ))}
                  </li>
                ))}
                {conflictCount > conflicts.length && (
                  <li>{$t("assistant_conflicts_listed", [conflicts.length])}</li>
                )}
              </ul>
            )}
          </div>
        </div>
      )}
      {onShowMeHow && (
        <div className={classes.actions}>
          <Button size="small" variant="outlined" color="primary" disabled={disabled} onClick={onShowMeHow} className={classes.secondaryButton}>
            {$t("assistant_show_me_how")}
          </Button>
        </div>
      )}
      <span className={classes.note}>
        <LockRoundedIcon aria-hidden="true" className={classes.noteIcon} />
        {$t("assistant_schedule_not_saved")}
      </span>
    </section>
  );
};

export default AssistantScheduleCard;
