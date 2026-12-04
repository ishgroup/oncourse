/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import Button from '@mui/material/Button';
import { alpha } from '@mui/material/styles';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React, { useEffect, useRef, useState } from 'react';
import { assistantAppearStyle } from '../utils/motion';

// how long "Copied" shows on the button
const COPIED_MS = 2000;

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
    border: `1px dashed ${alpha(theme.palette.text.primary, 0.24)}`
  },
  label: {
    fontSize: "0.6875rem",
    fontWeight: 700,
    letterSpacing: "0.08em",
    color: theme.palette.primary.main
  },
  meta: {
    fontSize: "0.8125rem",
    color: theme.palette.text.secondary,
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
    color: theme.palette.text.secondary
  },
  actions: {
    display: "flex",
    alignItems: "center",
    gap: theme.spacing(1),
    marginTop: theme.spacing(0.5)
  },
  action: {
    height: 30,
    borderRadius: 8,
    textTransform: "none",
    fontWeight: 600
  }
}));

/**
 * @return the text the Copy button puts on the clipboard: the subject, if any, then the message
 */
export const draftText = (card: AssistantCard): string => (card.subject
  ? `${$t("assistant_draft_subject", [card.subject])}\n\n${card.body}`
  : card.body);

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
      <span className={classes.note}>{$t("assistant_draft_not_sent")}</span>
      <div className={classes.actions}>
        <Button
          size="small"
          variant="outlined"
          color="primary"
          onClick={copy}
          className={classes.action}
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
