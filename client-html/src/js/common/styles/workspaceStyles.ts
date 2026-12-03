/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { alpha, Theme } from '@mui/material/styles';

export const workspaceContentWidth = 1160;

export const pilotPanelSx = { borderRadius: 3, minWidth: 0 } as const;

export const pilotHeroSx = (theme: Theme) => ({
  ...pilotPanelSx,
  borderInlineStart: `4px solid ${theme.palette.secondary.main}`,
  bgcolor: alpha(theme.palette.secondary.main, .075),
  p: { xs: 2.5, md: 3 }
});

export const pilotTitleSx = {
  fontSize: { xs: 25, md: 36 }, fontWeight: 750, letterSpacing: '-.035em', lineHeight: 1.15,
  overflowWrap: 'anywhere'
} as const;

export const pilotSectionTitleSx = { fontWeight: 750 } as const;

export const pilotActionSx = { textTransform: 'none', fontWeight: 650 } as const;

export const pilotNavigationLinkSx = {
  display: 'inline-flex', alignItems: 'center', gap: .625, minHeight: 32,
  fontSize: '.875rem', fontWeight: pilotActionSx.fontWeight, whiteSpace: 'nowrap'
} as const;
