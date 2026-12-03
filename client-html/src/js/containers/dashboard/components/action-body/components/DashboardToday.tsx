/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded';
import CalendarTodayOutlined from '@mui/icons-material/CalendarTodayOutlined';
import FactCheckOutlined from '@mui/icons-material/FactCheckOutlined';
import SearchRounded from '@mui/icons-material/SearchRounded';
import TuneRounded from '@mui/icons-material/TuneRounded';
import { Alert, Box, Button, Chip, CircularProgress, InputAdornment, Link, Stack, TextField, Typography } from '@mui/material';
import { alpha } from '@mui/material/styles';
import $t from '@t';
import { formatInTimeZone } from 'date-fns-tz';
import React, { ReactNode, useCallback, useEffect, useState } from 'react';
import { checkPermissions } from '../../../../../common/actions';
import { pilotSectionSx, pilotSectionTitleSx, pilotTitleSx } from '../../../../../common/styles/workspaceStyles';
import { useAppDispatch, useAppSelector } from '../../../../../common/utils/hooks';
import { getPilotClasses, getTodayNeedsYou, saveTodayView } from '../../../actions';
import { CLASS_LIST_ACCESS, classWorkspacePath, ENROLMENT_LIST_ACCESS, FUNDING_WORKSPACE_PATH } from '../../../pilot';
import { todayCategoryPredicate } from '../../../todayView';
import { useTodayView } from '../../../useTodayView';
import NeedsYou from '../../pilot/NeedsYou';
import DashboardTodayViewDialog from './DashboardTodayViewDialog';
import DashboardUpdates from './DashboardUpdates';

const dateLabel = (value: string) => {
  const date = new Date(value);
  return value && !Number.isNaN(date.getTime()) ? formatInTimeZone(date, 'Australia/Sydney', 'EEE d MMM, h:mm a') : '';
};

const DashboardToday = ({ quickActions }: { quickActions?: ReactNode }) => {
  const dispatch = useAppDispatch();
  const classAccess = useAppSelector(state => state.access[CLASS_LIST_ACCESS]?.['GET'] === true);
  const fundingAccess = useAppSelector(state => state.access[ENROLMENT_LIST_ACCESS]?.['GET'] === true);
  const ausReporting = useAppSelector(state => state.location.countryCode === 'AU');
  const list = useAppSelector(state => state.dashboard.pilotClasses);
  const needsYou = useAppSelector(state => state.dashboard.needsYou);
  const sessionEpoch = useAppSelector(state => state.dashboard.sessionEpoch);
  const [search, setSearch] = useState('');
  const [allViewEpoch, setAllViewEpoch] = useState<number>();
  const [editDialog, setEdit] = useState<{ sessionEpoch: number; saveRequestId?: number }>();
  const query = search.trim();
  const showAll = allViewEpoch === sessionEpoch;
  const edit = editDialog?.sessionEpoch === sessionEpoch ? editDialog : undefined;
  const showFunding = fundingAccess && ausReporting;
  const { available, view, scope, retry } = useTodayView(showAll, classAccess || showFunding);
  const scopeKey = scope?.ids.join(',');
  const current = scope && list?.query === query && list?.scopeKey === scopeKey && list?.sessionEpoch === sessionEpoch ? list : undefined;
  const currentNeeds = scope && needsYou?.scopeKey === scopeKey && needsYou?.sessionEpoch === sessionEpoch ? needsYou : undefined;
  const hasUnavailableCategories = !showAll && (Boolean(scope?.missingIds.length) || (view?.status === 'ready' && !scope));
  const scopeError = !showAll && view?.status === 'error';
  const editingSave = edit?.saveRequestId && view?.requestId === edit.saveRequestId;
  const classFilter = scope?.ids.length ? todayCategoryPredicate('course', scope.ids) : '';
  const classListHref = classFilter ? `/class?${new URLSearchParams({ search: classFilter })}` : '/class';

  const save = (ids: number[]) => {
    if (view?.status !== 'ready') return;
    const action = saveTodayView(sessionEpoch, ids);
    setEdit({ sessionEpoch, saveRequestId: action.payload.requestId });
    dispatch(action);
  };

  useEffect(() => {
    if (editingSave && view?.saveStatus === 'saved') {
      setEdit(undefined);
      setAllViewEpoch(undefined);
    }
  }, [editingSave, view?.saveStatus]);

  useEffect(() => {
    if (ausReporting) dispatch(checkPermissions({ path: ENROLMENT_LIST_ACCESS, method: 'GET' }));
  }, [dispatch, ausReporting]);

  useEffect(() => {
    if (!classAccess || scopeKey === undefined) return undefined;
    const categoryIds = scopeKey ? scopeKey.split(',').map(Number) : [];
    const timer = window.setTimeout(() => dispatch(getPilotClasses(query, categoryIds, sessionEpoch)), query ? 280 : 0);
    return () => window.clearTimeout(timer);
  }, [dispatch, classAccess, query, scopeKey, sessionEpoch]);

  const refreshNeedsYou = useCallback(() => {
    if (available && classAccess && scopeKey !== undefined) {
      dispatch(getTodayNeedsYou(scopeKey ? scopeKey.split(',').map(Number) : [], sessionEpoch));
    }
  }, [available, classAccess, dispatch, scopeKey, sessionEpoch]);

  useEffect(refreshNeedsYou, [refreshNeedsYou]);

  if (!available) {
    return (
      <Stack spacing={2.5} sx={{ maxWidth: 360, ml: 'auto', mb: 3 }}>
        {quickActions}
        <DashboardUpdates />
      </Stack>
    );
  }

  return (
    <Box component="section" aria-labelledby="dashboard-today" sx={{ mb: 3 }}>
      <Stack component="header" spacing={2.5} sx={{ mb: 2.5 }}>
        <Box sx={{ ...pilotSectionSx, px: 2, py: .75, display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, flexWrap: 'wrap' }}>
          <Stack direction="row" useFlexGap spacing={1} sx={{ alignItems: 'center', flexWrap: 'wrap', minWidth: 0 }}>
            <Typography variant="body2" color="text.secondary" sx={{ fontWeight: 600 }}>
              {$t(showAll ? 'dashboard_today_view_temporary' : 'dashboard_today_view_my_view')}
            </Typography>
            {scope && (scope.labels.length ? scope.labels : [$t('dashboard_today_view_all')]).map(label => (
              <Chip key={label} label={label} variant="outlined" size="small" sx={{
                height: 'auto', minHeight: 30, borderRadius: '8px', maxWidth: '100%',
                '& .MuiChip-label': { whiteSpace: 'normal', overflowWrap: 'anywhere', py: .5 }
              }} />
            ))}
          </Stack>
          <Stack direction="row" spacing={1} useFlexGap sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
            {(showAll || view?.selectedIds.length > 0 || scopeError) && (
              <Button color="secondary" size="small" onClick={() => setAllViewEpoch(showAll ? undefined : sessionEpoch)}>
                {$t(showAll ? 'dashboard_today_view_use_saved' : 'dashboard_today_view_show_all')}
              </Button>
            )}
            <Button color="secondary" variant="outlined" size="small" startIcon={<TuneRounded />}
              disabled={view?.status !== 'ready'} onClick={() => setEdit({ sessionEpoch })}>
              {$t('dashboard_today_view_edit')}
            </Button>
          </Stack>
        </Box>
        <Stack direction="row" spacing={1.5} useFlexGap sx={{ alignItems: 'baseline', justifyContent: 'space-between', flexWrap: 'wrap' }}>
          <Typography id="dashboard-today" component="h2" sx={pilotTitleSx}>{$t('today')}</Typography>
          <Typography component="time" dateTime={formatInTimeZone(new Date(), 'Australia/Sydney', 'yyyy-MM-dd')}
            variant="body2" color="text.secondary" sx={{ display: 'inline-flex', alignItems: 'center', gap: .75 }}>
            <CalendarTodayOutlined aria-hidden fontSize="small" />
            {formatInTimeZone(new Date(), 'Australia/Sydney', 'EEEE d MMMM')}
          </Typography>
        </Stack>
      </Stack>
      {scopeError && (
        <Alert severity="warning" sx={{ mb: 1.5 }} action={<Button color="inherit" onClick={retry}>{$t('dashboard_pilot_retry')}</Button>}>
          {$t('dashboard_today_view_load_error')}
        </Alert>
      )}
      {hasUnavailableCategories && <Alert severity="info" sx={{ mb: 1.5 }}>{$t('dashboard_today_view_unavailable')}</Alert>}
      <DashboardTodayViewDialog
        open={Boolean(edit)}
        categories={view?.categories || []}
        selectedIds={view?.selectedIds || []}
        loading={view?.status === 'loading'}
        saving={Boolean(editingSave && view?.saveStatus === 'saving')}
        error={editingSave && view?.saveStatus === 'error' ? $t('dashboard_today_view_save_error') : undefined}
        onClose={() => setEdit(undefined)}
        onSave={save}
      />
      <Box sx={{
        display: 'grid', alignItems: 'start', gap: 2.5,
        gridTemplateColumns: classAccess ? { xs: 'minmax(0, 1fr)', md: 'minmax(0, 2fr) minmax(16rem, 1fr)' } : 'minmax(0, 1fr)'
      }}>
        {classAccess && (
          <Stack spacing={2.5} sx={{ minWidth: 0 }}>
            {scope && (
              <NeedsYou key={scopeKey} rows={currentNeeds?.rows ?? []} status={currentNeeds?.status ?? 'loading'} onRetry={refreshNeedsYou} />
            )}
            <Box component="section" aria-labelledby="dashboard-today-upcoming" sx={pilotSectionSx}>
              <Stack direction="row" spacing={1} sx={{ alignItems: 'center', justifyContent: 'space-between', mb: 1.25 }}>
                <Typography id="dashboard-today-upcoming" component="h3" sx={pilotSectionTitleSx}>
                  {$t(query ? 'dashboard_pilot_matching_classes' : 'dashboard_pilot_upcoming_classes')}
                </Typography>
                {scope && (
                  <Link color="secondary" href={classListHref} underline="hover" sx={{ display: 'inline-flex', alignItems: 'center', minHeight: 44 }}>
                    {$t(classFilter ? 'dashboard_today_view_classes' : 'dashboard_pilot_all_classes')}
                  </Link>
                )}
              </Stack>
              <TextField
                type="search"
                fullWidth
                size="small"
                placeholder={$t('dashboard_pilot_class_search')}
                value={search}
                disabled={!scope}
                onChange={event => setSearch(event.target.value)}
                slotProps={{ input: { startAdornment: <InputAdornment position="start"><SearchRounded fontSize="small" /></InputAdornment> }, htmlInput: { 'aria-label': $t('dashboard_pilot_class_search'), maxLength: 80 } }}
              />
              <Box role="status" aria-live="polite" sx={{ mt: 1.25 }}>
                {(!current || current.status === 'loading') && !(scopeError || (!scope && hasUnavailableCategories))
                  && <CircularProgress size={19} aria-label={$t('dashboard_pilot_loading_classes')} />}
                {current?.status === 'error' && (
                  <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
                    <Typography variant="body2">{$t('dashboard_pilot_classes_error')}</Typography>
                    <Button color="secondary" size="small" onClick={() => dispatch(getPilotClasses(query, scope.ids, sessionEpoch))}>{$t('dashboard_pilot_retry')}</Button>
                  </Stack>
                )}
                {current?.status === 'ready' && (current.rows.length ? (
                  <Box component="ul" sx={{ listStyle: 'none', m: 0, p: 0 }}>
                    {current.rows.map(row => (
                      <Box component="li" key={row.id} sx={{ borderBottom: 1, borderColor: 'divider', '&:last-child': { borderBottom: 0 } }}>
                        <Link href={classWorkspacePath(row.id)} color="inherit" underline="none" sx={theme => ({
                          display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, py: 1, px: .5, borderRadius: '8px', minHeight: 44,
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
          </Stack>
        )}
        <Stack spacing={2.5} sx={{ minWidth: 0 }}>
          {quickActions}
          {showFunding && (
            <Box sx={pilotSectionSx}>
              <Stack direction="row" spacing={1} sx={{ alignItems: 'center' }}>
                <FactCheckOutlined aria-hidden color="secondary" />
                <Typography component="h3" sx={pilotSectionTitleSx}>{$t('funding_workspace_title')}</Typography>
              </Stack>
              <Typography variant="body2" color="text.secondary" sx={{ my: 1.25 }}>{$t('dashboard_pilot_funding_detail')}</Typography>
              <Button href={showAll ? `${FUNDING_WORKSPACE_PATH}?view=all` : FUNDING_WORKSPACE_PATH}
                color="secondary" variant="outlined" endIcon={<ArrowForwardRounded />}>
                {$t('dashboard_pilot_review_funding')}
              </Button>
            </Box>
          )}
          <DashboardUpdates />
        </Stack>
      </Box>
    </Box>
  );
};

export default DashboardToday;
