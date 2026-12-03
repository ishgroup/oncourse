/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowBackRounded from '@mui/icons-material/ArrowBackRounded';
import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded';
import CalendarMonthOutlined from '@mui/icons-material/CalendarMonthOutlined';
import CheckRounded from '@mui/icons-material/CheckRounded';
import PersonSearchOutlined from '@mui/icons-material/PersonSearchOutlined';
import { Alert, Box, Button, Link, Typography } from '@mui/material';
import { alpha } from '@mui/material/styles';
import $t from '@t';
import React from 'react';
import { Link as RouterLink } from 'react-router-dom';
import { pilotActionSx, pilotNavigationLinkSx, pilotSectionTitleSx, workspaceContentWidth } from '../../../common/styles/workspaceStyles';
import { PilotHomeLink } from '../../dashboard/components/pilot/PilotHomeLink';

export type GuidedCheckoutStage = 'class' | 'people' | 'review' | 'funding' | 'payment';

export const GuidedCheckoutLayout = ({
  header, workspaceClass, bodyClass, children
}: { header?: React.ReactNode; workspaceClass: string; bodyClass: string; children: React.ReactNode }) => {
  const standardLayout = header ? undefined : { display: 'contents' };
  return (
    <div className={header ? workspaceClass : undefined} style={standardLayout}>
      {header}
      <div className={header ? bodyClass : undefined} style={standardLayout}>{children}</div>
    </div>
  );
};

interface HeaderProps {
  stage: GuidedCheckoutStage;
  fundingAvailable?: boolean;
  hasItem: boolean;
  hasContact: boolean;
  onHome?: (event: React.MouseEvent<HTMLAnchorElement>) => void;
  homeDisabled?: boolean;
  onBack?: () => void;
  onContinue?: () => void;
  navigationDisabled: boolean;
  continueDisabled: boolean;
  studentFirst?: boolean;
  noPaymentRequired?: boolean;
}

export const GuidedCheckoutHeader = ({
  stage,
  fundingAvailable,
  hasItem,
  hasContact,
  onHome,
  homeDisabled,
  onBack,
  onContinue,
  navigationDisabled,
  continueDisabled,
  studentFirst,
  noPaymentRequired
}: HeaderProps) => {
  const classStep = { key: 'class', label: $t('guided_checkout_class_step'), complete: hasItem };
  const peopleStep = { key: 'people', label: $t('guided_checkout_people_step'), complete: hasContact };
  const showFundingStep = fundingAvailable || stage === 'funding';
  const steps = [
    ...(studentFirst ? [peopleStep, classStep] : [classStep, peopleStep]),
    { key: 'review', label: $t('guided_checkout_review_step'), complete: false },
    ...(showFundingStep ? [
      { key: 'funding', label: $t('guided_checkout_funding_step'), complete: false },
      { key: 'payment', label: $t('Payment'), complete: false }
    ] : [])
  ];
  const visibleStage = stage === 'payment' && !showFundingStep ? 'review' : stage;
  const currentIndex = steps.findIndex(step => step.key === visibleStage);
  const isBooking = stage === 'class' || stage === 'people';
  const continueLabel = isBooking ? 'guided_checkout_review_booking'
    : stage === 'review' && fundingAvailable ? 'guided_checkout_review_funding_invoice'
      : noPaymentRequired ? 'guided_checkout_continue_no_payment' : 'guided_checkout_continue_payment';

  return (
    <Box component="header" sx={theme => ({
      flex: '0 0 auto',
      borderBottom: `1px solid ${theme.palette.divider}`,
      backgroundColor: theme.palette.background.paper,
      px: { xs: 2, md: 3 },
      py: { xs: 1.25, md: 1.5 }
    })}>
      <Box sx={{
        display: 'grid', alignItems: 'center', maxWidth: workspaceContentWidth, mx: 'auto',
        gridTemplateColumns: { xs: 'minmax(0, 1fr) auto', md: 'auto minmax(0, 1fr) auto' },
        gridTemplateAreas: { xs: '"title actions" "steps steps"', md: '"title steps actions"' },
        columnGap: { xs: 1.25, md: 2.5 }, rowGap: 1
      }}>
        <Box sx={{ gridArea: 'title', display: 'flex', alignItems: 'center', gap: 1.5, flexWrap: 'wrap' }}>
          {onHome && (
            <PilotHomeLink onNavigate={onHome} disabled={homeDisabled}
              sx={{ pr: 1.5, borderRight: '1px solid', borderColor: 'divider' }} />
          )}
          <Typography component="h1" sx={{
            ...pilotSectionTitleSx, fontSize: { xs: 18, md: 20 }, letterSpacing: '-.025em', lineHeight: 1.2
          }}>
            {$t('dashboard_quick_enrol')}
          </Typography>
        </Box>
        <Box component="ol" aria-label={$t('guided_checkout_steps')} sx={{
          gridArea: 'steps', display: 'flex', alignItems: 'center', gap: { xs: .5, md: .75 },
          m: 0, p: 0, minWidth: 0, listStyle: 'none', flexWrap: 'wrap'
        }}>
          {steps.map(({ key, label, complete }, index) => {
            const current = index === currentIndex;
            return (
              <Box
                key={key}
                component="li"
                aria-current={current ? 'step' : undefined}
                sx={theme => ({
                  display: 'inline-flex', gap: .625, alignItems: 'center', minHeight: 32,
                  px: { xs: .75, md: 1 }, py: .375, border: '1px solid', borderRadius: 999,
                  borderColor: current ? alpha(theme.palette.secondary.main, .4) : 'divider',
                  color: current || complete ? 'text.primary' : 'text.secondary',
                  fontSize: { xs: '.75rem', md: '.8125rem' }, lineHeight: 1.2, fontWeight: current ? 750 : 600,
                  backgroundColor: current ? alpha(theme.palette.secondary.main, .09) : 'transparent'
                })}
              >
                <Box component="span" aria-hidden="true" sx={theme => ({
                  display: 'grid', placeItems: 'center', flexShrink: 0, width: 18, height: 18, borderRadius: '50%',
                  fontSize: '.6875rem', fontWeight: 700,
                  backgroundColor: current ? 'secondary.main'
                    : complete ? alpha(theme.palette.secondary.main, .13) : 'action.hover',
                  color: current ? 'secondary.contrastText' : 'inherit'
                })}>
                  {complete && !current ? <CheckRounded sx={{ fontSize: 12 }} /> : index + 1}
                </Box>
                {label}
              </Box>
            );
          })}
        </Box>
        {(onBack || onContinue) && (
          <Box sx={{
            gridArea: 'actions', display: 'flex', gap: .75, alignItems: 'center', justifyContent: 'flex-end', flexWrap: 'wrap',
            '& .MuiButton-root': { ...pilotActionSx, minHeight: 32 }
          }}>
            {onBack && (
              <Button type="button" size="small" color="secondary" startIcon={<ArrowBackRounded />}
                disabled={navigationDisabled} onClick={onBack}>
                {$t(stage === 'funding' ? 'guided_checkout_back_to_review' : 'guided_checkout_back_to_booking')}
              </Button>
            )}
            {onContinue && (
              <Button type="button" size="small" variant="contained" disableElevation color="secondary" endIcon={<ArrowForwardRounded />}
                disabled={navigationDisabled || continueDisabled} onClick={onContinue}>
                {$t(continueLabel)}
              </Button>
            )}
          </Box>
        )}
      </Box>
    </Box>
  );
};

interface BookingPromptProps {
  hasContact: boolean;
  hasItem: boolean;
  hasClass: boolean;
  loading: boolean;
  readyToReview: boolean;
  disabled: boolean;
  onFindContact: () => void;
  onFindClass: () => void;
  studentFirst?: boolean;
}

export const GuidedBookingPrompt = (
  { hasContact, hasItem, hasClass, loading, readyToReview, disabled, onFindContact, onFindClass, studentFirst }: BookingPromptProps
) => {
  const choosingClass = !hasItem && !readyToReview;
  const firstContactLabel = choosingClass ? 'guided_checkout_learner_first'
    : hasClass ? 'guided_checkout_find_learner' : 'guided_checkout_find_contact';
  const findClass = (
    <Button type="button" variant={choosingClass ? 'contained' : 'outlined'} color="secondary"
      startIcon={<CalendarMonthOutlined />} disabled={disabled} onClick={onFindClass}>
      {$t('guided_checkout_find_class')}
    </Button>
  );
  const findContact = (
    <Button type="button" variant={choosingClass || readyToReview ? 'outlined' : 'contained'} color="secondary"
      startIcon={<PersonSearchOutlined />} disabled={disabled} onClick={onFindContact}>
      {$t(hasContact ? 'guided_checkout_add_contact' : firstContactLabel)}
    </Button>
  );

  return (
    <Box sx={theme => ({
      maxWidth: 780,
      mx: 'auto',
      my: { xs: 1.5, md: 3.5 },
      p: { xs: 2.5, md: 4 },
      borderRadius: 3,
      border: `1px solid ${alpha(theme.palette.secondary.main, .3)}`,
      backgroundColor: alpha(theme.palette.secondary.main, .07)
    })}>
      <Typography component="h2" sx={{ fontSize: { xs: '1.35rem', md: '1.75rem' }, fontWeight: 750, letterSpacing: '-.03em' }}>
        {$t(loading ? 'guided_checkout_prefill_loading' : readyToReview
          ? 'guided_checkout_ready' : choosingClass
            ? studentFirst && hasContact ? 'guided_checkout_choose_student_class' : 'guided_checkout_choose_class'
            : hasClass ? 'guided_checkout_people_title' : 'guided_checkout_who')}
      </Typography>
      {!loading && (
        <>
          <Typography sx={{ mt: 1, color: 'text.secondary', maxWidth: '55ch', fontSize: '.95rem' }}>
            {$t(readyToReview ? 'guided_checkout_ready_detail'
              : choosingClass ? 'guided_checkout_choose_class_detail' : hasClass
                ? 'guided_checkout_people_detail' : 'guided_checkout_who_detail')}
          </Typography>
          <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5, mt: 2.5 }}>
            {choosingClass ? <>{findClass}{findContact}</> : <>{findContact}{findClass}</>}
          </Box>
        </>
      )}
    </Box>
  );
};

const studentBookingAlerts = {
  unavailable: 'guided_checkout_student_unavailable',
  denied: 'guided_checkout_student_access_denied'
} as const;

export const GuidedStudentBookingNotice = ({
  studentHref, status, onBack
}: {
  studentHref?: string;
  status: 'loading' | 'ready' | 'unavailable' | 'denied';
  onBack: React.MouseEventHandler<HTMLAnchorElement>;
}) => (
  <Box sx={{ mb: 2 }}>
    {studentHref && (
      <Link component={RouterLink} to={studentHref} color="secondary" underline="hover"
        onClick={onBack} sx={pilotNavigationLinkSx}>
        <ArrowBackRounded sx={{ fontSize: 18 }} />
        {$t('guided_checkout_back_to_student')}
      </Link>
    )}
    {status === 'loading' && <Typography role="status" sx={{ mt: 1 }}>{$t('guided_checkout_student_loading')}</Typography>}
    {studentBookingAlerts[status] && (
      <Alert severity="warning" sx={{ mt: 1 }} action={status === 'unavailable' && (
        <Button href="/checkout?guided=1" target="_blank" rel="noopener" color="inherit" size="small" sx={pilotActionSx}>
          {$t('start_new_checkout')}
        </Button>
      )}>
        {$t(studentBookingAlerts[status])}
      </Alert>
    )}
  </Box>
);

export const GuidedStudentSuccess = ({ studentHref, enrolmentIds }: { studentHref: string; enrolmentIds: number[] }) => (
  <Box sx={{ display: 'flex', gap: 1, flexWrap: 'wrap', mb: 2 }}>
    <Button component={RouterLink} to={studentHref} color="secondary" startIcon={<ArrowBackRounded />}
      sx={pilotActionSx}>
      {$t('guided_checkout_back_to_student')}
    </Button>
    {enrolmentIds.map(id => (
      <Button key={id} component={RouterLink} to={`/enrolment/${id}`} color="secondary"
        variant="outlined" sx={pilotActionSx}>
        {$t('guided_checkout_open_enrolment')}{enrolmentIds.length > 1 ? ` #${id}` : ''}
      </Button>
    ))}
  </Box>
);

export const GuidedBookingContext = ({ items, contacts, payer }: { items: string[]; contacts: string[]; payer?: string }) => {
  const groups = [
    { label: $t('guided_checkout_context_items'), value: items.join(', ') },
    { label: $t('guided_checkout_context_contact'), value: contacts.join(', ') },
    { label: $t('payer'), value: payer }
  ].filter(group => group.value);

  return groups.length ? (
    <Box component="dl" aria-label={$t('guided_checkout_booking_context')} sx={{
      display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(8rem, 1fr))', gap: 1.5,
      m: 0, mb: 2, p: 1.5, borderRadius: 2, border: '1px solid', borderColor: 'divider'
    }}>
      {groups.map(({ label, value }) => (
        <Box key={label} sx={{ minWidth: 0 }}>
          <Typography component="dt" variant="caption" color="text.secondary">{label}</Typography>
          <Typography component="dd" variant="body2" title={value} sx={{ m: 0, fontWeight: 650 }}>{value}</Typography>
        </Box>
      ))}
    </Box>
  ) : null;
};
