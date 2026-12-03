/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { CourseClass, Session, ValidationError } from '@api/model';
import ArrowOutwardRounded from '@mui/icons-material/ArrowOutwardRounded';
import CalendarMonthOutlined from '@mui/icons-material/CalendarMonthOutlined';
import EditOutlined from '@mui/icons-material/EditOutlined';
import ExpandMoreRounded from '@mui/icons-material/ExpandMoreRounded';
import GroupsOutlined from '@mui/icons-material/GroupsOutlined';
import ShoppingCartOutlined from '@mui/icons-material/ShoppingCartOutlined';
import {
  Accordion, AccordionDetails, AccordionSummary, Alert, Box, Breadcrumbs, Button, LinearProgress, Link, Paper, Stack, Tab, Tabs, Typography,
  useMediaQuery
} from '@mui/material';
import { alpha, useTheme } from '@mui/material/styles';
import $t from '@t';
import { format } from 'date-fns';
import { formatInTimeZone } from 'date-fns-tz';
import { DD_MMM_YYYY_MINUSED, formatCurrency } from 'ish-ui';
import React, { useEffect, useId, useState } from 'react';
import { Link as RouterLink, useHistory, useLocation } from 'react-router-dom';
import { checkPermissions } from '../../../../common/actions';
import {
  pilotActionSx, pilotColors, pilotNavigationLinkSx, pilotPanelSx, pilotSectionSx, pilotSectionTitleSx, pilotStatusSx, pilotTitleSx, workspaceContentWidth
} from '../../../../common/styles/workspaceStyles';
import { useAppDispatch, useAppSelector } from '../../../../common/utils/hooks';
import CourseClassTimetableService from '../../../entities/courseClasses/components/timetable/services/CourseClassTimetableService';
import CourseClassService from '../../../entities/courseClasses/services/CourseClassService';
import { classWorkspacePath, ENROLMENT_LIST_ACCESS } from '../../pilot';
import ClassRoster from './ClassRoster';
import { PilotHomeLink } from './PilotHomeLink';
import { classCapacity, classSessionTimestamp, formatClassCapacityLabel, selectClassSession } from './classRecordActivity';

type LoadStatus = 'loading' | 'missing' | 'forbidden' | 'error';

type LoadResult<T> =
  | { status: LoadStatus }
  | { status: 'ready'; data: T };

interface ClassDetails {
  classId: number;
  record: LoadResult<CourseClass>;
  sessions: LoadResult<Session[]>;
}

const failureStatus = (error: { status?: number; data?: ValidationError }, classId?: number): LoadStatus => {
  switch (error?.status) {
    case 400:
      return classId && error.data?.propertyName === 'id' && error.data.id === String(classId) ? 'missing' : 'error';
    case 401:
    case 403:
      return 'forbidden';
    case 404:
      return 'missing';
    default:
      return 'error';
  }
};

const formatDate = (value: string | undefined, pattern: string, zone?: string) => {
  if (!value) return '';
  const timestamp = classSessionTimestamp(value);
  if (timestamp === undefined) return '';
  const instant = new Date(timestamp);
  if (!zone) return format(instant, pattern);

  try {
    return formatInTimeZone(instant, zone, pattern);
  } catch {
    return '';
  }
};

interface ClassFact {
  label: string;
  value: string | number;
}

const workspaceColumns = { xs: 'minmax(0, 1fr)', md: 'minmax(0, 1fr) minmax(235px, 300px)' } as const;

const ClassFacts = ({ facts, singleColumn = false }: { facts: ClassFact[]; singleColumn?: boolean }) => (
  <Box component="dl" sx={{
    display: 'grid', gap: singleColumn ? 0 : { xs: 1, sm: 2 }, m: 0,
    gridTemplateColumns: singleColumn ? 'minmax(0, 1fr)' : {
      xs: 'minmax(0, 1fr)', sm: 'repeat(2, minmax(0, 1fr))', lg: 'repeat(3, minmax(0, 1fr))'
    }
  }}>
    {facts.map(({ label, value }) => (
      <Box key={label} sx={{
        minWidth: 0, borderTop: 1, borderColor: 'divider', py: 1.25,
        ...(singleColumn && { display: 'flex', gap: 1, alignItems: 'baseline', justifyContent: 'space-between' })
      }}>
        <Typography component="dt" variant="body2" color="text.secondary">{label}</Typography>
        <Typography component="dd" variant="body2" sx={{
          m: 0, mt: singleColumn ? 0 : .5, fontWeight: 600, overflowWrap: 'anywhere', textAlign: singleColumn ? 'end' : 'start'
        }}>
          {value}
        </Typography>
      </Box>
    ))}
  </Box>
);

const SessionSchedule = ({ result }: { result?: LoadResult<Session[]> }) => {
  const sessions = result?.status === 'ready' ? result.data : undefined;
  const unavailable = $t('class_workspace_not_recorded');

  if (!result || result.status === 'loading') return <Typography role="status" color="text.secondary">{$t('loading')}</Typography>;
  if (result.status === 'forbidden') return <Typography color="text.secondary">{$t('class_workspace_sessions_no_access')}</Typography>;
  if (!sessions) return <Typography color="text.secondary">{$t('class_workspace_sessions_unavailable')}</Typography>;
  if (!sessions.length) return <Typography color="text.secondary">{$t('no_sessions_were_found')}</Typography>;

  return (
    <Stack component="ul" spacing={0} sx={{ m: 0, p: 0, listStyle: 'none' }}>
      {sessions.map((session, index) => {
        const start = formatDate(session.start, 'EEE d MMM yyyy, h:mm a', session.siteTimezone);
        const startDay = formatDate(session.start, 'yyyy-MM-dd', session.siteTimezone);
        const endDay = formatDate(session.end, 'yyyy-MM-dd', session.siteTimezone);
        const end = formatDate(session.end, startDay === endDay ? 'h:mm a zzz' : 'EEE d MMM yyyy, h:mm a zzz', session.siteTimezone);
        const place = [session.site, session.room].filter(Boolean).join(' · ');

        return (
          <Box key={session.id ?? index} component="li" sx={{
            py: 1.5, borderTop: 1, borderColor: 'divider',
            display: 'flex', flexWrap: 'wrap', alignItems: 'baseline', justifyContent: 'space-between', gap: 1
          }}>
            <Typography variant="body2" sx={{ fontWeight: 650 }}>
              {[start, end].filter(Boolean).join(' – ') || unavailable}
            </Typography>
            <Typography variant="body2" color="text.secondary">{place || unavailable}</Typography>
          </Box>
        );
      })}
    </Stack>
  );
};

type DetailSection = 'overview' | 'timetable' | 'enrolments' | 'pricing';

interface RecordDetailsProps {
  courseClass: CourseClass;
  sessionResult?: LoadResult<Session[]>;
  upcoming: ReturnType<typeof selectClassSession>;
  timetableHref: string;
  canViewEnrolments?: boolean;
  currencySymbol?: string;
}

const ClassRecordDetails = ({ courseClass, sessionResult, upcoming, timetableHref, canViewEnrolments, currencySymbol }: RecordDetailsProps) => {
  const location = useLocation();
  const history = useHistory();
  const sectionId = useId();
  const theme = useTheme();
  const compactTabs = useMediaQuery(theme.breakpoints.down('sm'));
  const tabs = {
    overview: $t('overview'),
    timetable: $t('timetable'),
    enrolments: $t('class_workspace_record_enrolments'),
    pricing: $t('class_workspace_record_pricing')
  };
  const unavailable = $t('class_workspace_not_recorded');
  const sectionParam = new URLSearchParams(location.search).get('section');
  const section = (Object.keys(tabs).find(key => key === sectionParam) || 'overview') as DetailSection;
  const showSection = (next: DetailSection, focusTab = false) => {
    if (next !== section) {
      const search = new URLSearchParams(location.search);
      if (next === 'overview') search.delete('section');
      else search.set('section', next);
      history.push({ ...location, search: search.toString() });
    }
    if (focusTab) document.getElementById(`${sectionId}-tab-${next}`)?.focus();
  };
  const sessions = sessionResult?.status === 'ready' ? sessionResult.data : undefined;
  const enrolmentCount = courseClass.allEnrolmentsCount;
  const tabCounts: Partial<Record<DetailSection, number>> = {
    timetable: sessions?.length,
    enrolments: canViewEnrolments && Number.isSafeInteger(enrolmentCount) && enrolmentCount >= 0 ? enrolmentCount : undefined
  };
  const firstSession = sessions?.find(session => classSessionTimestamp(session.start) !== undefined);
  const lastSession = sessions?.slice().reverse().find(session => classSessionTimestamp(session.end) !== undefined);
  const capacity = classCapacity(courseClass.successAndQueuedEnrolmentsCount, courseClass.maximumPlaces);
  const enrolmentsHref = `/enrolment?search=${encodeURIComponent(`courseClass.id is ${courseClass.id}`)}`;
  const amount = (value?: number) => Number.isFinite(value) && currencySymbol ? formatCurrency(value, currencySymbol) : unavailable;
  const fee = amount(courseClass.feeExcludeGST);
  const tasks = [
    sessions && section !== 'timetable' && {
      label: $t('class_workspace_open_timetable'), href: timetableHref, icon: <CalendarMonthOutlined fontSize="small" />
    },
    canViewEnrolments && section !== 'enrolments' && {
      label: $t('class_workspace_view_enrolments'), href: enrolmentsHref, icon: <GroupsOutlined fontSize="small" />
    }
  ].filter(Boolean);
  const capacityLabel = capacity.booked !== undefined && capacity.maximum !== undefined
    ? formatClassCapacityLabel($t('class_workspace_places_booked'), capacity.booked, capacity.maximum)
    : capacity.booked ?? unavailable;
  const emptySessionKey = ({
    ready: 'class_workspace_no_upcoming_sessions',
    loading: 'loading',
    forbidden: 'class_workspace_sessions_no_access',
    missing: 'class_workspace_sessions_unavailable',
    error: 'class_workspace_sessions_unavailable'
  } as const)[sessionResult?.status ?? 'loading'];

  return (
    <Box sx={{
      display: 'grid', gap: { xs: 2, md: 2.5 }, alignItems: 'start',
      gridTemplateColumns: workspaceColumns
    }}>
      <Paper elevation={0} variant="outlined" sx={{ ...pilotPanelSx, gridColumn: '1 / -1', overflow: 'hidden' }}>
        <Tabs
          value={section}
          onChange={(_event, nextSection: DetailSection) => showSection(nextSection)}
          aria-label={$t('class_workspace_record_sections')}
          indicatorColor="secondary"
          textColor="secondary"
          variant={compactTabs ? 'fullWidth' : 'scrollable'}
          scrollButtons={compactTabs ? false : 'auto'}
          sx={{
            px: { xs: .5, sm: 1.5 },
            '& .MuiTabs-indicator': { height: 3 },
            '& .MuiTab-root': {
              ...pilotActionSx, minHeight: 48, minWidth: { xs: 0, sm: 96 }, px: { xs: .5, sm: 2 },
              fontSize: { xs: '.8125rem', sm: '.875rem' }, overflowWrap: 'anywhere', lineHeight: 1.25
            },
            '& .MuiTab-root.Mui-focusVisible': { outline: theme => `2px solid ${theme.palette.secondary.main}`, outlineOffset: -4 }
          }}
        >
          {Object.entries(tabs).map(([value, label]) => {
            const count = tabCounts[value as DetailSection];
            const countId = `${sectionId}-count-${value}`;
            return (
              <Tab
                key={value} value={value} id={`${sectionId}-tab-${value}`} aria-controls={`${sectionId}-panel-${value}`}
                aria-label={label} aria-describedby={count === undefined ? undefined : countId}
                label={count === undefined ? label : (
                  <Box component="span">{label} <Box component="span" id={countId} sx={{ fontVariantNumeric: 'tabular-nums' }}>({count})</Box></Box>
                )}
              />
            );
          })}
        </Tabs>
      </Paper>
      <Paper elevation={0} variant="outlined" sx={{ ...pilotPanelSx, overflow: 'hidden' }}>
        {Object.entries(tabs).map(([value, label]) => (
          <Box
            key={value}
            component="section"
            role="tabpanel"
            id={`${sectionId}-panel-${value}`}
            aria-labelledby={`${sectionId}-tab-${value}`}
            hidden={value !== section}
            tabIndex={0}
            sx={{ p: { xs: 2, md: 2.25 }, '&:focus-visible': { outline: theme => `2px solid ${theme.palette.secondary.main}`, outlineOffset: -2 } }}
          >
            <Typography component="h2" sx={{ ...pilotSectionTitleSx, mb: 1.5 }}>{label}</Typography>
            {value === section && value === 'overview' && (
              <Stack spacing={2.5}>
                <Box component="section" aria-labelledby={`${sectionId}-next-session`} sx={theme => ({
                  ...pilotPanelSx,
                  display: 'flex', alignItems: { xs: 'flex-start', sm: 'center' }, flexWrap: 'wrap', gap: 1.5,
                  justifyContent: 'space-between', p: { xs: 1.75, sm: 2 },
                  ...(theme.palette.mode === 'dark'
                    ? { bgcolor: alpha(theme.palette.secondary.main, .12) }
                    : { bgcolor: pilotColors.primaryTint, color: pilotColors.primaryOnTint })
                })}>
                  <Stack direction="row" spacing={1.5} sx={{ minWidth: 0, alignItems: 'flex-start' }}>
                    <CalendarMonthOutlined color="secondary" sx={{ mt: .25 }} />
                    <Box sx={{ minWidth: 0, overflowWrap: 'anywhere' }}>
                      <Typography id={`${sectionId}-next-session`} component="h3" sx={pilotSectionTitleSx}>
                        {$t(upcoming?.status === 'inProgress' ? 'class_workspace_in_progress_session' : 'class_workspace_next_session')}
                      </Typography>
                      {upcoming && (
                        <>
                          <Typography variant="body2">
                            {formatDate(upcoming.session.start, 'EEE d MMM yyyy, h:mm a zzz', upcoming.session.siteTimezone) || unavailable}
                          </Typography>
                          {(upcoming.session.site || upcoming.session.room) && (
                            <Typography variant="body2" color="text.secondary">
                              {[upcoming.session.site, upcoming.session.room].filter(Boolean).join(' · ')}
                            </Typography>
                          )}
                        </>
                      )}
                      {!upcoming && (
                        <Typography variant="body2" color="text.secondary">
                          {$t(emptySessionKey)}
                        </Typography>
                      )}
                    </Box>
                  </Stack>
                  {sessions && (
                    <Button color="secondary" endIcon={<ArrowOutwardRounded />} onClick={() => showSection('timetable', true)}>
                      {$t('class_workspace_view_sessions')}
                    </Button>
                  )}
                </Box>
                <ClassFacts facts={[
                  { label: $t('course'), value: courseClass.courseCode || unavailable },
                  { label: $t('delivery_mode'), value: courseClass.deliveryMode || unavailable },
                  { label: $t('class_workspace_sessions'), value: sessions?.length ?? unavailable },
                  { label: $t('class_start_date'), value: formatDate(courseClass.startDateTime ?? firstSession?.start, 'EEE d MMM yyyy', firstSession?.siteTimezone) || unavailable },
                  { label: $t('class_end_date'), value: formatDate(courseClass.endDateTime ?? lastSession?.end, 'EEE d MMM yyyy', lastSession?.siteTimezone) || unavailable },
                  { label: $t('location'), value: firstSession?.site || unavailable },
                ]} />
              </Stack>
            )}
            {value === section && value === 'timetable' && (
              <>
                <SessionSchedule result={sessionResult} />
                {sessions && (
                  <Button component={RouterLink} to={timetableHref} color="secondary" startIcon={<CalendarMonthOutlined />} sx={{ mt: 1.5 }}>
                    {$t('class_workspace_open_timetable')}
                  </Button>
                )}
              </>
            )}
            {value === section && value === 'enrolments' && (
              <Stack spacing={2}>
                {canViewEnrolments === true && <ClassRoster classId={courseClass.id} enrolmentsHref={enrolmentsHref} />}
                {canViewEnrolments === false && (
                  <Typography variant="body2" color="text.secondary">{$t('class_workspace_enrolments_no_access')}</Typography>
                )}
                <Accordion disableGutters variant="outlined" sx={{ '&:before': { display: 'none' } }}>
                  <AccordionSummary id={`${sectionId}-enrolment-totals`} aria-controls={`${sectionId}-totals-content`}
                    expandIcon={<ExpandMoreRounded />}>
                    <Typography variant="body2" sx={{ fontWeight: 650 }}>{$t('class_roster_totals')}</Typography>
                  </AccordionSummary>
                  <AccordionDetails>
                    <ClassFacts facts={[
                      { label: $t('class_workspace_enrolments'), value: courseClass.successAndQueuedEnrolmentsCount ?? unavailable },
                      { label: $t('maximum_places'), value: courseClass.maximumPlaces ?? unavailable },
                      { label: $t('minimum_places'), value: courseClass.minimumPlaces ?? unavailable },
                      { label: $t('class_workspace_total_enrolments'), value: courseClass.allEnrolmentsCount ?? unavailable },
                      { label: $t('class_workspace_cancelled_enrolments'), value: courseClass.canceledEnrolmentsCount ?? unavailable },
                      { label: $t('class_workspace_failed_enrolments'), value: courseClass.failedEnrolmentsCount ?? unavailable },
                    ]} />
                  </AccordionDetails>
                </Accordion>
              </Stack>
            )}
            {value === section && value === 'pricing' && (
              <>
                <ClassFacts facts={[
                  { label: $t('class_workspace_standard_fee'), value: amount(courseClass.feeExcludeGST) },
                  { label: $t('class_workspace_deposit'), value: amount(courseClass.deposit) },
                ]} />
                <Typography variant="body2" color="text.secondary" sx={{ mt: 1.5 }}>{$t('class_workspace_pricing_note')}</Typography>
              </>
            )}
          </Box>
        ))}
      </Paper>
      <Stack component="aside" spacing={2} sx={{ minWidth: 0, position: { md: 'sticky' }, top: { md: 16 } }}>
        <Paper variant="outlined" sx={pilotSectionSx}>
          <Typography component="h2" sx={{ ...pilotSectionTitleSx, mb: 1.5 }}>
            {$t('class_workspace_class_at_a_glance')}
          </Typography>
          <Stack spacing={1.5}>
            <Box>
              <Typography component="h3" variant="body2" color="text.secondary">{$t('class_workspace_record_enrolments')}</Typography>
              <Typography id={`${sectionId}-capacity`} variant="body2" sx={{ mt: .5, fontWeight: 600 }}>
                {capacityLabel}
              </Typography>
              {capacity.percent !== undefined && (
                <LinearProgress variant="determinate" value={capacity.percent} color="secondary"
                  aria-labelledby={`${sectionId}-capacity`} sx={{ mt: 1, height: 6, borderRadius: 5 }} />
              )}
              {section !== 'enrolments' && (
                <Button size="small" color="secondary" onClick={() => showSection('enrolments', true)} sx={{ mt: .5, minHeight: 44 }}>
                  {$t('class_workspace_capacity_details')}
                </Button>
              )}
            </Box>
            <Box>
              <ClassFacts singleColumn facts={[
                { label: $t('minimum_places'), value: courseClass.minimumPlaces ?? unavailable },
                { label: $t('class_workspace_standard_fee'), value: fee },
              ]} />
              {section !== 'pricing' && (
                <Button size="small" color="secondary" onClick={() => showSection('pricing', true)} sx={{ minHeight: 44 }}>
                  {$t('class_workspace_fee_details')}
                </Button>
              )}
            </Box>
          </Stack>
        </Paper>
        {!!tasks.length && (
          <Paper variant="outlined" sx={pilotSectionSx}>
            <Typography component="h2" sx={{ ...pilotSectionTitleSx, mb: .75 }}>
              {$t('class_workspace_related_tasks')}
            </Typography>
            <Stack sx={{ alignItems: 'flex-start' }}>
              {tasks.map(task => (
                <Button key={task.href} component={RouterLink} to={task.href} fullWidth color="secondary" startIcon={task.icon}
                  sx={{ minHeight: 44, justifyContent: 'flex-start', textAlign: 'left' }}>
                  {task.label}
                </Button>
              ))}
            </Stack>
          </Paper>
        )}
      </Stack>
    </Box>
  );
};

const ClassWorkspace = ({ classId, managesClass = false }: { classId: number; managesClass?: boolean }) => {
  const dispatch = useAppDispatch();
  const editPath = `/a/v1/list/entity/courseClass/${classId}`;
  const canEnrol = useAppSelector(state => state.access.ENROLMENT_CREATE === true);
  const canEdit = useAppSelector(state => state.access[editPath]?.['PUT'] === true);
  const canViewEnrolments = useAppSelector(state => state.access[ENROLMENT_LIST_ACCESS]?.['GET']);
  const currencySymbol = useAppSelector(state => state.location.currency?.shortCurrencySymbol);
  const [details, setDetails] = useState<ClassDetails>();
  const validId = Number.isSafeInteger(classId) && classId > 0;

  useEffect(() => {
    if (!validId) return undefined;

    let current = true;
    setDetails({ classId, record: { status: 'loading' }, sessions: { status: 'loading' } });

    // Native read endpoints enforce Class/view and Session/view independently.
    CourseClassService.getCourseClass(classId).then(record => {
      if (!current) return;
      if (!record || record.id !== classId) {
        setDetails({ classId, record: { status: 'missing' }, sessions: { status: 'missing' } });
        return;
      }

      setDetails({ classId, record: { status: 'ready', data: record }, sessions: { status: 'loading' } });

      if (record.isActive === true && record.isCancelled === false) {
        dispatch(checkPermissions({ keyCode: 'ENROLMENT_CREATE' }));
      }
      CourseClassTimetableService.findTimetableSessionsForCourseClasses(classId).then(sessions => {
        if (current) {
          setDetails({
            classId,
            record: { status: 'ready', data: record },
            sessions: {
              status: 'ready',
              data: [...sessions].sort((a, b) => (classSessionTimestamp(a.start) ?? Infinity) - (classSessionTimestamp(b.start) ?? Infinity))
            }
          });
        }
      }).catch(error => {
        if (current) {
          setDetails({ classId, record: { status: 'ready', data: record }, sessions: { status: failureStatus(error) } });
        }
      });
    }).catch(error => {
      if (current) {
        setDetails({ classId, record: { status: failureStatus(error, classId) }, sessions: { status: 'error' } });
      }
    });

    return () => { current = false; };
  }, [classId, dispatch, validId]);

  const record = !validId ? { status: 'missing' as const } : details?.classId === classId ? details.record : undefined;
  const sessionResult = details?.classId === classId ? details.sessions : undefined;
  const courseClass = record?.status === 'ready' ? record.data : undefined;
  useEffect(() => {
    if (managesClass && courseClass) {
      dispatch(checkPermissions({ path: editPath, method: 'PUT' }));
      dispatch(checkPermissions({ path: ENROLMENT_LIST_ACCESS, method: 'GET' }));
    }
  }, [courseClass, dispatch, editPath, managesClass]);
  const sessions = sessionResult?.status === 'ready' ? sessionResult.data : undefined;
  const classCode = [courseClass?.courseCode, courseClass?.code].filter(Boolean).join('-');
  const allowsEnrolment = courseClass?.isActive === true && courseClass.isCancelled === false;
  const showBookAction = canEnrol && allowsEnrolment;
  const showEditAction = managesClass && canEdit;
  const firstSession = sessions?.find(session => classSessionTimestamp(session.start) !== undefined);
  const startDateLabel = formatDate(courseClass?.startDateTime ?? firstSession?.start, 'EEE d MMM yyyy', firstSession?.siteTimezone);
  const upcoming = managesClass ? selectClassSession(sessions || []) : undefined;
  const linkedSession = upcoming?.session || firstSession;
  const timetableDate = formatDate(linkedSession?.start, DD_MMM_YYYY_MINUSED, linkedSession?.siteTimezone);
  const timetableParams = new URLSearchParams();
  if (timetableDate) timetableParams.set('selectedDate', timetableDate);
  if (managesClass && validId) timetableParams.set('search', `courseClass.id is ${classId}`);
  const timetableQuery = timetableParams.toString();
  const timetableHref = timetableQuery ? `/timetable?${timetableQuery}` : '/timetable';
  const unavailable = $t('class_workspace_not_recorded');
  const classStatus = courseClass?.isCancelled ? $t('class_workspace_cancelled')
    : courseClass?.isActive === false ? $t('class_workspace_closed')
      : allowsEnrolment ? $t(courseClass.isShownOnWeb ? 'class_workspace_online' : 'class_workspace_open') : undefined;
  const recordLabel = $t(managesClass ? 'class_workspace_record' : 'class_workspace');
  const statusColors = allowsEnrolment
    ? { bgcolor: pilotColors.primaryTint, color: pilotColors.primaryOnTint }
    : { bgcolor: pilotColors.neutralTint, color: pilotColors.neutralText };
  const facts = courseClass && [
    {
      label: $t('class_workspace_enrolments'),
      value: courseClass.successAndQueuedEnrolmentsCount ?? unavailable
    },
    {
      label: $t('maximum_places'),
      value: courseClass.maximumPlaces ?? unavailable
    },
    {
      label: $t('class_workspace_standard_fee'),
      value: Number.isFinite(courseClass.feeExcludeGST) && currencySymbol
        ? formatCurrency(courseClass.feeExcludeGST, currencySymbol)
        : unavailable
    },
    {
      label: $t('delivery_mode'),
      value: courseClass.deliveryMode || unavailable
    }
  ];
  const classMessages = {
    missing: $t('class_workspace_not_found'),
    forbidden: $t('class_workspace_no_access'),
    error: $t('class_workspace_unavailable')
  };

  return (
    <Box component="main" sx={{ width: '100%', height: '100vh', overflowY: 'auto', bgcolor: 'background.default' }}>
      <Stack spacing={2.5} sx={{ p: { xs: 2, md: 3.5 }, maxWidth: workspaceContentWidth, mx: 'auto' }}>
        <Breadcrumbs aria-label={$t('class_workspace')} sx={{ '& .MuiBreadcrumbs-li': { minWidth: 0 } }}>
          <PilotHomeLink />
          {managesClass && validId && (
            <Link component={RouterLink} to={classWorkspacePath(classId)} color="secondary" underline="hover"
              aria-label={$t('class_workspace_back_overview')} sx={pilotNavigationLinkSx}>
              {$t('overview')}
            </Link>
          )}
          <Typography component="span" variant="body2" aria-current="page" color="text.secondary">{recordLabel}</Typography>
        </Breadcrumbs>
        <Paper elevation={0} component="header" variant="outlined"
          sx={{ ...pilotPanelSx, p: { xs: 2, md: 2.5 }, display: 'flex', flexWrap: 'wrap', alignItems: 'flex-start', gap: 2 }}>
          <Stack spacing={1} sx={{ minWidth: 0, flex: '1 1 24rem' }}>
            <Stack direction="row" useFlexGap spacing={1.25} sx={{ alignItems: 'center', flexWrap: 'wrap', minWidth: 0 }}>
              <Typography component="h1" sx={pilotTitleSx}>{courseClass?.courseName || recordLabel}</Typography>
              {classStatus && (
                <Box component="span" sx={{ ...pilotStatusSx, ...statusColors }}>{classStatus}</Box>
              )}
            </Stack>
            {(classCode || startDateLabel) && (
              <Stack direction="row" useFlexGap spacing={1.5} sx={{ alignItems: 'baseline', flexWrap: 'wrap' }}>
                {classCode && <Typography variant="body2" color="text.secondary">{classCode}</Typography>}
                {startDateLabel && <Typography variant="body2" color="text.secondary">{startDateLabel}</Typography>}
              </Stack>
            )}
          </Stack>
          {courseClass && (
            <Stack direction="row" spacing={1.25} useFlexGap sx={{
              flexWrap: 'wrap', '& .MuiButton-root': pilotActionSx
            }}>
              {showBookAction && (
                <Button component={RouterLink} to={`/checkout?guided=1&courseClassId=${classId}`} variant="contained" color="secondary" startIcon={<ShoppingCartOutlined />}>
                  {$t('class_workspace_book')}
                </Button>
              )}
              {managesClass && (
                <Button component={RouterLink} to={`/class/${classId}`} variant={showBookAction ? 'outlined' : 'contained'} color="secondary"
                  startIcon={showEditAction ? <EditOutlined /> : <ArrowOutwardRounded />}>
                  {$t(showEditAction ? 'class_workspace_edit_native' : 'class_workspace_view_full')}
                </Button>
              )}
              {!managesClass && (
                <Button component={RouterLink} to={`/workspace/class-record/${classId}`} variant={showBookAction ? 'outlined' : 'contained'}
                  color="secondary" endIcon={<ArrowOutwardRounded />}>
                  {$t('class_workspace_open_record')}
                </Button>
              )}
              {!managesClass && sessions && (
                <Button component={RouterLink} to={timetableHref} color="secondary" startIcon={<CalendarMonthOutlined />}>
                  {$t('class_workspace_open_timetable')}
                </Button>
              )}
            </Stack>
          )}
        </Paper>
        {(!record || record.status === 'loading') && (
          <Typography role="status" color="text.secondary">{$t('class_workspace_loading')}</Typography>
        )}
        {record && record.status !== 'loading' && record.status !== 'ready' && (
          <Alert severity={record.status === 'error' ? 'error' : 'info'}>{classMessages[record.status]}</Alert>
        )}
        {courseClass && managesClass && (
          <ClassRecordDetails key={classId} courseClass={courseClass} sessionResult={sessionResult} upcoming={upcoming} timetableHref={timetableHref}
            canViewEnrolments={canViewEnrolments} currencySymbol={currencySymbol} />
        )}
        {courseClass && !managesClass && (
          <Box sx={{ display: 'grid', gap: 2.5, alignItems: 'start', gridTemplateColumns: workspaceColumns }}>
            <Paper component="section" aria-labelledby="class-workspace-sessions" elevation={0} variant="outlined" sx={pilotSectionSx}>
              <Typography id="class-workspace-sessions" component="h2" sx={{ ...pilotSectionTitleSx, mb: 1.5 }}>
                {$t('class_workspace_sessions')}
              </Typography>
              <SessionSchedule result={sessionResult} />
            </Paper>
            <Paper component="aside" elevation={0} variant="outlined" sx={pilotSectionSx}>
              <Typography component="h2" sx={{ ...pilotSectionTitleSx, mb: 1.25 }}>
                {$t('class_workspace_class_at_a_glance')}
              </Typography>
              <ClassFacts facts={facts} singleColumn />
            </Paper>
          </Box>
        )}
      </Stack>
    </Box>
  );
};

export default ClassWorkspace;
