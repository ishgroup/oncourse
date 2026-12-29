/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import CloseIcon from '@mui/icons-material/Close';
import IconButton from '@mui/material/IconButton';
import { alpha } from '@mui/material/styles';
import Typography from '@mui/material/Typography';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { useAppDispatch, useAppSelector } from '../../../common/utils/hooks/redux';
import { clearAssistantPrefill } from '../actions';
import { assistantAppearStyle } from '../utils/motion';
import { assistantColors } from '../utils/styles';

/*
 * Fields that a link of the onCourse Assistant prefilled are marked on the screen it opened, until the user leaves it:
 * the user reviews them before saving. Form fields of edit views are marked by FormField; other prefilled parts of a
 * screen are wrapped in AssistantPrefilledMark, and screens without such parts show AssistantPrefilledNotice.
 */

const useStyles = makeAppStyles()(theme => ({
  mark: {
    ...assistantAppearStyle("top left"),
    position: "relative",
    borderRadius: 6,
    padding: theme.spacing(0.5, 1),
    margin: theme.spacing(-0.5, -1),
    backgroundColor: assistantColors(theme).prefilled,
    boxShadow: `inset 0 0 0 1px ${alpha(theme.palette.primary.main, 0.45)}`
  },
  unmarked: {
    display: "contents"
  },
  hint: {
    display: "block",
    marginTop: theme.spacing(0.25),
    fontSize: "0.75rem",
    color: assistantColors(theme).accentText
  },
  notice: {
    ...assistantAppearStyle("top center"),
    position: "fixed",
    top: theme.spacing(1),
    left: "50%",
    transform: "translateX(-50%)",
    zIndex: theme.zIndex.appBar + 1,
    display: "flex",
    alignItems: "center",
    gap: theme.spacing(1),
    padding: theme.spacing(0.5, 0.5, 0.5, 1.5),
    borderRadius: 16,
    color: assistantColors(theme).accentText,
    backgroundColor: theme.palette.background.paper,
    boxShadow: `inset 0 0 0 1px ${alpha(theme.palette.primary.main, 0.45)}, 0 2px 6px ${alpha(theme.palette.common.black, 0.08)}`,
    fontSize: "0.8125rem"
  }
}));

/**
 * @return true if a link of the onCourse Assistant prefilled the field of the screen shown
 */
export const useAssistantPrefilled = (field: string): boolean => useAppSelector(
  state => Boolean(field && state.assistant?.prefill?.fields.includes(field))
);

/**
 * @return the screen an assistant's link prefilled, while it is shown, or null
 */
export const useAssistantPrefilledScreen = (): string => useAppSelector(state => state.assistant?.prefill?.screen || null);

export const AssistantPrefilledHint = () => {
  const { classes } = useStyles();
  return (
    <Typography component="span" className={classes.hint}>
      <span aria-hidden="true">✦ </span>
      {$t("prefilled_by_oncourse_assistant")}
    </Typography>
  );
};

interface MarkProps {
  // the prefilled field, as the link names it
  field: string;
  children: React.ReactNode;
}

/**
 * Highlights its content with a hint while the field is prefilled. The same element wraps the content either way, so
 * the content isn't mounted afresh when the mark comes or goes, and an input being typed in keeps its focus and state.
 * Unmarked, it takes no box of its own, so the layout stays as without it.
 */
export const AssistantPrefilledMark = ({ field, children }: MarkProps) => {
  const { classes } = useStyles();
  const prefilled = useAssistantPrefilled(field);

  return (
    <div className={prefilled ? classes.mark : classes.unmarked} data-assistant-prefilled={prefilled ? field : undefined}>
      {children}
      {prefilled && <AssistantPrefilledHint />}
    </div>
  );
};

/**
 * Tells that the screen was prefilled, for screens whose prefilled parts aren't marked one by one, e.g. checkout.
 */
export const AssistantPrefilledNotice = ({ screen }: { screen: string }) => {
  const { classes } = useStyles();
  const dispatch = useAppDispatch();
  const prefilledScreen = useAssistantPrefilledScreen();

  if (prefilledScreen !== screen) {
    return null;
  }
  return (
    <div role="status" className={classes.notice}>
      <span aria-hidden="true">✦</span>
      {$t("prefilled_by_oncourse_assistant_review")}
      <IconButton size="small" aria-label={$t("close")} onClick={() => dispatch(clearAssistantPrefill())}>
        <CloseIcon fontSize="small" />
      </IconButton>
    </div>
  );
};
