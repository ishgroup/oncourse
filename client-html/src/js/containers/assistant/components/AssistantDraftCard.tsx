/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import LockRoundedIcon from '@mui/icons-material/LockRounded';
import Button from '@mui/material/Button';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React, { useEffect, useRef, useState } from 'react';
import { assistantAppearStyle } from '../utils/motion';
import {
  assistantButtonStyles,
  assistantCardStyle,
  assistantColors,
  assistantInlineIconStyle,
  assistantLabelStyle,
  assistantNoteStyle
} from '../utils/styles';

// how long "Copied" shows on the button
const COPIED_MS = 2000;

const useStyles = makeAppStyles()(theme => ({
  ...assistantButtonStyles(theme),
  card: {
    ...assistantAppearStyle("bottom left"),
    alignSelf: "flex-start",
    ...assistantCardStyle(theme),
    maxWidth: "88%",
    // a draft, not sent
    borderStyle: "dashed",
    borderColor: assistantColors(theme).neutralBorder
  },
  label: assistantLabelStyle(theme),
  meta: {
    fontSize: "0.8125rem",
    color: assistantColors(theme).mutedText,
    overflowWrap: "anywhere"
  },
  subject: {
    margin: 0,
    fontSize: "0.9rem",
    fontWeight: 600,
    lineHeight: 1.4,
    overflowWrap: "anywhere"
  },
  body: {
    margin: 0,
    fontSize: "0.875rem",
    lineHeight: 1.5,
    whiteSpace: "pre-wrap",
    overflowWrap: "anywhere"
  },
  note: {
    fontSize: "0.75rem",
    color: assistantColors(theme).mutedText
  },
  actions: {
    display: "flex",
    alignItems: "center",
    gap: theme.spacing(1),
    marginTop: theme.spacing(0.5)
  },
  // the reassurance that nothing is sent, after a lock
  sentNote: assistantNoteStyle(theme),
  noteIcon: assistantInlineIconStyle
}));

/**
 * @return the text the Copy button puts on the clipboard, as the card shows it: the subject, if any, then the message
 */
export const draftText = (card: AssistantCard): string => (card.subject ? `${card.subject}\n\n${card.body}` : card.body);

interface Props {
  card: AssistantCard;
  className?: string;
}

/**
 * A message the onCourse Assistant drafted, for the user to copy and send themselves. It sends nothing and opens no
 * screen: Copy only puts the text on the clipboard.
 */
const AssistantDraftCard = ({ card, className }: Props) => {
  const { classes } = useStyles();
  const [copied, setCopied] = useState<boolean>(false);
  const [copyFailed, setCopyFailed] = useState<boolean>(false);
  const copiedTimer = useRef<ReturnType<typeof setTimeout>>(null);

  useEffect(() => () => clearTimeout(copiedTimer.current), []);

  if (typeof card.body !== "string" || !card.body.trim()) {
    return null;
  }

  const copy = () => {
    const failed = () => {
      setCopied(false);
      setCopyFailed(true);
    };
    try {
      navigator.clipboard.writeText(draftText(card)).then(() => {
        setCopyFailed(false);
        setCopied(true);
        clearTimeout(copiedTimer.current);
        copiedTimer.current = setTimeout(() => setCopied(false), COPIED_MS);
      }, failed);
    } catch (e) {
      // no clipboard, e.g. outside https
      failed();
    }
  };

  return (
    <section aria-label={$t("assistant_draft_message")} className={clsx(classes.card, className)}>
      <span className={classes.label}>{$t("assistant_draft")}</span>
      {card.recipients && <span className={classes.meta}>{$t("assistant_draft_to", [card.recipients])}</span>}
      {card.subject && <h3 className={classes.subject}>{card.subject}</h3>}
      <p className={classes.body}>{card.body}</p>
      <span className={classes.sentNote}>
        <LockRoundedIcon aria-hidden="true" className={classes.noteIcon} />
        {$t("assistant_draft_not_sent")}
      </span>
      <div className={classes.actions}>
        <Button
          size="small"
          variant="outlined"
          color="primary"
          onClick={copy}
          className={classes.secondaryButton}
        >
          {copied ? $t("assistant_draft_copied") : $t("assistant_draft_copy")}
        </Button>
        <span role="status" className={classes.note}>
          {copyFailed ? $t("assistant_draft_copy_failed") : ""}
        </span>
      </div>
    </section>
  );
};

export default AssistantDraftCard;
