/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Alert, Box, Button, Chip, Paper, Stack, Typography } from '@mui/material';
import { alpha } from '@mui/material/styles';
import $t from '@t';
import { formatInTimeZone } from 'date-fns-tz';
import React, { useEffect, useRef } from 'react';
import { ClassCreationGuide, ClassCreationStep } from '../../../../model/common/ListView';
import { CourseClassExtended } from '../../../../model/entities/CourseClass';
import { classCodeErrorKey } from '../utils/classCreationValidation';

const steps = [
  { step: 'details', label: 'class_creation_details' },
  { step: 'setup', label: 'class_creation_setup' },
  { step: 'review', label: 'class_creation_review' }
] as const;

const detailsSections = ['GENERAL', 'WEB'];
const detailsFields = ['courseId', 'code', 'courseCode', 'minStudentAge', 'maxStudentAge', 'isActive', 'isShownOnWeb', 'customFields'];

export const classCreationSectionStep = (section: string): ClassCreationStep => detailsSections.includes(section) ? 'details' : 'setup';

export const classCreationSections = (step: ClassCreationStep, types: string[]) => {
  if (step === 'review') return [];
  if (step === 'details') return types.filter(type => detailsSections.includes(type));
  const timetable = types.filter(type => type === 'TIMETABLE');
  return [...timetable, ...types.filter(type => type !== 'TIMETABLE' && !detailsSections.includes(type))];
};

const reviewDate = (value: string, timezone = 'Australia/Melbourne') => {
  const date = value && new Date(value);
  return date && !Number.isNaN(date.getTime()) ? formatInTimeZone(date, timezone || 'Australia/Melbourne', 'EEE d MMM yyyy, h:mm a') : undefined;
};

interface Props {
  guide: ClassCreationGuide;
  values: CourseClassExtended;
  invalid: boolean;
  syncErrors?: object;
}

const CourseClassCreationPanel = ({ guide, values, invalid, syncErrors }: Props) => {
  const { step, showDetailsErrors, submitErrors, onStepChange, onUseStandardForm } = guide;
  const heading = useRef<HTMLHeadingElement>(null);
  const current = steps.findIndex(item => item.step === step);
  const classCode = [values.courseCode, values.code].filter(Boolean).join('-');
  const sessions = values.sessions || [];
  const firstSession = sessions[0];
  const finalSession = sessions[sessions.length - 1];
  const hasClassDates = values.type === 'Distant Learning' || values.type === 'Hybrid';
  const start = reviewDate(hasClassDates ? values.startDateTime : firstSession?.start, firstSession?.siteTimezone);
  const end = reviewDate(hasClassDates ? values.endDateTime : finalSession?.end, finalSession?.siteTimezone);
  const nativeError = Object.values(submitErrors || {}).find(message => typeof message === 'string' && message.trim());
  const needsDetails = [...Object.keys(syncErrors || {}), ...Object.keys(submitErrors || {})].some(key => detailsFields.includes(key));
  const codeError = values.courseId && classCodeErrorKey(values.code);

  useEffect(() => {
    heading.current?.focus({ preventScroll: true });
  }, [step]);

  const review = [
    { label: $t('course'), content: values.courseName || $t('not_set') },
    { label: $t('class_code'), content: classCode || $t('not_set') },
    { label: $t('type'), content: values.type === 'Distant Learning' ? $t('class_creation_self_paced') : values.type },
    { label: $t('class_creation_session_count'), content: sessions.length },
    { label: $t('class_start_date'), content: start },
    { label: $t('class_end_date'), content: end },
    { label: $t('expected_study_hours'), content: hasClassDates ? values.expectedHours ?? undefined : undefined },
    { label: $t('enrolments'), content: $t(values.isActive ? 'class_workspace_open' : 'class_workspace_closed') },
    { label: $t('web'), content: $t(values.isShownOnWeb ? 'visible_online' : 'not_visible') }
  ].filter(item => item.content !== undefined);

  return (
    <Paper component="header" variant="outlined" sx={theme => ({
      borderRadius: 3, p: { xs: 2, sm: 3 }, mt: { xs: 1, sm: 2 }, backgroundColor: alpha(theme.palette.secondary.main, 0.08)
    })}>
      <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, flexWrap: 'wrap', mb: 2 }}>
        <Box component="ol" aria-label={$t('class_creation_steps')} sx={{ display: 'flex', flexWrap: 'wrap', listStyle: 'none', gap: .5, m: 0, p: 0 }}>
          {steps.map((item, index) => (
            <Box key={item.step} component="li" aria-current={index === current ? 'step' : undefined}>
              <Button type="button" size="small" variant={index === current ? 'contained' : 'text'} color="secondary"
                disabled={index >= current} onClick={() => onStepChange(item.step)}>
                {$t(item.label)}
              </Button>
            </Box>
          ))}
        </Box>
        <Button type="button" color="secondary" size="small" onClick={onUseStandardForm}>{$t('class_creation_standard_form')}</Button>
      </Box>
      <Stack direction="row" sx={{ alignItems: 'center', gap: 1.5, justifyContent: 'space-between' }}>
        <Typography ref={heading} component="h1" tabIndex={-1} variant="h4" sx={{ fontWeight: 750, letterSpacing: '-.035em' }}>
          {$t(steps[current].label)}
        </Typography>
        <Chip label={$t('draft')} variant="outlined" size="small" />
      </Stack>
      {step !== 'review' && classCode && <Typography variant="body2" color="text.secondary" sx={{ mt: .5 }}>{classCode}</Typography>}
      {step === 'details' && showDetailsErrors && <Alert severity="warning" sx={{ mt: 2 }}>{$t(codeError || 'class_creation_required_details')}</Alert>}
      {step === 'review' && (
        <>
          {(nativeError || invalid) && (
            <Alert severity={nativeError ? 'error' : 'warning'} sx={{ mt: 2 }} action={<Button type="button" color="inherit" onClick={() => onStepChange(needsDetails ? 'details' : 'setup')}>{$t('class_creation_check_sections')}</Button>}>
              {nativeError || $t('class_creation_review_errors')}
            </Alert>
          )}
          <Box component="dl" sx={{ my: 2, display: 'grid', gap: 2, gridTemplateColumns: { xs: 'minmax(0, 1fr)', sm: 'repeat(2, minmax(0, 1fr))', md: 'repeat(3, minmax(0, 1fr))' } }}>
            {review.map(({ label, content }) => (
              <Box key={label} sx={{ minWidth: 0 }}>
                <Typography component="dt" variant="caption" color="text.secondary">{label}</Typography>
                <Typography component="dd" variant="body2" sx={{ m: 0, fontWeight: 650, overflowWrap: 'anywhere' }}>{content}</Typography>
              </Box>
            ))}
          </Box>
        </>
      )}
    </Paper>
  );
};

export default CourseClassCreationPanel;
