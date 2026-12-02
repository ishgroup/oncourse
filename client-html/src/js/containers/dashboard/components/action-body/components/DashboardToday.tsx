/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded';
import CalendarTodayOutlined from '@mui/icons-material/CalendarTodayOutlined';
import FactCheckOutlined from '@mui/icons-material/FactCheckOutlined';
import SearchRounded from '@mui/icons-material/SearchRounded';
import { Box, Button, Chip, CircularProgress, InputAdornment, Link, Stack, TextField, Typography } from '@mui/material';
import { alpha } from '@mui/material/styles';
import $t from '@t';
import { formatInTimeZone } from 'date-fns-tz';
import React, { useEffect, useState } from 'react';
import { checkPermissions } from '../../../../../common/actions';
import { useAppDispatch, useAppSelector } from '../../../../../common/utils/hooks';
import { getPilotClasses } from '../../../actions';
import { CLASS_LIST_ACCESS, classWorkspacePath, ENROLMENT_LIST_ACCESS, FUNDING_WORKSPACE_PATH } from '../../../pilot';

const dateLabel = (value: string) => {
  const date = new Date(value);
  return value && !Number.isNaN(date.getTime()) ? formatInTimeZone(date, 'Australia/Sydney', 'EEE d MMM, h:mm a') : '';
};

const DashboardToday = () => {
  const dispatch = useAppDispatch();
  const classAccess = useAppSelector(state => state.access[CLASS_LIST_ACCESS]?.['GET'] === true);
  const fundingAccess = useAppSelector(state => state.access[ENROLMENT_LIST_ACCESS]?.['GET'] === true);
  const ausReporting = useAppSelector(state => state.location.countryCode === 'AU');
  const list = useAppSelector(state => state.dashboard.pilotClasses);
  const [search, setSearch] = useState('');
  const query = search.trim();
  const current = list?.query === query ? list : undefined;
  const showFunding = fundingAccess && ausReporting;

  useEffect(() => {
    if (ausReporting) dispatch(checkPermissions({ path: ENROLMENT_LIST_ACCESS, method: 'GET' }));
  }, [dispatch, ausReporting]);

  useEffect(() => {
    if (!classAccess) return undefined;
    const timer = window.setTimeout(() => dispatch(getPilotClasses(query)), query ? 280 : 0);
    return () => window.clearTimeout(timer);
  }, [dispatch, classAccess, query]);

  if (!classAccess && !showFunding) return null;

  return (
    <Box component="section" aria-labelledby="dashboard-today" sx={{ mb: 3 }}>
      <Box sx={theme => ({
        display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 1.5,
        mb: 1.5, borderRadius: 2.5, px: 2.5, py: 2,
        backgroundColor: alpha(theme.palette.secondary.main, .08), border: `1px solid ${theme.palette.divider}`
      })}>
        <Typography id="dashboard-today" component="h2" sx={{ fontSize: '1.7rem', letterSpacing: '-.04em', fontWeight: 750 }}>
          {$t('today')}
        </Typography>
        <Chip icon={<CalendarTodayOutlined />} label={formatInTimeZone(new Date(), 'Australia/Sydney', 'EEEE d MMMM')} />
      </Box>
      <Box sx={{ display: 'grid', gridTemplateColumns: showFunding && classAccess ? { xs: 'minmax(0, 1fr)', md: 'minmax(0, 1.8fr) minmax(0, 1fr)' } : 'minmax(0, 1fr)', gap: 1.5, alignItems: 'start' }}>
        {classAccess && (
          <Box sx={{ minWidth: 0, backgroundColor: 'background.paper', border: 1, borderColor: 'divider', borderRadius: 2.5, p: 2 }}>
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center', justifyContent: 'space-between', mb: 1.25 }}>
              <Typography component="h3" sx={{ fontSize: '1rem', fontWeight: 700 }}>
                {$t(query ? 'dashboard_pilot_matching_classes' : 'dashboard_pilot_upcoming_classes')}
              </Typography>
              <Link color="inherit" href="/class" underline="hover">{$t('dashboard_pilot_all_classes')}</Link>
            </Stack>
            <TextField
              type="search"
              fullWidth
              size="small"
              placeholder={$t('dashboard_pilot_class_search')}
              value={search}
              onChange={event => setSearch(event.target.value)}
              slotProps={{ input: { startAdornment: <InputAdornment position="start"><SearchRounded fontSize="small" /></InputAdornment> }, htmlInput: { 'aria-label': $t('dashboard_pilot_class_search'), maxLength: 80 } }}
            />
            <Box role="status" aria-live="polite" sx={{ mt: 1.25 }}>
              {!current || current.status === 'loading' ? <CircularProgress size={19} aria-label={$t('dashboard_pilot_loading_classes')} /> : null}
              {current?.status === 'error' && (
                <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
                  <Typography variant="body2">{$t('dashboard_pilot_classes_error')}</Typography>
                  <Button color="secondary" size="small" onClick={() => dispatch(getPilotClasses(query))}>{$t('dashboard_pilot_retry')}</Button>
                </Stack>
              )}
              {current?.status === 'ready' && (current.rows.length ? (
                <Box component="ul" sx={{ listStyle: 'none', m: 0, p: 0 }}>
                  {current.rows.map(row => (
                    <Box component="li" key={row.id} sx={{ borderBottom: 1, borderColor: 'divider', '&:last-child': { borderBottom: 0 } }}>
                      <Link href={classWorkspacePath(row.id)} color="inherit" underline="none" sx={theme => ({
                        display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, py: 1, px: .5, borderRadius: 1,
                        '&:hover': { backgroundColor: alpha(theme.palette.secondary.main, .08) },
                        '&:focus-visible': { outline: `2px solid ${theme.palette.secondary.main}` }
                      })}>
                        <Box sx={{ minWidth: 0 }}>
                          <Typography sx={{ fontSize: '.875rem', fontWeight: 650, overflowWrap: 'anywhere' }}>{row.name}</Typography>
                          <Typography variant="body2" color="text.secondary">{[row.code, dateLabel(row.start)].filter(Boolean).join(' · ')}</Typography>
                        </Box>
                        <ArrowForwardRounded aria-hidden fontSize="small" color="secondary" />
                      </Link>
                    </Box>
                  ))}
                </Box>
              ) : <Typography variant="body2">{$t(query ? 'dashboard_pilot_no_matching_classes' : 'dashboard_pilot_no_upcoming_classes')}</Typography>)}
            </Box>
          </Box>
        )}
        {showFunding && (
          <Box sx={{ backgroundColor: 'background.paper', border: 1, borderColor: 'divider', borderRadius: 2.5, p: 2 }}>
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
              <FactCheckOutlined aria-hidden color="secondary" />
              <Typography component="h3" sx={{ fontSize: '1rem', fontWeight: 700 }}>{$t('funding_workspace_title')}</Typography>
            </Stack>
            <Typography variant="body2" color="text.secondary" sx={{ my: 1.25 }}>{$t('dashboard_pilot_funding_detail')}</Typography>
            <Button href={FUNDING_WORKSPACE_PATH} color="secondary" variant="outlined" endIcon={<ArrowForwardRounded />}>
              {$t('dashboard_pilot_review_funding')}
            </Button>
          </Box>
        )}
      </Box>
    </Box>
  );
};

export default DashboardToday;
