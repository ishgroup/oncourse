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
import React from 'react';
import { assistantAppearStyle } from '../utils/motion';

// the look follows the SST-274 mock: numbered steps under the reply, "Read more" with the help page, and an offer to act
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
  steps: {
    margin: 0,
    paddingLeft: theme.spacing(2.5),
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.5),
    fontSize: "0.875rem",
    lineHeight: 1.5,
    overflowWrap: "anywhere"
  },
  readMore: {
    fontSize: "0.8125rem",
    color: theme.palette.text.secondary
  },
  helpLink: {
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
  },
  refusal: {
    borderColor: alpha(theme.palette.error.main, 0.35)
  },
  refusalLabel: {
    color: theme.palette.error.main
  },
  reason: {
    margin: 0,
    fontSize: "0.875rem",
    lineHeight: 1.5,
    overflowWrap: "anywhere"
  },
  whoCan: {
    fontSize: "0.8125rem",
    lineHeight: 1.5,
    color: theme.palette.text.secondary,
    overflowWrap: "anywhere"
  },
  actions: {
    display: "flex",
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
 * @return true for a link to open outside the app: only https, as the help pages are
 */
export const isHelpUrl = (url: string): boolean => {
  if (typeof url !== "string") {
    return false;
  }
  try {
    return new URL(url).protocol === "https:";
  } catch (e) {
    return false;
  }
};

/**
 * @return who can do what a refusal card refused: the access right and the roles with it, from onCourse
 */
export const whoCan = (card: AssistantCard): string => {
  if (card.accessRightStatus === "admin_only") {
    return $t("assistant_refusal_admin_only");
  }
  // the access right couldn't be read: an administrator knows who can
  if (!card.accessRight || card.accessRightStatus === "unknown") {
    return `${$t("assistant_refusal_ask_admin")} ${$t("assistant_refusal_admins_too")}`;
  }
  const roles = (card.roles || []).filter(role => typeof role === "string" && role.trim());
  let rolesText = $t("assistant_refusal_no_roles");
  if (card.accessRightStatus === "roles_unknown") {
    rolesText = $t("assistant_refusal_roles_unknown");
  } else if (roles.length) {
    rolesText = $t("assistant_refusal_roles", [roles.join(", ")]);
  }
  return [
    $t("assistant_refusal_access_right", [card.accessRight]),
    rolesText,
    $t("assistant_refusal_admins_too")
  ].join(" ");
};

interface Props {
  card: AssistantCard;
  className?: string;
  // "Do it for me" is offered: not with Guidance only on, only under the latest reply, and never for a refusal
  onDoItForMe?: () => void;
  // a message can't be sent now
  disabled?: boolean;
}

const AssistantStepsCard = ({
  card, className, onDoItForMe, disabled = false
}: Props) => {
  const { classes } = useStyles();

  const steps = (card.steps || []).filter(step => typeof step === "string" && step.trim());
  if (!steps.length) {
    return null;
  }
  const helpLink = isHelpUrl(card.helpUrl);
  // a refusal: what the assistant won't do, who can, and the steps to do it themselves
  const refusal = card.type === "refusal";

  return (
    <section
      aria-label={card.title || $t(refusal ? "assistant_refusal" : "assistant_steps")}
      className={clsx(classes.card, refusal && classes.refusal, className)}
    >
      <span className={clsx(classes.label, refusal && classes.refusalLabel)}>
        {$t(refusal ? "assistant_refusal" : "assistant_steps")}
      </span>
      {refusal && card.reason && <p className={classes.reason}>{card.reason}</p>}
      {refusal && <span role="note" className={classes.whoCan}>{whoCan(card)}</span>}
      {card.title && <h3 className={classes.title}>{card.title}</h3>}
      <ol className={classes.steps}>
        {steps.map((step, index) => (
          <li key={index}>{step}</li>
        ))}
      </ol>
      {helpLink && (
        <span className={classes.readMore}>
          {$t("assistant_read_more")}
          {": "}
          <a
            href={card.helpUrl}
            target="_blank"
            rel="noopener noreferrer"
            aria-label={`${card.helpTitle || card.helpUrl} (${$t("assistant_opens_in_new_tab")})`}
            className={classes.helpLink}
          >
            {card.helpTitle || card.helpUrl}
          </a>
          {card.helpRelease && ` (${$t("assistant_help_release", [card.helpRelease])})`}
        </span>
      )}
      {card.docsAvailable === false && (
        <span role="note" className={classes.note}>
          {$t("assistant_no_help_docs", [card.helpRelease || "?"])}
        </span>
      )}
      {onDoItForMe && !refusal && (
        <div className={classes.actions}>
          <Button
            size="small"
            variant="outlined"
            color="primary"
            disabled={disabled}
            onClick={onDoItForMe}
            className={classes.action}
          >
            {$t("assistant_do_it_for_me")}
          </Button>
        </div>
      )}
    </section>
  );
};

export default AssistantStepsCard;
