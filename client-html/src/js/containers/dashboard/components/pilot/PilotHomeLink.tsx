/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import HomeOutlined from '@mui/icons-material/HomeOutlined';
import { Link } from '@mui/material';
import { SxProps, Theme } from '@mui/material/styles';
import $t from '@t';
import React from 'react';
import { Link as RouterLink } from 'react-router-dom';

export const PILOT_HOME_PATH = '/';

interface Props {
  disabled?: boolean;
  onNavigate?: (event: React.MouseEvent<HTMLAnchorElement>) => void;
  sx?: SxProps<Theme>;
}

export const PilotHomeLink = ({ disabled, onNavigate, sx = [] }: Props) => (
  <Link
    component={RouterLink}
    to={PILOT_HOME_PATH}
    color="secondary"
    aria-disabled={disabled || undefined}
    onClick={event => {
      if (disabled) {
        event.preventDefault();
      } else if (!event.metaKey && !event.ctrlKey && !event.altKey && !event.shiftKey) {
        onNavigate?.(event);
      }
    }}
    underline="hover"
    sx={[
      {
        display: 'inline-flex', alignItems: 'center', gap: .625, minHeight: 32,
        fontSize: '.875rem', fontWeight: 650, whiteSpace: 'nowrap',
        '&[aria-disabled="true"]': { color: 'text.disabled', cursor: 'default' }
      },
      ...(Array.isArray(sx) ? sx : [sx])
    ]}
  >
    <HomeOutlined sx={{ fontSize: 18 }} />
    {$t('pilot_home')}
  </Link>
);
