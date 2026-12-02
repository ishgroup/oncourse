/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowBackRounded from '@mui/icons-material/ArrowBackRounded';
import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded';
import CalendarMonthOutlined from '@mui/icons-material/CalendarMonthOutlined';
import CheckRounded from '@mui/icons-material/CheckRounded';
import PersonSearchOutlined from '@mui/icons-material/PersonSearchOutlined';
import { Box, Button, Typography } from '@mui/material';
import { alpha } from '@mui/material/styles';
import $t from '@t';
import React from 'react';

interface HeaderProps {
  stage: 'booking' | 'review' | 'payment';
  funding: boolean;
  onBack?: () => void;
  onContinue?: () => void;
  navigationDisabled: boolean;
  continueDisabled: boolean;
}

export const GuidedCheckoutHeader = ({
  stage,
  funding,
  onBack,
  onContinue,
  navigationDisabled,
  continueDisabled
}: HeaderProps) => {
  const steps = [
    { key: 'booking', label: $t('guided_checkout_booking') },
    { key: 'review', label: funding ? $t('funding_invoice') : $t('guided_checkout_review') },
    { key: 'payment', label: $t('Payment') }
  ];
  const currentIndex = steps.findIndex(step => step.key === stage);

  return (
    <Box component="header" sx={theme => ({
      flex: '0 0 auto',
      borderBottom: `1px solid ${theme.palette.divider}`,
      backgroundColor: theme.palette.background.paper,
      px: { xs: 2, md: 3 },
      py: 1.5,
      display: 'flex',
      alignItems: 'center',
      gap: { xs: 1.5, md: 3 },
      flexWrap: 'wrap'
    })}>
      <Typography component="h1" sx={{ fontSize: '1.25rem', letterSpacing: '-.025em', fontWeight: 750 }}>
        {$t('dashboard_quick_enrol')}
      </Typography>
      <Box component="ol" aria-label={$t('guided_checkout_steps')} sx={{
        display: 'flex', gap: { xs: .75, md: 1.5 }, m: 0, p: 0, flex: '1 1 auto', listStyle: 'none', flexWrap: 'wrap'
      }}>
        {steps.map(({ key, label }, index) => (
          <Box
            key={key}
            component="li"
            aria-current={index === currentIndex ? 'step' : undefined}
            sx={theme => ({
              display: 'flex', gap: .75, alignItems: 'center', px: 1, py: .5, borderRadius: 2,
              color: index === currentIndex ? 'text.primary' : 'text.secondary',
              fontSize: '.8125rem',
              fontWeight: index === currentIndex ? 700 : 500,
              backgroundColor: index === currentIndex ? alpha(theme.palette.secondary.main, .11) : 'transparent'
            })}
          >
            <Box component="span" aria-hidden="true" sx={{
              display: 'grid', placeItems: 'center', width: 22, height: 22, borderRadius: '50%',
              backgroundColor: index === currentIndex ? 'secondary.main' : 'action.hover',
              color: index === currentIndex ? 'secondary.contrastText' : 'inherit'
            }}>
              {index < currentIndex ? <CheckRounded sx={{ fontSize: 15 }} /> : index + 1}
            </Box>
            {label}
          </Box>
        ))}
      </Box>
      <Box sx={{ display: 'flex', gap: 1, alignItems: 'center' }}>
        {onBack && (
          <Button type="button" size="small" color="secondary" startIcon={<ArrowBackRounded />}
            disabled={navigationDisabled} onClick={onBack}>
            {$t('guided_checkout_back_to_booking')}
          </Button>
        )}
        {onContinue && (
          <Button type="button" variant="contained" color="secondary" endIcon={<ArrowForwardRounded />}
            disabled={navigationDisabled || continueDisabled} onClick={onContinue}>
            {$t(stage === 'booking' ? 'guided_checkout_review_booking' : 'guided_checkout_continue_payment')}
          </Button>
        )}
      </Box>
    </Box>
  );
};

interface BookingPromptProps {
  hasContact: boolean;
  readyToReview: boolean;
  disabled: boolean;
  onFindContact: () => void;
  onFindClass: () => void;
}

export const GuidedBookingPrompt = ({ hasContact, readyToReview, disabled, onFindContact, onFindClass }: BookingPromptProps) => (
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
      {$t(readyToReview ? 'guided_checkout_ready' : hasContact ? 'guided_checkout_choose_class' : 'guided_checkout_who')}
    </Typography>
    <Typography sx={{ mt: 1, color: 'text.secondary', maxWidth: '55ch', fontSize: '.95rem' }}>
      {$t(readyToReview ? 'guided_checkout_ready_detail'
        : hasContact ? 'guided_checkout_choose_class_detail' : 'guided_checkout_who_detail')}
    </Typography>
    <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5, mt: 2.5 }}>
      <Button
        type="button"
        variant={hasContact ? 'outlined' : 'contained'}
        color="secondary"
        startIcon={<PersonSearchOutlined />}
        disabled={disabled}
        onClick={onFindContact}
      >
        {$t(hasContact ? 'guided_checkout_add_contact' : 'guided_checkout_find_contact')}
      </Button>
      <Button
        type="button"
        variant={hasContact && !readyToReview ? 'contained' : 'outlined'}
        color="secondary"
        startIcon={<CalendarMonthOutlined />}
        disabled={disabled}
        onClick={onFindClass}
      >
        {$t('guided_checkout_find_class')}
      </Button>
    </Box>
  </Box>
);
