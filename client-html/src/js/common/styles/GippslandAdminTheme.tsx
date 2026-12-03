/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { alpha, createTheme, Theme, ThemeProvider, useTheme } from '@mui/material/styles';
import React, { ReactNode, useMemo } from 'react';
import { pilotActionSx, pilotColors, pilotFonts } from './workspaceStyles';
import './gippslandAdminFonts.css';

const focus = { outline: `2px solid ${pilotColors.primary}`, outlineOffset: 2 };
const accent = {
  main: pilotColors.primary, light: pilotColors.primaryTint, dark: pilotColors.primaryHover, contrastText: pilotColors.surface
};

const lightReferenceTheme = (theme: Theme) => createTheme(theme, {
  palette: {
    primary: accent,
    secondary: accent,
    background: { default: pilotColors.ground, paper: pilotColors.surface },
    text: { primary: pilotColors.ink, secondary: pilotColors.muted },
    divider: pilotColors.line
  },
  shape: { borderRadius: 8 },
  typography: {
    fontFamily: pilotFonts.body,
    body1: { fontFamily: pilotFonts.body, fontSize: '.875rem' },
    body2: { fontFamily: pilotFonts.body, fontSize: '.8125rem' },
    button: { fontFamily: pilotFonts.body, textTransform: 'none', fontWeight: 600 },
    caption: { fontFamily: pilotFonts.body, fontSize: '.75rem' },
    subtitle1: { fontFamily: pilotFonts.body },
    subtitle2: { fontFamily: pilotFonts.body },
    h1: { fontFamily: pilotFonts.heading, fontWeight: 600 },
    h2: { fontFamily: pilotFonts.heading, fontWeight: 600 },
    h3: { fontFamily: pilotFonts.heading, fontWeight: 600 },
    h4: { fontFamily: pilotFonts.heading, fontWeight: 600 },
    h5: { fontFamily: pilotFonts.heading, fontWeight: 600 },
    h6: { fontFamily: pilotFonts.heading, fontWeight: 600 }
  },
  components: {
    MuiButton: {
      defaultProps: { disableElevation: true },
      styleOverrides: {
        root: { ...pilotActionSx, borderRadius: 8, '&.Mui-focusVisible': focus },
        outlined: { borderColor: pilotColors.controlBorder }
      }
    },
    MuiTab: { styleOverrides: { root: { ...pilotActionSx, '&.Mui-focusVisible': focus } } },
    MuiLink: { styleOverrides: { root: { '&:focus-visible': focus } } },
    MuiInputBase: { styleOverrides: { input: { '&::placeholder': { opacity: 1, color: pilotColors.muted } } } },
    MuiOutlinedInput: {
      styleOverrides: {
        root: { minHeight: 44, backgroundColor: pilotColors.surface },
        notchedOutline: { borderColor: alpha(pilotColors.neutralText, .65) }
      }
    },
    MuiPaper: { styleOverrides: { root: { backgroundImage: 'none' } } }
  }
});

export const GippslandAdminTheme = ({ children, enabled = true }: { children: ReactNode; enabled?: boolean }) => {
  const parent = useTheme();
  const theme = useMemo(
    () => (enabled && parent.palette.mode !== 'dark' ? lightReferenceTheme(parent) : parent),
    [enabled, parent]
  );

  return <ThemeProvider theme={theme}>{children}</ThemeProvider>;
};
