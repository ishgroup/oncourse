/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard, AssistantConflict, AssistantConflictSession, AssistantConflictType } from '@api/model';
import $t from '@t';
import { alpha } from '@mui/material/styles';
import clsx from 'clsx';
import { format, parseISO } from 'date-fns';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { assistantAppearStyle } from '../utils/motion';
import { isAppRoute, useOpenAssistantLink } from './AssistantLinkCard';

const useStyles = makeAppStyles()(theme => ({
  card: {
    ...assistantAppearStyle("bottom left"),
    alignSelf: "flex-start",
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.75),
    maxWidth: "88%",
    padding: theme.spacing(1.25, 2),
    borderRadius: 12,
    color: theme.palette.text.primary,
    backgroundColor: theme.palette.background.paper,
    border: `1px solid ${alpha(theme.palette.text.primary, 0.12)}`
  },
  label: {
    fontSize: "0.6875rem",
    fontWeight: 700,
    letterSpacing: "0.08em",
    color: theme.palette.primary.main
  },
  title: {
    margin: 0,
    fontSize: "0.9rem",
    fontWeight: 600,
    lineHeight: 1.4,
    overflowWrap: "anywhere"
  },
  summary: {
    fontSize: "0.8125rem",
    color: theme.palette.text.secondary
  },
  group: {
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.5)
  },
  groupTitle: {
    margin: 0,
    fontSize: "0.8125rem",
    fontWeight: 600
  },
  rows: {
    margin: 0,
    padding: 0,
    listStyle: "none",
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.5),
    fontSize: "0.8125rem",
    lineHeight: 1.5
  },
  row: {
    paddingLeft: theme.spacing(1),
    borderLeft: `2px solid ${alpha(theme.palette.primary.main, 0.35)}`,
    overflowWrap: "anywhere"
  },
  date: {
    fontWeight: 600
  },
  sessions: {
    margin: 0,
    padding: 0,
    listStyle: "none"
  },
  session: {
    display: "flex",
    alignItems: "baseline",
    gap: theme.spacing(0.75),
    color: theme.palette.text.secondary
  },
  open: {
    color: theme.palette.primary.main,
    fontWeight: 600,
    "&:focus-visible": {
      outline: `2px solid ${theme.palette.primary.main}`,
      outlineOffset: 2
    }
  },
  note: {
    fontSize: "0.75rem",
    color: theme.palette.text.secondary
  }
}));

// the kinds of conflict the card lists, in this order, with their headings
const CONFLICT_TYPES: { type: AssistantConflictType; label: "assistant_conflict_room" | "assistant_conflict_tutor" | "assistant_conflict_holiday" }[] = [
  { type: "room", label: "assistant_conflict_room" },
  { type: "tutor", label: "assistant_conflict_tutor" },
  { type: "holiday", label: "assistant_conflict_holiday" }
];

/**
 * @return the day in the pattern, e.g. Wed 2 Dec, or the value as it is if it isn't a date
 */
const formatDay = (date: string, pattern: string): string => {
  try {
    return format(parseISO(date), pattern);
  } catch (e) {
    return date || "";
  }
};

/**
 * @return a link to the session's class, opened as a link card of the assistant
 */
const classLink = (session: AssistantConflictSession): AssistantCard => ({
  type: "link",
  title: session.classCode,
  route: session.route,
  entity: "CourseClass",
  entityId: session.classId,
  prefilledFields: []
});

interface Props {
  card: AssistantCard;
  className?: string;
}

/**
 * The timetable conflicts of a date range the onCourse Assistant found: how many, the range, and the room, tutor and
 * holiday clashes by kind, each with links that open its classes in the app.
 */
const AssistantConflictsCard = ({ card, className }: Props) => {
  const { classes } = useStyles();
  const openLink = useOpenAssistantLink();

  if (card.type !== "conflicts") {
    return null;
  }

  const conflicts: AssistantConflict[] = (card.conflicts || []).filter(conflict => conflict && CONFLICT_TYPES.some(kind => kind.type === conflict.type));
  const count = typeof card.conflictCount === "number" ? card.conflictCount : conflicts.length;
  const from = formatDay(card.fromDate, "d MMM yyyy");
  const to = formatDay(card.toDate, "d MMM yyyy");
  const range = card.fromDate === card.toDate ? from : `${from} – ${to}`;

  return (
    <section aria-label={card.title || $t("assistant_conflicts")} className={clsx(classes.card, className)}>
      <span className={classes.label}>{$t("assistant_conflicts")}</span>
      {card.title && <h3 className={classes.title}>{card.title}</h3>}
      <span className={classes.summary}>
        {count === 1 ? $t("assistant_conflicts_found_one") : $t("assistant_conflicts_found", [count])}
        {range && ` · ${range}`}
        {card.siteName && ` · ${$t("assistant_conflicts_site", [card.siteName])}`}
      </span>
      {count === 0 && (
        <span role="note" className={classes.summary}>{$t("assistant_no_conflicts")}</span>
      )}
      {CONFLICT_TYPES.map(({ type, label }) => {
        const rows = conflicts.filter(conflict => conflict.type === type);
        if (!rows.length) {
          return null;
        }
        return (
          <div key={type} className={classes.group}>
            <h4 className={classes.groupTitle}>{`${$t(label)} (${rows.length})`}</h4>
            <ul className={classes.rows}>
              {rows.map((conflict, index) => (
                <li key={index} className={classes.row}>
                  <span className={classes.date}>{formatDay(conflict.date, "EEE d MMM")}</span>
                  {" "}
                  <span>{conflict.name || (type === "tutor" ? $t("assistant_conflict_tutor_unnamed") : "")}</span>
                  <ul className={classes.sessions}>
                    {(conflict.sessions || []).map((session, sessionIndex) => (
                      <li key={sessionIndex} className={classes.session}>
                        <span>
                          {session.classCode}
                          {session.start && session.end && ` ${session.start}–${session.end}`}
                          {type !== "room" && session.roomName && ` · ${session.roomName}`}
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
                      </li>
                    ))}
                  </ul>
                </li>
              ))}
            </ul>
          </div>
        );
      })}
      {count > conflicts.length && conflicts.length > 0 && (
        <span role="note" className={classes.note}>{$t("assistant_conflicts_listed", [conflicts.length])}</span>
      )}
    </section>
  );
};

export default AssistantConflictsCard;
