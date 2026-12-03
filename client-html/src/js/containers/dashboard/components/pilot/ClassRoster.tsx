/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowOutwardRounded from '@mui/icons-material/ArrowOutwardRounded';
import SearchRounded from '@mui/icons-material/SearchRounded';
import { Alert, Box, Button, Chip, InputAdornment, Link, MenuItem, Stack, TextField, Typography } from '@mui/material';
import $t from '@t';
import React, { useEffect, useState } from 'react';
import { Link as RouterLink } from 'react-router-dom';
import { ClassRosterFilter, ClassRosterResult, ClassRosterRow, getClassRoster } from './classRosterRecords';

const statusKeys = {
  all: 'class_roster_all_statuses',
  active: 'class_roster_active',
  pending: 'class_roster_pending',
  cancelled: 'Cancelled',
  failed: 'class_roster_failed',
  unknown: 'class_workspace_not_recorded'
} as const;

const statusOptions: ClassRosterFilter[] = ['all', 'active', 'pending', 'cancelled', 'failed'];
const statusColours = { active: 'success', pending: 'warning', failed: 'error' } as const;

const RosterRow = ({ row }: { row: ClassRosterRow }) => {
  const learner = row.learner || $t('class_roster_learner_not_recorded');

  return (
    <Box component="li" sx={{
      py: 1.1, borderTop: 1, borderColor: 'divider',
      display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 1.25
    }}>
      <Link component={RouterLink} to={`/enrolment/${row.id}`} color="secondary" underline="hover" sx={{
        minWidth: 0, py: .5, fontWeight: 650, overflowWrap: 'anywhere'
      }}>
        {learner}
      </Link>
      <Chip size="small" variant="outlined" color={statusColours[row.status] ?? 'default'}
        label={row.statusLabel || $t(statusKeys[row.status])} />
    </Box>
  );
};

export default function ClassRoster({ classId, enrolmentsHref }: { classId: number; enrolmentsHref: string }) {
  const [filters, setFilters] = useState({ query: '', status: 'all' as ClassRosterFilter, page: 0 });
  const [attempt, setAttempt] = useState(0);
  const [loaded, setLoaded] = useState<{ key: string; result: ClassRosterResult }>();
  const query = filters.query.trim();
  const { page, status } = filters;
  const key = JSON.stringify([classId, query, status, page, attempt]);
  const result = loaded?.key === key ? loaded.result : undefined;
  const ready = result?.status === 'ready' ? result : undefined;

  useEffect(() => {
    let current = true;
    const timer = window.setTimeout(async () => {
      const response = await getClassRoster({ classId, query, status, page });
      if (current) setLoaded({ key, result: response });
    }, query ? 250 : 0);
    return () => {
      current = false;
      window.clearTimeout(timer);
    };
  }, [classId, key, page, query, status]);

  return (
    <Stack component="section" spacing={1.5} aria-label={$t('class_roster_title')} sx={{ minWidth: 0 }}>
      <Stack direction="row" useFlexGap spacing={1} sx={{
        alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap'
      }}>
        <Typography component="h3" variant="subtitle1" sx={{ fontWeight: 750 }}>{$t('class_roster_title')}</Typography>
        <Button component={RouterLink} to={enrolmentsHref} color="secondary" size="small" endIcon={<ArrowOutwardRounded />}
          sx={{ textTransform: 'none', pl: 0 }}>
          {$t('class_workspace_view_enrolments')}
        </Button>
      </Stack>
      {result?.status === 'denied' ? (
        <Typography variant="body2" color="text.secondary">{$t('class_workspace_enrolments_no_access')}</Typography>
      ) : (
        <>
          <Box sx={{
            display: 'grid', gap: 1.25,
            gridTemplateColumns: { xs: 'minmax(0, 1fr)', sm: 'minmax(0, 2fr) minmax(135px, 1fr)' }
          }}>
            <TextField
              label={$t('class_roster_search')}
              type="search"
              size="small"
              value={filters.query}
              onChange={event => setFilters({ query: event.target.value, status, page: 0 })}
              slotProps={{
                input: { startAdornment: <InputAdornment position="start"><SearchRounded fontSize="small" /></InputAdornment> },
                htmlInput: { maxLength: 80 }
              }}
            />
            <TextField label={$t('status')} select size="small" value={status}
              onChange={event => setFilters({ query: filters.query, status: event.target.value as ClassRosterFilter, page: 0 })}>
              {statusOptions.map(option => <MenuItem key={option} value={option}>{$t(statusKeys[option])}</MenuItem>)}
            </TextField>
          </Box>
          {!result && <Typography role="status" variant="body2" color="text.secondary">{$t('class_roster_loading')}</Typography>}
          {result?.status === 'error' && (
            <Alert severity="error" action={<Button color="inherit" size="small" onClick={() => setAttempt(x => x + 1)}>{$t('try_again')}</Button>}>
              {$t('class_roster_unavailable')}
            </Alert>
          )}
          {ready && (
            <>
              {ready.rows.length ? (
                <Box component="ul" sx={{ m: 0, p: 0, listStyle: 'none' }}>
                  {ready.rows.map(row => <RosterRow key={row.id} row={row} />)}
                </Box>
              ) : (
                <Typography role="status" variant="body2" color="text.secondary">
                  {$t(query || status !== 'all' ? 'class_roster_no_matches' : 'class_roster_empty')}
                </Typography>
              )}
              {(page > 0 || ready.hasMore) && (
                <Stack direction="row" useFlexGap spacing={1} sx={{ alignItems: 'center', justifyContent: 'flex-end', flexWrap: 'wrap' }}>
                  <Typography variant="body2" role="status" color="text.secondary">{$t('class_roster_page', [ready.page + 1])}</Typography>
                  <Button size="small" color="secondary" disabled={page === 0}
                    onClick={() => setFilters({ query: filters.query, status, page: page - 1 })}>{$t('class_roster_previous')}</Button>
                  <Button size="small" color="secondary" disabled={!ready.hasMore}
                    onClick={() => setFilters({ query: filters.query, status, page: page + 1 })}>{$t('next')}</Button>
                </Stack>
              )}
            </>
          )}
        </>
      )}
    </Stack>
  );
}
