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
import React, { useCallback, useEffect, useState } from 'react';
import { checkPermissions } from '../../../../../common/actions';
import { useAppDispatch, useAppSelector } from '../../../../../common/utils/hooks';
import { getPilotClasses, getTodayNeedsYou, saveTodayView } from '../../../actions';
import { CLASS_LIST_ACCESS, classWorkspacePath, ENROLMENT_LIST_ACCESS, FUNDING_WORKSPACE_PATH, SESSION_LIST_ACCESS } from '../../../pilot';
import { todayCategoryPredicate } from '../../../todayView';
import { useTodayView } from '../../../useTodayView';
import NeedsYou from '../../pilot/NeedsYou';
import DashboardTodayViewDialog from './DashboardTodayViewDialog';
import DashboardUpdates from './DashboardUpdates';

const dateLabel = (value: string) => {
  const date = new Date(value);
  return value && !Number.isNaN(date.getTime()) ? formatInTimeZone(date, 'Australia/Sydney', 'EEE d MMM, h:mm a') : '';
};

const DashboardToday = () => {
  const dispatch = useAppDispatch();
  const classAccess = useAppSelector(state => state.access[CLASS_LIST_ACCESS]?.['GET'] === true);
  const sessionAccess = useAppSelector(state => state.access[SESSION_LIST_ACCESS]?.['GET'] === true);
  const fundingAccess = useAppSelector(state => state.access[ENROLMENT_LIST_ACCESS]?.['GET'] === true);
  const ausReporting = useAppSelector(state => state.location.countryCode === 'AU');
  const list = useAppSelector(state => state.dashboard.pilotClasses);
  const needsYou = useAppSelector(state => state.dashboard.needsYou);
  const needsYouTutors = useAppSelector(state => state.dashboard.needsYouTutors);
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
  const currentTutors = scope && needsYouTutors?.scopeKey === scopeKey && needsYouTutors?.sessionEpoch === sessionEpoch ? needsYouTutors : undefined;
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

  useEffect(() => {
    if (available && classAccess) dispatch(checkPermissions({ path: SESSION_LIST_ACCESS, method: 'GET' }));
  }, [available, classAccess, dispatch, sessionEpoch]);

  const refreshTutorCheck = useCallback(() => {
    if (available && classAccess && sessionAccess && scopeKey !== undefined) {
      dispatch(getTodayNeedsYou(scopeKey ? scopeKey.split(',').map(Number) : [], sessionEpoch, 'missingTutor'));
    }
  }, [available, classAccess, dispatch, scopeKey, sessionAccess, sessionEpoch]);

  useEffect(refreshTutorCheck, [refreshTutorCheck]);

  if (!available) {
    return <Box sx={{ maxWidth: 330, ml: 'auto', mb: 1.5 }}><DashboardUpdates /></Box>;
  }

  return (
    <Box component="section" aria-labelledby="dashboard-today" sx={{ mb: 3 }}>
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5, mb: 1.5, '& > aside': { flex: '1 1 16rem', maxWidth: { md: 330 } } }}>
        <Box sx={theme => ({
          display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 1.5, flex: '1 1 28rem',
          minWidth: 0, borderRadius: 2.5, px: 2.5, py: 2,
          backgroundColor: alpha(theme.palette.secondary.main, .08), border: `1px solid ${theme.palette.divider}`
        })}>
          <Typography id="dashboard-today" component="h2" sx={{ fontSize: '1.7rem', letterSpacing: '-.04em', fontWeight: 750 }}>
            {$t('today')}
          </Typography>
          <Stack direction="row" useFlexGap spacing={1} sx={{ flexWrap: 'wrap', alignItems: 'center' }}>
            <Chip icon={<CalendarTodayOutlined />} label={formatInTimeZone(new Date(), 'Australia/Sydney', 'EEEE d MMMM')} />
            <Button color="secondary" startIcon={<TuneRounded />} disabled={view?.status !== 'ready'} onClick={() => setEdit({ sessionEpoch })}>
              {$t('dashboard_today_view_edit')}
            </Button>
          </Stack>
        </Box>
        <DashboardUpdates />
      </Box>
      <Stack direction="row" useFlexGap spacing={1} sx={{ alignItems: 'center', flexWrap: 'wrap', mb: 1.5 }}>
        {scope && (
          <>
            <Typography variant="body2" color="text.secondary" sx={{ fontWeight: 650 }}>
              {$t(showAll ? 'dashboard_today_view_temporary' : 'dashboard_today_view_my_view')}
            </Typography>
            {(scope.labels.length ? scope.labels : [$t('dashboard_today_view_all')]).map(label => (
              <Chip key={label} label={label} size="small" variant="outlined" />
            ))}
          </>
        )}
        {(showAll || view?.selectedIds.length > 0 || scopeError) && (
          <Button color="secondary" size="small" onClick={() => setAllViewEpoch(showAll ? undefined : sessionEpoch)}>
            {$t(showAll ? 'dashboard_today_view_use_saved' : 'dashboard_today_view_show_all')}
          </Button>
        )}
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
      {classAccess && scope && (
        <Box sx={{ mb: 1.5 }}>
          <NeedsYou
            key={scopeKey}
            rows={currentNeeds?.rows ?? []}
            status={currentNeeds?.status ?? 'loading'}
            onRetry={refreshNeedsYou}
            tutorCheck={sessionAccess ? {
              rows: currentTutors?.rows ?? [],
              status: currentTutors?.status ?? 'loading',
              onRetry: refreshTutorCheck
            } : undefined}
          />
        </Box>
      )}
      <Box sx={{ display: 'grid', gridTemplateColumns: showFunding && classAccess ? { xs: 'minmax(0, 1fr)', md: 'minmax(0, 1.8fr) minmax(0, 1fr)' } : 'minmax(0, 1fr)', gap: 1.5, alignItems: 'start' }}>
        {classAccess && (
          <Box sx={{ minWidth: 0, backgroundColor: 'background.paper', border: 1, borderColor: 'divider', borderRadius: 2.5, p: 2 }}>
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center', justifyContent: 'space-between', mb: 1.25 }}>
              <Typography component="h3" sx={{ fontSize: '1rem', fontWeight: 700 }}>
                {$t(query ? 'dashboard_pilot_matching_classes' : 'dashboard_pilot_upcoming_classes')}
              </Typography>
              {scope && (
                <Link color="inherit" href={classListHref} underline="hover">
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
            <Button href={showAll ? `${FUNDING_WORKSPACE_PATH}?view=all` : FUNDING_WORKSPACE_PATH}
              color="secondary" variant="outlined" endIcon={<ArrowForwardRounded />}>
              {$t('dashboard_pilot_review_funding')}
            </Button>
          </Box>
        )}
      </Box>
    </Box>
  );
};

export default DashboardToday;
