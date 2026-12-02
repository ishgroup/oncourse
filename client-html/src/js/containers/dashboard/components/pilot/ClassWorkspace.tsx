/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { CourseClass, Session, ValidationError } from '@api/model';
import ArrowBackRounded from '@mui/icons-material/ArrowBackRounded';
import ArrowOutwardRounded from '@mui/icons-material/ArrowOutwardRounded';
import CalendarMonthOutlined from '@mui/icons-material/CalendarMonthOutlined';
import ShoppingCartOutlined from '@mui/icons-material/ShoppingCartOutlined';
import {
  Alert, Box, Button, Chip, Link, Paper, Stack, Typography
} from '@mui/material';
import $t from '@t';
import { format } from 'date-fns';
import { formatInTimeZone } from 'date-fns-tz';
import { DD_MMM_YYYY_MINUSED, formatCurrency } from 'ish-ui';
import React, { useEffect, useState } from 'react';
import { checkPermissions } from '../../../../common/actions';
import { useAppDispatch, useAppSelector } from '../../../../common/utils/hooks';
import CourseClassTimetableService from '../../../entities/courseClasses/components/timetable/services/CourseClassTimetableService';
import CourseClassService from '../../../entities/courseClasses/services/CourseClassService';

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
  const instant = new Date(/(?:z|[+-]\d{2}:?\d{2})$/i.test(value) ? value : `${value}Z`);
  if (!Number.isFinite(instant.getTime())) return '';
  if (!zone) return format(instant, pattern);

  try {
    return formatInTimeZone(instant, zone, pattern);
  } catch {
    return '';
  }
};

const ClassWorkspace = ({ classId }: { classId: number }) => {
  const dispatch = useAppDispatch();
  const canEnrol = useAppSelector(state => state.access.ENROLMENT_CREATE === true);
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
              data: [...sessions].sort((a, b) => new Date(a.start).getTime() - new Date(b.start).getTime())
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
  const sessions = sessionResult?.status === 'ready' ? sessionResult.data : undefined;
  const classCode = [courseClass?.courseCode, courseClass?.code].filter(Boolean).join('-');
  const allowsEnrolment = courseClass?.isActive === true && courseClass.isCancelled === false;
  const firstSession = sessions?.find(session => session.start);
  const timetableDate = formatDate(firstSession?.start, DD_MMM_YYYY_MINUSED, firstSession?.siteTimezone);
  const timetableHref = timetableDate ? `/timetable?selectedDate=${encodeURIComponent(timetableDate)}` : '/timetable';
  const unavailable = $t('class_workspace_not_recorded');
  const classStatus = courseClass?.isCancelled ? $t('class_workspace_cancelled')
    : courseClass?.isActive === false ? $t('class_workspace_closed')
      : allowsEnrolment ? $t(courseClass.isShownOnWeb ? 'class_workspace_online' : 'class_workspace_open') : undefined;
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
      <Stack spacing={3} sx={{ p: { xs: 2, md: 4 }, maxWidth: 1160, mx: 'auto' }}>
        <Link href="/" color="secondary" sx={{ display: 'inline-flex', alignItems: 'center', gap: 1, width: 'fit-content' }}>
          <ArrowBackRounded fontSize="small" aria-hidden="true" />
          {$t('class_workspace_dashboard')}
        </Link>
        <Paper elevation={0} component="header" variant="outlined" sx={{ p: { xs: 2.5, md: 4 }, borderRadius: 3 }}>
          {courseClass && (
            <Typography color="text.secondary" variant="subtitle2" sx={{ mb: .75, letterSpacing: '.03em' }}>
              {$t('class_workspace')}
            </Typography>
          )}
          <Typography component="h1" sx={{ fontSize: { xs: 25, md: 36 }, fontWeight: 720, letterSpacing: '-.03em', lineHeight: 1.15 }}>
            {courseClass?.courseName || $t('class_workspace')}
          </Typography>
          {courseClass && (
            <Stack direction="row" spacing={1.25} useFlexGap sx={{ mt: 1.5, flexWrap: 'wrap', alignItems: 'center' }}>
              {classCode && <Typography variant="body2" color="text.secondary">{classCode}</Typography>}
              {classStatus && <Chip size="small" label={classStatus} variant="outlined" />}
            </Stack>
          )}
          {courseClass && (
            <Stack direction="row" spacing={1.25} useFlexGap sx={{ mt: 3, flexWrap: 'wrap' }}>
              {canEnrol && allowsEnrolment && (
                <Button href={`/checkout?guided=1&courseClassId=${classId}`} variant="contained" color="secondary"
                  startIcon={<ShoppingCartOutlined />}>
                  {$t('class_workspace_book')}
                </Button>
              )}
              <Button href={`/class/${classId}`} variant="outlined" color="secondary" endIcon={<ArrowOutwardRounded />}>
                {$t('class_workspace_open_record')}
              </Button>
              {sessions && (
                <Button href={timetableHref} color="secondary" startIcon={<CalendarMonthOutlined />}>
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
        {courseClass && (
          <>
            <Box component="dl" sx={{
              display: 'grid', gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, minmax(0, 1fr))', md: 'repeat(4, minmax(0, 1fr))' },
              gap: 1.5, m: 0
            }}>
              {facts.map(fact => (
                <Paper key={fact.label} component="div" elevation={0} variant="outlined" sx={{ p: 2, borderRadius: 2 }}>
                  <Typography component="dt" variant="body2" color="text.secondary">{fact.label}</Typography>
                  <Typography component="dd" sx={{ m: 0, mt: .5, fontSize: '1.05rem', fontWeight: 650 }}>{fact.value}</Typography>
                </Paper>
              ))}
            </Box>
            <Paper component="section" aria-labelledby="class-workspace-sessions" elevation={0} variant="outlined" sx={{ p: { xs: 2, md: 3 }, borderRadius: 3 }}>
              <Typography id="class-workspace-sessions" component="h2" variant="h6" sx={{ mb: 1.5, fontWeight: 650 }}>
                {$t('class_workspace_sessions')}
              </Typography>
              {sessionResult?.status === 'loading' && <Typography role="status" color="text.secondary">{$t('loading')}</Typography>}
              {sessionResult?.status === 'forbidden' && <Typography color="text.secondary">{$t('class_workspace_sessions_no_access')}</Typography>}
              {(sessionResult?.status === 'error' || sessionResult?.status === 'missing') && (
                <Typography color="text.secondary">{$t('class_workspace_sessions_unavailable')}</Typography>
              )}
              {sessions?.length === 0 && <Typography color="text.secondary">{$t('no_sessions_were_found')}</Typography>}
              {Boolean(sessions?.length) && (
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
              )}
            </Paper>
          </>
        )}
      </Stack>
    </Box>
  );
};

export default ClassWorkspace;
