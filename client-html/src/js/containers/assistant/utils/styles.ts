/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  alpha, darken, decomposeColor, getContrastRatio, lighten, Theme
} from '@mui/material/styles';

// the primary colour of the default onCourse theme, which the SST-260 mock is drawn in
const ONCOURSE_ORANGE = "#f7941d";

// the contrast the assistant's text colours are chosen for: a little above the 4.5:1 of WCAG 2.1 AA, as a button under
// the pointer is tinted
const TEXT_CONTRAST = 4.9;

// the colours of the SST-260 mock, used in the default light theme; its solid orange is the theme's primary colour. The
// mock's lighter orange and green are too light for text (3.2:1), so text takes the darker shades of the same colours
const MOCK_COLORS = {
  accentText: "#b45309",
  accentLine: "#d97706",
  link: "#b45309",
  bubble: "#f7f8fa",
  bubbleBorder: "#eceef1",
  proposal: "#fffaf0",
  proposalBorder: "#f5d9a8",
  proposalDivider: "#efe6d6",
  success: "#15803d",
  warning: "#fef6d8",
  warningBorder: "#f3d27a",
  note: "#f3f4f6"
};

/**
 * @return the colour as it shows over the background, which is opaque
 */
const blend = (color: string, background: string): string => {
  const [r, g, b, opacity = 1] = decomposeColor(color).values as number[];
  const channels = decomposeColor(background).values as number[];
  return `rgb(${[r, g, b].map((value, i) => Math.round(value * opacity + channels[i] * (1 - opacity))).join(", ")})`;
};

/**
 * @return the colour, made darker on a light background or lighter on a dark one until it can be read there
 */
const readableOn = (background: string, color: string, dark: boolean): string => {
  let readable = color;
  for (let shift = 0.05; getContrastRatio(readable, background) < TEXT_CONTRAST && shift < 1; shift += 0.05) {
    readable = dark ? lighten(color, shift) : darken(color, shift);
  }
  return readable;
};

/**
 * @return the colours of the onCourse Assistant: the mock's in the default light theme, derived from the palette in the
 * dark and the other themes, so the panel follows the theme the user chose
 */
export const assistantColors = (theme: Theme) => {
  const { palette } = theme;
  const primary = palette.primary.main;
  const dark = palette.mode === "dark";
  const inMock = !dark && primary.toLowerCase() === ONCOURSE_ORANGE;
  const bubble = inMock ? MOCK_COLORS.bubble : alpha(palette.text.primary, 0.04);
  const warning = inMock ? MOCK_COLORS.warning : alpha(palette.warning.main, 0.12);
  // text can be read on a warning in a card, so also on what is closer to the panel's own background
  const background = blend(warning, blend(bubble, palette.background.paper));
  const readable = (color: string) => readableOn(background, color, dark);
  const neutral = {
    accent: primary,
    // the accent under the pointer
    accentHover: darken(primary, 0.08),
    // the text of the user's messages, which are on the accent
    messageText: palette.getContrastText(primary),
    // the text of buttons on the accent: the mock's white in the default light theme, though it is 2.3:1 on the orange,
    // by the product's choice; in the other themes the one that can be read
    accentContrast: inMock ? palette.common.white : palette.getContrastText(primary),
    accentContrastDisabled: inMock ? alpha(palette.common.white, 0.85) : alpha(palette.getContrastText(primary), 0.6),
    // notes and other text that stands back; the theme's secondary text is just under 4.5:1 on the tinted cards
    mutedText: palette.text.secondary === palette.text.primary ? palette.text.primary : alpha(palette.text.primary, 0.7),
    error: readable(palette.error.main),
    // the tint of a prefilled field
    prefilled: alpha(primary, 0.06),
    inputBorder: alpha(palette.text.primary, 0.55),
    neutralBorder: alpha(palette.text.primary, 0.18),
    divider: palette.divider
  };
  if (inMock) {
    return { ...MOCK_COLORS, ...neutral };
  }
  return {
    accentText: readable(primary),
    accentLine: primary,
    link: readable(primary),
    bubble,
    bubbleBorder: alpha(palette.text.primary, 0.08),
    proposal: alpha(primary, 0.06),
    proposalBorder: alpha(primary, 0.35),
    proposalDivider: alpha(primary, 0.18),
    success: readable(palette.success.main),
    warning,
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
  color: assistantColors(theme).mutedText,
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

/**
 * A text box of the assistant. The app's own inputs show the placeholder at 0.15 opacity and turn orange under the
 * pointer, which can't be read; & is repeated to come before those styles
 */
export const assistantInputStyle = (theme: Theme) => {
  const colors = assistantColors(theme);
  return {
    "&&& .MuiInputBase-input::placeholder": {
      color: colors.mutedText,
      opacity: 1
    },
    "&&& .MuiInputBase-input:hover:not(.Mui-disabled)": {
      color: theme.palette.text.primary
    },
    "&& .MuiOutlinedInput-notchedOutline": {
      borderColor: colors.inputBorder
    },
    "&& .Mui-focused .MuiOutlinedInput-notchedOutline": {
      borderColor: colors.accentLine
    }
  };
};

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
  return {
    primaryButton: {
      ...buttonBase,
      fontWeight: 700,
      color: colors.accentContrast,
      backgroundColor: colors.accent,
      border: `1px solid ${colors.accent}`,
      "&:hover": {
        boxShadow: "none",
        backgroundColor: colors.accentHover
      },
      "&.Mui-disabled": {
        color: colors.accentContrastDisabled,
        backgroundColor: alpha(colors.accent, 0.45),
        borderColor: "transparent"
      }
    },
    secondaryButton: {
      ...buttonBase,
      color: colors.accentText,
      backgroundColor: theme.palette.background.paper,
      border: `1px solid ${colors.accentLine}`,
      "&:hover": {
        backgroundColor: alpha(colors.accent, 0.04),
        borderColor: colors.accentLine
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
