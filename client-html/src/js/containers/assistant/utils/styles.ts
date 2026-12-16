/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { alpha, darken, Theme } from '@mui/material/styles';

// the primary colour of the default onCourse theme, which the SST-260 mock is drawn in
const ONCOURSE_ORANGE = "#f7941d";

// the colours of the SST-260 mock, used as they are in the default light theme; its solid orange is the theme's
// primary colour, which keeps white text on it
const MOCK_COLORS = {
  accentText: "#d97706",
  link: "#b45309",
  bubble: "#f7f8fa",
  bubbleBorder: "#eceef1",
  proposal: "#fffaf0",
  proposalBorder: "#f5d9a8",
  proposalDivider: "#efe6d6",
  success: "#16a34a",
  warning: "#fef6d8",
  warningBorder: "#f3d27a",
  note: "#f3f4f6"
};

/**
 * @return the colours of the onCourse Assistant: the mock's in the default light theme, derived from the palette in the
 * dark and the other themes, so the panel follows the theme the user chose
 */
export const assistantColors = (theme: Theme) => {
  const { palette } = theme;
  const primary = palette.primary.main;
  const neutral = {
    accent: primary,
    // the text on the accent
    accentContrast: palette.primary.contrastText,
    neutralBorder: alpha(palette.text.primary, 0.18),
    divider: palette.divider
  };
  if (palette.mode !== "dark" && primary.toLowerCase() === ONCOURSE_ORANGE) {
    return { ...MOCK_COLORS, ...neutral };
  }
  return {
    accentText: primary,
    link: primary,
    bubble: alpha(palette.text.primary, 0.04),
    bubbleBorder: alpha(palette.text.primary, 0.08),
    proposal: alpha(primary, 0.06),
    proposalBorder: alpha(primary, 0.35),
    proposalDivider: alpha(primary, 0.18),
    success: palette.success.main,
    warning: alpha(palette.warning.main, 0.12),
    warningBorder: alpha(palette.warning.main, 0.5),
    note: alpha(palette.text.primary, 0.06),
    ...neutral
  };
};

const cardBase = (theme: Theme) => ({
  display: "flex",
  flexDirection: "column" as const,
  gap: theme.spacing(0.75),
  padding: theme.spacing(1.25, 2),
  borderRadius: 12,
  color: theme.palette.text.primary
});

/**
 * An answer box of the assistant: light grey with a faint border, as its reply bubbles
 */
export const assistantCardStyle = (theme: Theme) => {
  const colors = assistantColors(theme);
  return {
    ...cardBase(theme),
    backgroundColor: colors.bubble,
    border: `1px solid ${colors.bubbleBorder}`
  };
};

/**
 * A change the assistant proposes: cream with a light orange border
 */
export const assistantProposalStyle = (theme: Theme) => {
  const colors = assistantColors(theme);
  return {
    ...cardBase(theme),
    backgroundColor: colors.proposal,
    border: `1px solid ${colors.proposalBorder}`
  };
};

/**
 * The heading of a card, e.g. PROPOSED CHANGE: small uppercase orange letter-spaced text
 */
export const assistantLabelStyle = (theme: Theme) => ({
  fontSize: "0.6875rem",
  fontWeight: 700,
  letterSpacing: "0.08em",
  textTransform: "uppercase" as const,
  color: assistantColors(theme).accentText
});

export const assistantTitleStyle = {
  margin: 0,
  fontSize: "0.9rem",
  fontWeight: 600,
  lineHeight: 1.4,
  overflowWrap: "anywhere" as const
};

/**
 * A link in a card, e.g. to open a class
 */
export const assistantLinkStyle = (theme: Theme) => {
  const colors = assistantColors(theme);
  return {
    color: colors.link,
    fontWeight: 600,
    textDecoration: "underline",
    "&:focus-visible": {
      outline: `2px solid ${colors.link}`,
      outlineOffset: 2
    }
  };
};

const calloutBase = (theme: Theme) => ({
  display: "flex",
  alignItems: "flex-start",
  gap: theme.spacing(0.75),
  padding: theme.spacing(1, 1.25),
  borderRadius: 8,
  fontSize: "0.8125rem",
  lineHeight: 1.5,
  overflowWrap: "anywhere" as const
});

/**
 * What to know first: pale yellow with an amber border, after a ⚠ icon
 */
export const assistantWarningStyle = (theme: Theme) => {
  const colors = assistantColors(theme);
  return {
    ...calloutBase(theme),
    color: theme.palette.text.primary,
    backgroundColor: colors.warning,
    border: `1px solid ${colors.warningBorder}`
  };
};

/**
 * A reassuring note, e.g. that nothing is saved: light grey, after a 🔒 icon
 */
export const assistantNoteStyle = (theme: Theme) => ({
  ...calloutBase(theme),
  fontSize: "0.75rem",
  color: theme.palette.text.secondary,
  backgroundColor: assistantColors(theme).note
});

/**
 * The icon at the start of a callout or a row, the size of its text and level with its first line
 */
export const assistantInlineIconStyle = {
  flexShrink: 0,
  fontSize: "1.15em",
  marginTop: "0.12em"
};

/**
 * Status text that is good news, e.g. a change saved
 */
export const assistantSuccessStyle = (theme: Theme) => ({
  color: assistantColors(theme).success
});

/**
 * An outlined pill, e.g. a suggestion: white with a grey border and dark text
 */
export const assistantChipStyle = (theme: Theme) => ({
  height: 32,
  borderRadius: 16,
  fontSize: "0.8125rem",
  color: theme.palette.text.primary,
  backgroundColor: theme.palette.background.paper,
  borderColor: assistantColors(theme).neutralBorder
});

const buttonBase = {
  height: 32,
  padding: "0 14px",
  borderRadius: 8,
  textTransform: "none" as const,
  fontWeight: 600,
  boxShadow: "none",
  whiteSpace: "nowrap" as const
};

/**
 * The buttons of the assistant: primary is solid orange, secondary orange outlined, tertiary grey outlined
 */
export const assistantButtonStyles = (theme: Theme) => {
  const colors = assistantColors(theme);
  const contrast = colors.accentContrast;
  return {
    primaryButton: {
      ...buttonBase,
      fontWeight: 700,
      color: contrast,
      backgroundColor: colors.accent,
      border: `1px solid ${colors.accent}`,
      "&:hover": {
        boxShadow: "none",
        backgroundColor: darken(colors.accent, 0.08)
      },
      "&.Mui-disabled": {
        color: alpha(contrast, 0.85),
        backgroundColor: alpha(colors.accent, 0.45),
        borderColor: "transparent"
      }
    },
    secondaryButton: {
      ...buttonBase,
      color: colors.accentText,
      backgroundColor: theme.palette.background.paper,
      border: `1px solid ${colors.accent}`,
      "&:hover": {
        backgroundColor: alpha(colors.accent, 0.08),
        borderColor: colors.accent
      },
      "&.Mui-disabled": {
        color: theme.palette.text.disabled,
        borderColor: theme.palette.action.disabledBackground
      }
    },
    tertiaryButton: {
      ...buttonBase,
      color: theme.palette.text.primary,
      backgroundColor: theme.palette.background.paper,
      border: `1px solid ${colors.neutralBorder}`,
      "&:hover": {
        backgroundColor: alpha(theme.palette.text.primary, 0.04),
        borderColor: colors.neutralBorder
      },
      "&.Mui-disabled": {
        color: theme.palette.text.disabled,
        borderColor: theme.palette.action.disabledBackground
      }
    }
  };
};
