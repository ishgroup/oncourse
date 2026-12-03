/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Theme } from '@mui/material/styles';

export const pilotColors = {
  primary: '#4050A0',
  primaryHover: '#323F85',
  primaryOnTint: '#2F3C80',
  primaryTint: '#E6E9F5',
  ink: '#1F2238',
  muted: '#5C5A52',
  ground: '#F7F4EE',
  surface: '#FFFFFF',
  line: '#E3DCCF',
  controlBorder: '#CFC6B5',
  neutralTint: '#EDE8DD',
  neutralText: '#45433C',
  attentionText: '#8A3C06',
  attentionPill: '#FDEBD3',
  attentionBanner: '#FFF7EC',
  attentionBorder: '#E9B872',
  successText: '#1A5B38',
  successTint: '#DFF1E4'
} as const;

export const pilotFonts = {
  heading: '"Source Serif 4", Georgia, serif',
  body: '"Source Sans 3", system-ui, sans-serif'
} as const;

export const workspaceContentWidth = 1160;

export const pilotPanelSx = { borderRadius: '8px', minWidth: 0 } as const;

export const pilotSectionSx = {
  ...pilotPanelSx, bgcolor: 'background.paper', border: 1, borderColor: 'divider', p: { xs: 2, md: '16px 18px' }
} as const;

export const pilotHeroSx = (theme: Theme) => ({
  ...pilotPanelSx,
  border: `1px solid ${theme.palette.divider}`,
  bgcolor: theme.palette.background.paper,
  p: { xs: 2.5, md: 3 }
});

export const pilotTitleSx = {
  fontFamily: pilotFonts.heading, fontSize: { xs: '1.5rem', md: '1.75rem' }, fontWeight: 600, lineHeight: 1.25,
  overflowWrap: 'anywhere'
} as const;

export const pilotSectionTitleSx = {
  fontFamily: pilotFonts.heading, fontSize: '1.125rem', fontWeight: 600, lineHeight: 1.3
} as const;

export const pilotStatusSx = {
  display: 'inline-flex', alignItems: 'center', gap: .5, width: 'fit-content', borderRadius: '999px',
  px: 1, py: .375, fontSize: '.75rem', lineHeight: 1.35, fontWeight: 600,
  '&::before': { content: '""', width: 6, height: 6, borderRadius: '50%', bgcolor: 'currentColor', flexShrink: 0 }
} as const;

export const pilotActionSx = { textTransform: 'none', fontWeight: 600, minHeight: 44 } as const;

export const pilotNavigationLinkSx = {
  display: 'inline-flex', alignItems: 'center', gap: .625, minHeight: 44,
  fontSize: '.875rem', fontWeight: pilotActionSx.fontWeight, whiteSpace: 'nowrap'
} as const;
