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
import { pilotActionSx, pilotPanelSx, pilotSectionTitleSx } from '../../../../common/styles/workspaceStyles';
import type { NeedsYouClassRow, NeedsYouMissingTutorRow } from '../../needsYou';
import { classSessionTimestamp } from './classRecordActivity';

type CheckStatus = 'loading' | 'ready' | 'error';

interface TutorCheck {
  rows: readonly NeedsYouMissingTutorRow[];
  status: CheckStatus;
  onRetry: () => void;
}

interface NeedsYouProps {
  rows: readonly NeedsYouClassRow[];
  status: CheckStatus;
  onRetry: () => void;
  tutorCheck?: TutorCheck;
}

const initialRowCount = 5;
const datePattern = 'EEE d MMM, h:mm a';

const startLabel = ({ start, zone }: Pick<NeedsYouClassRow, 'start' | 'zone'>) => {
  const timestamp = classSessionTimestamp(start);
  if (timestamp === undefined) return '';

  try {
    return zone ? formatInTimeZone(timestamp, zone, datePattern) : format(timestamp, datePattern);
  } catch {
    return format(timestamp, datePattern);
  }
};

const byStart = (first: Pick<NeedsYouClassRow, 'start'>, second: Pick<NeedsYouClassRow, 'start'>) => (
  (classSessionTimestamp(first.start) ?? Number.MAX_SAFE_INTEGER) - (classSessionTimestamp(second.start) ?? Number.MAX_SAFE_INTEGER)
);

const NeedsYou = ({ rows, status, onRetry, tutorCheck }: NeedsYouProps) => {
  const headingId = useId();
  const listId = useId();
  const [expanded, setExpanded] = useState(false);
  const classFlags = status === 'ready' ? rows : [];
  const tutorFlags = tutorCheck?.status === 'ready' ? tutorCheck.rows : [];
  const flags = tutorFlags.length ? [...classFlags, ...tutorFlags].sort(byStart) : classFlags;
  const hasFlags = flags.length > 0;
  const canExpand = flags.length > initialRowCount;
  const visibleRows = expanded ? flags : flags.slice(0, initialRowCount);
  const allReady = status === 'ready' && (!tutorCheck || tutorCheck.status === 'ready');
  const toggleKey = tutorCheck ? 'dashboard_needs_you_show_all_items' : 'dashboard_needs_you_show_all';
  const loading = status === 'loading' || tutorCheck?.status === 'loading';

  return (
    <Box component="section" aria-labelledby={headingId} sx={{
      ...pilotPanelSx, bgcolor: 'background.paper', border: 1, borderColor: 'divider', p: 2
    }}>
      <Stack direction="row" useFlexGap spacing={1} sx={{
        alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap'
      }}>
        <Typography id={headingId} component="h3" sx={pilotSectionTitleSx}>
          {$t('dashboard_needs_you_title')}
          {hasFlags && ` (${flags.length})`}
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
            {expanded ? $t('dashboard_needs_you_show_fewer') : $t(toggleKey)}
          </Button>
        )}
      </Stack>
      <Box role="status" sx={loading || (allReady && !hasFlags) ? { mt: 1 } : undefined}>
        {status === 'loading' && <Typography variant="body2">{$t('dashboard_needs_you_loading')}</Typography>}
        {tutorCheck?.status === 'loading' && <Typography variant="body2">{$t('dashboard_needs_you_tutor_loading')}</Typography>}
        {allReady && !hasFlags && (
          <Typography variant="body2">{$t(tutorCheck ? 'dashboard_needs_you_items_empty' : 'dashboard_needs_you_empty')}</Typography>
        )}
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
      {tutorCheck?.status === 'error' && (
        <Alert
          severity="warning"
          sx={{ mt: 1 }}
          action={<Button color="inherit" onClick={tutorCheck.onRetry} sx={pilotActionSx}>{$t('dashboard_needs_you_tutor_retry')}</Button>}
        >
          {$t('dashboard_needs_you_tutor_error')}
        </Alert>
      )}
      {hasFlags && (
        <>
          <Typography variant="body2" color="text.secondary" sx={{ mt: .25 }}>
            {$t(tutorCheck ? 'dashboard_needs_you_items_description' : 'dashboard_needs_you_description')}
          </Typography>
          <Box component="ul" id={listId} sx={{ listStyle: 'none', m: 0, mt: .75, p: 0 }}>
            {visibleRows.map(row => {
              const isTutorFlag = 'classId' in row;
              const key = isTutorFlag ? `session-${row.id}` : `class-${row.id}`;
              const classId = isTutorFlag ? row.classId : row.id;
              const section = isTutorFlag ? 'timetable' : 'enrolments';
              return (
                <Box component="li" key={key} sx={{
                  borderBottom: 1, borderColor: 'divider', '&:last-child': { borderBottom: 0 }
                }}>
                  <Link href={`/workspace/class-record/${classId}?section=${section}`} color="inherit" underline="none" sx={theme => ({
                    display: 'grid', gridTemplateColumns: 'minmax(0, 1fr) auto', alignItems: 'center', gap: 1,
                    px: .75, py: 1.25, minHeight: 44, borderRadius: 1,
                    '&:hover': { bgcolor: alpha(theme.palette.secondary.main, .08) },
                    '&:focus-visible': { outline: `2px solid ${theme.palette.secondary.main}` }
                  })}>
                    <Stack direction="row" useFlexGap spacing={1} sx={{
                      minWidth: 0, flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'baseline'
                    }}>
                      <Box sx={{ minWidth: 0 }}>
                        <Typography variant="body2" sx={{ fontWeight: 650, overflowWrap: 'anywhere' }}>{row.name}</Typography>
                        <Typography variant="caption" color="text.secondary" sx={{ overflowWrap: 'anywhere' }}>
                          {[row.code, startLabel(row)].filter(Boolean).join(' · ')}
                        </Typography>
                      </Box>
                      {isTutorFlag ? (
                        <Typography variant="body2" sx={{ fontWeight: 650 }}>{$t('dashboard_needs_you_tutor_missing')}</Typography>
                      ) : (
                        <Stack direction="row" useFlexGap spacing={.75} sx={{ flexWrap: 'wrap' }}>
                          <Typography variant="body2" sx={{ fontWeight: 650 }}>{$t('dashboard_needs_you_booked', [row.booked])}</Typography>
                          <Typography variant="body2" color="text.secondary">{$t('dashboard_needs_you_minimum', [row.minimum])}</Typography>
                        </Stack>
                      )}
                    </Stack>
                    <Stack direction="row" spacing={.5} sx={{ alignItems: 'center', color: 'secondary.main' }}>
                      <Typography variant="body2" sx={{ display: { xs: 'none', sm: 'block' }, fontWeight: 650 }}>
                        {$t(isTutorFlag ? 'dashboard_needs_you_review_timetable' : 'class_workspace_open_record')}
                      </Typography>
                      <ArrowForwardRounded aria-hidden fontSize="small" />
                    </Stack>
                  </Link>
                </Box>
              );
            })}
          </Box>
        </>
      )}
    </Box>
  );
};

export default NeedsYou;
