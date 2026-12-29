/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import clsx from 'clsx';
import { format, isValid, parseISO } from 'date-fns';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { assistantAppearStyle } from '../utils/motion';
import { assistantCardStyle, assistantColors, assistantLabelStyle } from '../utils/styles';

// the look follows the SST-266 mock: the student's name as the heading, a compact table, and the source with the time
const useStyles = makeAppStyles()(theme => ({
  card: {
    ...assistantAppearStyle("bottom left"),
    alignSelf: "stretch",
    ...assistantCardStyle(theme)
  },
  title: {
    ...assistantLabelStyle(theme),
    margin: 0,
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
      color: assistantColors(theme).mutedText,
      padding: theme.spacing(0.5, 1, 0.5, 0),
      borderBottom: `1px solid ${theme.palette.divider}`
    },
    "& td": {
      verticalAlign: "top",
      padding: theme.spacing(0.5, 1, 0.5, 0),
      borderBottom: `1px solid ${assistantColors(theme).bubbleBorder}`,
      overflowWrap: "anywhere"
    },
    "& tr:last-child td": {
      borderBottom: "none"
    }
  },
  footer: {
    fontSize: "0.75rem",
    color: assistantColors(theme).mutedText
  }
}));

// the offset at the end of an ISO 8601 time
const OFFSET = /(?:Z|([+-]\d{2}:\d{2}))$/;

/**
 * @return the time a card is as of, e.g. 18 Nov 2026, 10:42 AM, or the text as it came if it isn't a time. It is the
 * server's own time, as in the assistant's replies; where the browser's differs, its offset follows: (UTC+11:00)
 */
export const formatAsOf = (asOf: string): string => {
  const instant = asOf ? parseISO(asOf) : null;
  if (!instant || !isValid(instant)) {
    return asOf || "";
  }
  const pattern = "d MMM yyyy, h:mm a";
  const [zone, offset = "+00:00"] = OFFSET.exec(asOf) || [];
  if (!zone || format(instant, "xxx") === offset) {
    return format(instant, pattern);
  }
  return `${format(parseISO(asOf.slice(0, -zone.length)), pattern)} (UTC${offset === "+00:00" ? "" : offset})`;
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
