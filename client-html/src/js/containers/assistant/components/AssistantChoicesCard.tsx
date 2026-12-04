/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import Chip from '@mui/material/Chip';
import { alpha } from '@mui/material/styles';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { assistantAppearStyle } from '../utils/motion';

// the look follows the SST-266 mock: outlined chips under the question, e.g. "Jane Smith · b. 1992 · Parramatta"
const useStyles = makeAppStyles()(theme => ({
  card: {
    ...assistantAppearStyle("bottom left"),
    alignSelf: "flex-start",
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.75),
    maxWidth: "88%"
  },
  label: {
    fontSize: "0.6875rem",
    fontWeight: 700,
    letterSpacing: "0.08em",
    color: theme.palette.primary.main
  },
  choices: {
    display: "flex",
    flexWrap: "wrap",
    gap: theme.spacing(1)
  },
  choice: {
    height: "auto",
    minHeight: 32,
    borderRadius: 16,
    fontSize: "0.8125rem",
    color: theme.palette.text.primary,
    backgroundColor: theme.palette.background.paper,
    borderColor: alpha(theme.palette.primary.main, 0.35),
    "& .MuiChip-label": {
      whiteSpace: "normal",
      overflowWrap: "anywhere"
    },
    // a choice of an earlier question, or while a reply is on its way
    "&.Mui-disabled": {
      opacity: 1,
      color: theme.palette.text.disabled,
      backgroundColor: alpha(theme.palette.text.primary, 0.03),
      borderColor: theme.palette.divider
    }
  }
}));

interface Props {
  card: AssistantCard;
  className?: string;
  // sends the choice as the user's next message; the choices only show while they can be chosen, under the latest reply
  onChoose?: (message: string) => void;
  // a message can't be sent now
  disabled?: boolean;
}

/**
 * Records the onCourse Assistant asks the user to choose one of, e.g. the students a name matches. A choice clicked
 * is sent as the user's next message, which tells the record chosen.
 */
const AssistantChoicesCard = ({
  card, className, onChoose, disabled = false
}: Props) => {
  const { classes } = useStyles();

  const choices = (card.choices || []).filter(choice => choice?.label && choice?.message);
  if (!choices.length) {
    return null;
  }
  const choosable = Boolean(onChoose) && !disabled;

  return (
    <section aria-label={card.title || $t("assistant_choices")} className={clsx(classes.card, className)}>
      <span className={classes.label}>{$t("assistant_choose_one")}</span>
      <div className={classes.choices}>
        {choices.map((choice, index) => (
          <Chip
            key={index}
            label={choice.label}
            variant="outlined"
            clickable
            // still a button once it can't be chosen, so it reads the same
            disabled={!choosable}
            onClick={() => {
              if (choosable) {
                onChoose(choice.message);
              }
            }}
            className={classes.choice}
          />
        ))}
      </div>
    </section>
  );
};

export default AssistantChoicesCard;
