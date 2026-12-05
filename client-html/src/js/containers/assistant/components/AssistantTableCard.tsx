/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import { alpha } from '@mui/material/styles';
import clsx from 'clsx';
import { format, isValid, parseISO } from 'date-fns';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { assistantAppearStyle } from '../utils/motion';

// the look follows the SST-266 mock: the student's name as the heading, a compact table, and the source with the time
const useStyles = makeAppStyles()(theme => ({
  card: {
    ...assistantAppearStyle("bottom left"),
    alignSelf: "stretch",
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.75),
    padding: theme.spacing(1.25, 2),
    borderRadius: 12,
    color: theme.palette.text.primary,
    backgroundColor: theme.palette.background.paper,
    border: `1px solid ${alpha(theme.palette.text.primary, 0.12)}`
  },
  title: {
    margin: 0,
    fontSize: "0.75rem",
    fontWeight: 700,
    letterSpacing: "0.06em",
    textTransform: "uppercase",
    color: theme.palette.primary.main,
    overflowWrap: "anywhere"
  },
  scroll: {
    overflowX: "auto"
  },
  table: {
    width: "100%",
    borderCollapse: "collapse",
    fontSize: "0.8125rem",
    lineHeight: 1.4,
    "& th": {
      textAlign: "left",
      fontWeight: 600,
      color: theme.palette.text.secondary,
      padding: theme.spacing(0.5, 1, 0.5, 0),
      borderBottom: `1px solid ${theme.palette.divider}`
    },
    "& td": {
      verticalAlign: "top",
      padding: theme.spacing(0.5, 1, 0.5, 0),
      borderBottom: `1px solid ${alpha(theme.palette.text.primary, 0.05)}`,
      overflowWrap: "anywhere"
    },
    "& tr:last-child td": {
      borderBottom: "none"
    }
  },
  footer: {
    fontSize: "0.75rem",
    color: theme.palette.text.secondary
  }
}));

/**
 * @return the time a table is as of, e.g. 18 Nov 2026, 10:42 AM, or the text as it came if it isn't a time
 */
export const formatAsOf = (asOf: string): string => {
  const date = asOf ? parseISO(asOf) : null;
  return date && isValid(date) ? format(date, "d MMM yyyy, h:mm a") : asOf || "";
};

interface Props {
  card: AssistantCard;
  className?: string;
}

/**
 * Records the onCourse Assistant looked up, e.g. a student's enrolments, as a table under its reply, with the records
 * they come from and the time they are as of. The server builds it from records the user may view.
 */
const AssistantTableCard = ({ card, className }: Props) => {
  const { classes } = useStyles();

  const columns = card.columns || [];
  if (!columns.length) {
    return null;
  }
  const rows = (card.rows || []).filter(row => Array.isArray(row));

  return (
    <section aria-label={card.title || $t("assistant_records")} className={clsx(classes.card, className)}>
      <h3 className={classes.title}>{card.title || $t("assistant_records")}</h3>
      <div className={classes.scroll}>
        <table className={classes.table}>
          <thead>
            <tr>
              {columns.map((column, index) => (
                <th key={index} scope="col">{column}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row, rowIndex) => (
              <tr key={rowIndex}>
                {columns.map((column, index) => (
                  <td key={index}>{row[index] || ""}</td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {(card.source || card.asOf) && (
        <span className={classes.footer}>
          {[
            card.source && $t("assistant_source", [card.source]),
            card.asOf && $t("assistant_as_of", [formatAsOf(card.asOf)])
          ].filter(Boolean).join(" · ")}
        </span>
      )}
    </section>
  );
};

export default AssistantTableCard;
