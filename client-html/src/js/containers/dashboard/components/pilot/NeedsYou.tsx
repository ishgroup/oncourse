/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded';
import { Alert, Box, Button, Link, Stack, Typography } from '@mui/material';
import { alpha } from '@mui/material/styles';
import $t from '@t';
import { format } from 'date-fns';
import { formatInTimeZone } from 'date-fns-tz';
import React, { useId, useState } from 'react';
import { pilotActionSx, pilotColors, pilotSectionSx, pilotSectionTitleSx, pilotStatusSx } from '../../../../common/styles/workspaceStyles';
import type { NeedsYouClassRow } from '../../needsYou';
import { classSessionTimestamp } from './classRecordActivity';

interface NeedsYouProps {
  rows: readonly NeedsYouClassRow[];
  status: 'loading' | 'ready' | 'error';
  onRetry: () => void;
}

const initialRowCount = 5;
const datePattern = 'EEE d MMM, h:mm a';

const startLabel = ({ start, zone }: NeedsYouClassRow) => {
  const timestamp = classSessionTimestamp(start);
  if (timestamp === undefined) return '';

  try {
    return zone ? formatInTimeZone(timestamp, zone, datePattern) : format(timestamp, datePattern);
  } catch {
    return format(timestamp, datePattern);
  }
};

const NeedsYou = ({ rows, status, onRetry }: NeedsYouProps) => {
  const headingId = useId();
  const listId = useId();
  const [expanded, setExpanded] = useState(false);
  const hasClasses = status === 'ready' && rows.length > 0;
  const canExpand = hasClasses && rows.length > initialRowCount;
  const visibleRows = expanded ? rows : rows.slice(0, initialRowCount);

  return (
    <Box component="section" aria-labelledby={headingId} sx={pilotSectionSx}>
      <Stack direction="row" useFlexGap spacing={1} sx={{
        alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap'
      }}>
        <Typography id={headingId} component="h3" sx={pilotSectionTitleSx}>
          {$t('dashboard_needs_you_title')}
          {hasClasses && ` (${rows.length})`}
        </Typography>
        {canExpand && (
          <Button
            color="secondary"
            size="small"
            sx={{ ...pilotActionSx, minHeight: 44 }}
            aria-expanded={expanded}
            aria-controls={listId}
            onClick={() => setExpanded(value => !value)}
          >
            {expanded ? $t('dashboard_needs_you_show_fewer') : $t('dashboard_needs_you_show_all')}
          </Button>
        )}
      </Stack>
      <Box role="status" sx={!hasClasses && status !== 'error' ? { mt: 1 } : undefined}>
        {status === 'loading' && <Typography variant="body2">{$t('dashboard_needs_you_loading')}</Typography>}
        {status === 'ready' && !hasClasses && <Typography variant="body2">{$t('dashboard_needs_you_empty')}</Typography>}
      </Box>
      {status === 'error' && (
        <Alert
          severity="warning"
          sx={{ mt: 1 }}
          action={<Button color="inherit" onClick={onRetry} sx={pilotActionSx}>{$t('dashboard_pilot_retry')}</Button>}
        >
          {$t('dashboard_needs_you_error')}
        </Alert>
      )}
      {hasClasses && (
        <>
          <Typography variant="body2" color="text.secondary" sx={{ mt: .25 }}>
            {$t('dashboard_needs_you_description')}
          </Typography>
          <Box component="ul" id={listId} sx={{ listStyle: 'none', m: 0, mt: 1.25, p: 0, borderTop: 1, borderColor: 'divider' }}>
            {visibleRows.map(row => (
              <Box component="li" key={row.id} sx={{
                borderBottom: 1, borderColor: 'divider', '&:last-child': { borderBottom: 0 }
              }}>
                <Link href={`/workspace/class-record/${row.id}?section=enrolments`} color="inherit" underline="none" sx={theme => ({
                  display: 'grid', gridTemplateColumns: { xs: 'minmax(0, 1fr)', sm: 'minmax(0, 1fr) auto' },
                  alignItems: 'center', gap: 1, px: .75, py: 1.25, minHeight: 44, borderRadius: '8px',
                  '&:hover': { bgcolor: alpha(theme.palette.secondary.main, .08) },
                  '&:focus-visible': { outline: `2px solid ${theme.palette.secondary.main}` }
                })}>
                  <Stack spacing={.5} sx={{ minWidth: 0 }}>
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="body1" sx={{ fontWeight: 600, overflowWrap: 'anywhere' }}>{row.name}</Typography>
                      <Typography variant="caption" color="text.secondary" sx={{ overflowWrap: 'anywhere' }}>
                        {[row.code, startLabel(row)].filter(Boolean).join(' · ')}
                      </Typography>
                    </Box>
                    <Stack direction="row" useFlexGap spacing={.75} sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
                      <Box component="span" sx={{ ...pilotStatusSx, bgcolor: pilotColors.attentionPill, color: pilotColors.attentionText }}>
                        {$t('dashboard_needs_you_below_minimum')}
                      </Box>
                      <Typography variant="body2" sx={{ fontWeight: 600 }}>{$t('dashboard_needs_you_booked', [row.booked])}</Typography>
                      <Typography variant="body2" color="text.secondary">{$t('dashboard_needs_you_minimum', [row.minimum])}</Typography>
                    </Stack>
                  </Stack>
                  <Stack direction="row" spacing={.5} sx={{
                    width: 'fit-content', alignItems: 'center', minHeight: 44, px: 1.25, borderRadius: '8px',
                    border: 1, borderColor: 'divider', bgcolor: 'background.paper', color: 'secondary.main'
                  }}>
                    <Typography variant="body2" sx={{ fontWeight: 600 }}>
                      {$t('class_workspace_open_record')}
                    </Typography>
                    <ArrowForwardRounded aria-hidden fontSize="small" />
                  </Stack>
                </Link>
              </Box>
            ))}
          </Box>
        </>
      )}
    </Box>
  );
};

export default NeedsYou;
