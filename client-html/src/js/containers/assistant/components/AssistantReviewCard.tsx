/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard, AssistantChangeStatus, AssistantSideEffectType } from '@api/model';
import $t from '@t';
import CheckRoundedIcon from '@mui/icons-material/CheckRounded';
import EventRoundedIcon from '@mui/icons-material/EventRounded';
import LanguageRoundedIcon from '@mui/icons-material/LanguageRounded';
import LockRoundedIcon from '@mui/icons-material/LockRounded';
import MailOutlineRoundedIcon from '@mui/icons-material/MailOutlineRounded';
import MeetingRoomRoundedIcon from '@mui/icons-material/MeetingRoomRounded';
import WarningRoundedIcon from '@mui/icons-material/WarningRounded';
import Button from '@mui/material/Button';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { AssistantReviewState } from '../model';
import { assistantAppearStyle } from '../utils/motion';
import {
  assistantButtonStyles,
  assistantColors,
  assistantInlineIconStyle,
  assistantLabelStyle,
  assistantNoteStyle,
  assistantProposalStyle,
  assistantSuccessStyle,
  assistantTitleStyle,
  assistantWarningStyle
} from '../utils/styles';

// the look follows the SST-260 mock's PROPOSED CHANGE card: cream, rows with thin lines between them, the old value
// struck through and the new one bold, and what to know first in a yellow callout
const useStyles = makeAppStyles()(theme => ({
  ...assistantButtonStyles(theme),
  card: {
    ...assistantAppearStyle("bottom left"),
    ...assistantProposalStyle(theme),
    alignSelf: "flex-start",
    maxWidth: "88%"
  },
  label: assistantLabelStyle(theme),
  title: assistantTitleStyle,
  changes: {
    maxHeight: 240,
    overflowY: "auto"
  },
  table: {
    width: "100%",
    borderCollapse: "collapse",
    fontSize: "0.8125rem",
    lineHeight: 1.4,
    "& th, & td": {
      padding: theme.spacing(0.5, 0.75, 0.5, 0),
      textAlign: "left",
      verticalAlign: "top",
      overflowWrap: "anywhere",
      borderBottom: `1px solid ${assistantColors(theme).proposalDivider}`
    },
    "& th, & tbody td:first-of-type, & tbody td:nth-of-type(2)": {
      color: theme.palette.text.secondary
    },
    "& th": {
      fontWeight: 600
    },
    "& tbody tr:last-child td": {
      borderBottom: "none"
    }
  },
  before: {
    color: theme.palette.text.secondary,
    textDecoration: "line-through"
  },
  // keeps the line breaks of a value, e.g. the whole text of a plain email an automation sends, so it reads as sent
  after: {
    fontWeight: 700,
    color: theme.palette.text.primary,
    whiteSpace: "pre-wrap",
    overflowWrap: "anywhere"
  },
  // what the clash check found for a new room or tutor, after the new value: "✓ free" in green, "⚠ clash" in red
  rowStatus: {
    display: "inline-flex",
    alignItems: "center",
    gap: theme.spacing(0.25),
    marginLeft: theme.spacing(0.75),
    fontWeight: 600,
    whiteSpace: "nowrap"
  },
  rowStatusOk: assistantSuccessStyle(theme),
  rowStatusClash: {
    color: theme.palette.error.main
  },
  rowStatusIcon: {
    fontSize: "1.1em"
  },
  // a side effect with an icon in place of its bullet: 📅 a date move, 🏫 the bookings kept, 🌐 a website listing,
  // ✉ a message to students
  sideEffectWithIcon: {
    display: "flex",
    alignItems: "flex-start",
    gap: theme.spacing(0.75),
    listStyle: "none",
    marginLeft: theme.spacing(-2.5)
  },
  sideEffectIcon: {
    ...assistantInlineIconStyle,
    color: theme.palette.text.secondary
  },
  heading: {
    ...assistantLabelStyle(theme),
    margin: theme.spacing(0.5, 0, 0)
  },
  // what to know first: the yellow callout after a ⚠
  warningsCallout: assistantWarningStyle(theme),
  calloutIcon: {
    ...assistantInlineIconStyle,
    color: theme.palette.text.primary
  },
  calloutBody: {
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.25),
    minWidth: 0
  },
  calloutHeading: {
    margin: 0,
    fontSize: "0.8125rem",
    fontWeight: 700
  },
  calloutList: {
    margin: 0,
    paddingLeft: theme.spacing(2.25)
  },
  list: {
    margin: 0,
    paddingLeft: theme.spacing(2.5),
    fontSize: "0.8125rem",
    lineHeight: 1.5,
    overflowWrap: "anywhere"
  },
  problems: {
    color: theme.palette.error.main
  },
  status: {
    display: "flex",
    alignItems: "flex-start",
    gap: theme.spacing(0.5),
    fontSize: "0.8125rem",
    fontWeight: 600
  },
  // the change is saved
  done: assistantSuccessStyle(theme),
  statusIcon: assistantInlineIconStyle,
  // the reassurance that nothing changes before Confirm, after a lock
  confirmNote: assistantNoteStyle(theme),
  noteIcon: assistantInlineIconStyle,
  error: {
    fontSize: "0.8125rem",
    color: theme.palette.error.main
  },
  actions: {
    display: "flex",
    flexWrap: "wrap",
    gap: theme.spacing(1),
    marginTop: theme.spacing(0.5)
  }
}));

// what the card says once the change set no longer waits for the user, or is being applied
const STATUS_TEXT = {
  applying: "assistant_change_applying",
  applied: "assistant_change_applied",
  cancelled: "assistant_change_cancelled",
  stale: "assistant_change_stale",
  expired: "assistant_change_expired",
  undoing: "assistant_change_undoing",
  undone: "assistant_change_undone"
};

// what the clash check found for a new room or tutor; a row without a status shows its value alone
const CHANGE_STATUS = {
  free: { text: "assistant_review_status_free", ok: true },
  available: { text: "assistant_review_status_available", ok: true },
  clash: { text: "assistant_review_status_clash", ok: false },
  busy: { text: "assistant_review_status_busy", ok: false }
} as const satisfies Record<AssistantChangeStatus, { text: string; ok: boolean }>;

// the icon of a side effect by its kind; other, or a kind a newer server sends, keeps the bullet
const SIDE_EFFECT_ICONS: Partial<Record<AssistantSideEffectType, typeof EventRoundedIcon>> = {
  "date_move": EventRoundedIcon,
  "booking_kept": MeetingRoomRoundedIcon,
  website: LanguageRoundedIcon,
  message: MailOutlineRoundedIcon
};

const List = ({ items, className }: { items: string[]; className?: string }) => (
  <ul className={className}>
    {items.map((item, index) => (
      <li key={index}>{item}</li>
    ))}
  </ul>
);

interface Props {
  card: AssistantCard;
  className?: string;
  // the decision on its way to the server, or its error
  review?: AssistantReviewState;
  // a message can't be sent now
  disabled?: boolean;
  onConfirm: () => void;
  // Check again on a card still being applied: reads the status, never confirms
  onCheckAgain: () => void;
  onEdit: () => void;
  onShowMeHow: () => void;
  onCancel: () => void;
  // Undo on a card whose change was applied, while the server says it can still be undone
  onUndo?: () => void;
}

/**
 * A change the assistant proposed: the records before and after, what it doesn't affect, what to know first and what
 * else happens on Confirm that can't be undone, e.g. automations that message students or website listings.
 * Only the user confirms it, here; Confirm is offered only when the server says they may make every change. Once
 * applied, only the user undoes it, here, while the server says it can still be undone.
 */
const AssistantReviewCard = ({
  card, className, review, disabled = false, onConfirm, onCheckAgain, onEdit, onShowMeHow, onCancel, onUndo
}: Props) => {
  const { classes } = useStyles();

  const changes = card.changes || [];
  const notAffected = card.notAffected || [];
  const warnings = card.warnings || [];
  const sideEffects = card.sideEffects || [];
  // the kinds count only when there is one for each side effect, from a server that sends them
  const sideEffectTypes = card.sideEffectTypes?.length === sideEffects.length ? card.sideEffectTypes : [];
  const problems = card.problems || [];
  const notUndoable = card.notUndoable || [];
  const waiting = !card.status || card.status === "proposed";
  // still being applied or undone by another request when the server answered: Check again asks how it ended, and
  // never confirms or undoes; if that request failed before saving, the card offers Confirm or Undo again
  const applying = card.status === "applying" || card.status === "undoing";
  const undoable = card.status === "applied" && Boolean(card.canUndo) && Boolean(onUndo);
  const busy = disabled || Boolean(review?.pending);

  return (
    <section aria-label={card.title || $t("assistant_review")} className={clsx(classes.card, className)}>
      <span className={classes.label}>{$t("assistant_review")}</span>
      {card.title && <h3 className={classes.title}>{card.title}</h3>}
      {changes.length > 0 && (
        <div className={classes.changes}>
          <table className={classes.table} aria-label={$t("assistant_review_changes")}>
            <thead>
              <tr>
                <th scope="col">{$t("assistant_review_record")}</th>
                <th scope="col">{$t("assistant_review_field")}</th>
                <th scope="col">{$t("assistant_review_before")}</th>
                <th scope="col">{$t("assistant_review_after")}</th>
              </tr>
            </thead>
            <tbody>
              {changes.map((change, index) => {
                const status = CHANGE_STATUS[change.status];
                const StatusIcon = status?.ok ? CheckRoundedIcon : WarningRoundedIcon;
                return (
                  <tr key={`${change.entity}-${change.entityId}-${index}`}>
                    <td>{change.record}</td>
                    <td>{change.field}</td>
                    <td className={classes.before}>{change.before}</td>
                    <td className={classes.after}>
                      {change.after}
                      {status && (
                        <span className={clsx(classes.rowStatus, status.ok ? classes.rowStatusOk : classes.rowStatusClash)}>
                          <StatusIcon aria-hidden="true" className={classes.rowStatusIcon} />
                          {$t(status.text)}
                        </span>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
      {notAffected.length > 0 && (
        <>
          <h4 className={classes.heading}>{$t("assistant_review_not_affected")}</h4>
          <List items={notAffected} className={classes.list} />
        </>
      )}
      {warnings.length > 0 && (
        <div className={classes.warningsCallout}>
          <WarningRoundedIcon aria-hidden="true" className={classes.calloutIcon} />
          <div className={classes.calloutBody}>
            <h4 className={classes.calloutHeading}>{$t("assistant_review_warnings")}</h4>
            <List items={warnings} className={classes.calloutList} />
          </div>
        </div>
      )}
      {(waiting || undoable) && notUndoable.length > 0 && (
        <>
          <h4 className={classes.heading}>{$t("assistant_review_not_undoable")}</h4>
          <List items={notUndoable} className={classes.list} />
        </>
      )}
      {waiting && sideEffects.length > 0 && (
        <>
          <h4 id={`${card.changeSetId}-side-effects`} className={classes.heading}>{$t("assistant_review_side_effects")}</h4>
          <ul aria-labelledby={`${card.changeSetId}-side-effects`} className={classes.list}>
            {sideEffects.map((item, index) => {
              const Icon = SIDE_EFFECT_ICONS[sideEffectTypes[index]];
              return Icon ? (
                <li key={index} className={classes.sideEffectWithIcon} data-side-effect-type={sideEffectTypes[index]}>
                  <Icon aria-hidden="true" className={classes.sideEffectIcon} />
                  <span>{item}</span>
                </li>
              ) : (
                <li key={index}>{item}</li>
              );
            })}
          </ul>
        </>
      )}
      {waiting && problems.length > 0 && (
        <>
          <h4 className={classes.heading}>{$t("assistant_review_problems")}</h4>
          <List items={problems} className={clsx(classes.list, classes.problems)} />
        </>
      )}
      {STATUS_TEXT[card.status] && (
        <span role="status" className={clsx(classes.status, card.status === "applied" && classes.done)}>
          {card.status === "applied" && <CheckRoundedIcon aria-hidden="true" className={classes.statusIcon} />}
          {$t(STATUS_TEXT[card.status])}
        </span>
      )}
      {review?.error && <span role="alert" className={classes.error}>{review.error}</span>}
      {applying && (
        <div className={classes.actions}>
          <Button size="small" variant="outlined" color="primary" disabled={busy} onClick={onCheckAgain} className={classes.secondaryButton}>
            {$t("assistant_review_check_again")}
          </Button>
        </div>
      )}
      {undoable && (
        <div className={classes.actions}>
          <Button size="small" variant="outlined" color="primary" disabled={busy} onClick={onUndo} className={classes.secondaryButton}>
            {$t("assistant_review_undo")}
          </Button>
        </div>
      )}
      {waiting && card.canConfirm && (
        <span className={classes.confirmNote}>
          <LockRoundedIcon aria-hidden="true" className={classes.noteIcon} />
          {$t("assistant_review_nothing_changes")}
        </span>
      )}
      {waiting && (
        <div className={classes.actions}>
          {card.canConfirm && (
            <Button
              size="small"
              variant="contained"
              color="primary"
              disabled={busy}
              disableElevation
              onClick={onConfirm}
              className={classes.primaryButton}
            >
              {$t("assistant_review_confirm")}
            </Button>
          )}
          <Button size="small" variant="outlined" color="primary" disabled={busy} onClick={onEdit} className={classes.secondaryButton}>
            {$t("assistant_review_edit")}
          </Button>
          <Button size="small" variant="outlined" color="primary" disabled={busy} onClick={onShowMeHow} className={classes.secondaryButton}>
            {$t("assistant_show_me_how")}
          </Button>
          <Button
            size="small"
            variant="outlined"
            color="inherit"
            disabled={busy}
            onClick={onCancel}
            className={classes.tertiaryButton}
          >
            {$t("assistant_review_cancel")}
          </Button>
        </div>
      )}
    </section>
  );
};

export default AssistantReviewCard;
