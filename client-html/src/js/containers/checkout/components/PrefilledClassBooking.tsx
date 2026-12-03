/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowBackRounded from '@mui/icons-material/ArrowBackRounded';
import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded';
import PersonRemoveOutlined from '@mui/icons-material/PersonRemoveOutlined';
import PersonSearchOutlined from '@mui/icons-material/PersonSearchOutlined';
import { Alert, Box, Button, Divider, IconButton, Link, Paper, Typography } from '@mui/material';
import { alpha } from '@mui/material/styles';
import $t from '@t';
import { format, isValid } from 'date-fns';
import { appendTimezone, III_DD_MMM_YYYY_HH_MM_AAAA } from 'ish-ui';
import React from 'react';
import { CheckoutContact, CheckoutCourseClass } from '../../../model/checkout';
import { getContactFullName } from '../../entities/contacts/utils';
import CheckoutAlertTextMessage from './CheckoutAlertTextMessage';

interface Props {
  classWorkspace: string;
  classRecord?: CheckoutCourseClass;
  contacts: (CheckoutContact & { middleName?: string })[];
  otherItems: string[];
  readOnlyContactId?: number;
  loading: boolean;
  search: React.ReactNode;
  results: React.ReactNode;
  canReview: boolean;
  canEditCart: boolean;
  onEditContact: (contact: CheckoutContact) => void;
  onRemoveContact: (contact: CheckoutContact, index: number) => void;
  onEditCart: () => void;
  onReview: () => void;
  onUseStandardCheckout: () => void;
}

const PrefilledClassBooking = ({
  classWorkspace, classRecord, contacts, otherItems, readOnlyContactId, loading, search, results,
  canReview, canEditCart, onEditContact, onRemoveContact, onEditCart, onReview, onUseStandardCheckout
}: Props) => {
  const starts = classRecord?.startDateTime ? new Date(classRecord.startDateTime) : null;
  const localStart = starts && classRecord.siteTimezone ? appendTimezone(starts, classRecord.siteTimezone) : starts;

  return (
    <Box sx={{
      maxWidth: 1160, mx: 'auto', display: 'grid', gap: { xs: 2, md: 2.5 }, pb: 4,
      '& .MuiButton-root': { textTransform: 'none', fontWeight: 650 }
    }}>
      <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, flexWrap: 'wrap' }}>
        <Link href={classWorkspace} color="secondary" underline="hover" sx={{ display: 'inline-flex', alignItems: 'center', gap: 1 }}>
          <ArrowBackRounded fontSize="small" aria-hidden="true" />
          {$t('guided_checkout_return_to_class')}
        </Link>
        <Button type="button" variant="outlined" color="secondary" size="small" onClick={onUseStandardCheckout}>
          {$t('guided_checkout_use_standard_checkout')}
        </Button>
      </Box>
      <Paper component="header" variant="outlined" sx={theme => ({
        borderRadius: 3, borderInlineStart: `4px solid ${theme.palette.secondary.main}`,
        bgcolor: alpha(theme.palette.secondary.main, .075), p: { xs: 2.5, md: 3 }
      })}>
        <Typography component="h2" sx={{ fontSize: { xs: 25, md: 36 }, fontWeight: 750, letterSpacing: '-.035em', lineHeight: 1.15 }}>
          {$t('guided_checkout_class_booking_title')}
        </Typography>
        {classRecord && <Typography color="text.secondary" sx={{ mt: .75, overflowWrap: 'anywhere' }}>{classRecord.courseName}</Typography>}
      </Paper>
      {loading && <Typography role="status">{$t('guided_checkout_prefill_loading')}</Typography>}
      {!loading && !classRecord && <Alert severity="error">{$t('guided_checkout_missing_class')}</Alert>}
      {classRecord && (
        <Box sx={{
          display: 'grid', alignItems: 'start', gap: { xs: 2, md: 2.5 },
          gridTemplateColumns: { xs: 'minmax(0, 1fr)', md: 'minmax(0, 1fr) minmax(255px, 320px)' }
        }}>
          <Paper component="section" variant="outlined" aria-label={$t('guided_checkout_find_learner')} sx={{ borderRadius: 3, p: { xs: 2, md: 3 }, minWidth: 0 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, mb: .5 }}>
              <PersonSearchOutlined color="secondary" fontSize="small" aria-hidden="true" />
              <Typography component="h3" variant="h6" sx={{ fontWeight: 750 }}>{$t('guided_checkout_find_learner')}</Typography>
            </Box>
            <Typography color="text.secondary" variant="body2" sx={{ mb: 2.25 }}>{$t('guided_checkout_people_detail')}</Typography>
            {search}
            {results}
          </Paper>
          <Paper component="aside" variant="outlined" aria-labelledby="prefilled-class-booking-summary" sx={{
            borderRadius: 3, p: { xs: 2, md: 2.5 }, minWidth: 0, display: 'grid', gap: 1.75,
            position: { md: 'sticky' }, top: { md: 16 },
            '@media (max-height: 700px)': { position: 'static' }
          }}>
            <Typography id="prefilled-class-booking-summary" component="h3" variant="h6" sx={{ fontWeight: 750 }}>
              {$t('guided_checkout_booking_context')}
            </Typography>
            <Box component="dl" sx={theme => ({
              display: 'grid', gap: 1, m: 0, p: 1.5, borderRadius: 2,
              bgcolor: alpha(theme.palette.secondary.main, .055), overflowWrap: 'anywhere',
              '& dd': { mt: .25, fontWeight: 600 }
            })}>
              <Box>
                <Typography component="dt" variant="caption" color="text.secondary">{$t('class_code')}</Typography>
                <Typography component="dd" variant="body2" sx={{ m: 0 }}>{classRecord.courseCode}-{classRecord.code}</Typography>
              </Box>
              {localStart && isValid(localStart) && (
                <Box>
                  <Typography component="dt" variant="caption" color="text.secondary">{$t('class_start_date')}</Typography>
                  <Typography component="dd" variant="body2" sx={{ m: 0 }}>{format(localStart, III_DD_MMM_YYYY_HH_MM_AAAA)}</Typography>
                </Box>
              )}
              {classRecord.site && (
                <Box>
                  <Typography component="dt" variant="caption" color="text.secondary">{$t('site')}</Typography>
                  <Typography component="dd" variant="body2" sx={{ m: 0 }}>{classRecord.site}</Typography>
                </Box>
              )}
            </Box>
            {classRecord.message && <CheckoutAlertTextMessage message={classRecord.message} />}
            <Divider />
            <Box sx={{ display: 'grid', gap: .75 }}>
              <Typography component="h4" variant="body2" sx={{ fontWeight: 700 }}>{$t('guided_checkout_context_contact')}</Typography>
              {contacts.length === 0 && <Typography variant="body2" color="text.secondary">{$t('guided_checkout_booking_empty_learners')}</Typography>}
              {contacts.map((contact, index) => {
                const { firstName, lastName, middleName } = contact;
                const name = getContactFullName({ firstName, lastName, middleName });
                return (
                  <Box key={contact.id}>
                    <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1 }}>
                      <Button type="button" size="small" color="secondary" onClick={() => onEditContact(contact)}
                        sx={{ p: 0, minWidth: 0, textAlign: 'left', overflowWrap: 'anywhere' }}>
                        {name}
                      </Button>
                      {readOnlyContactId !== contact.id && (
                        <IconButton type="button" size="small" aria-label={$t('guided_checkout_remove_learner', [name])} onClick={() => onRemoveContact(contact, index)}>
                          <PersonRemoveOutlined fontSize="small" />
                        </IconButton>
                      )}
                    </Box>
                    {contact.message && <CheckoutAlertTextMessage message={contact.message} />}
                  </Box>
                );
              })}
            </Box>
            {otherItems.length > 0 && (
              <Box>
                <Typography component="h4" variant="body2" sx={{ fontWeight: 700 }}>{$t('guided_checkout_context_items')}</Typography>
                <Typography variant="body2" sx={{ mt: .5, overflowWrap: 'anywhere' }}>{otherItems.join(', ')}</Typography>
              </Box>
            )}
            <Button type="button" color="secondary" onClick={onEditCart} disabled={!canEditCart} sx={{ justifySelf: 'start', px: 0 }}>
              {$t('guided_checkout_manage_cart')}
            </Button>
            <Box sx={{ pt: 1.5, borderTop: 1, borderColor: 'divider', display: 'grid', gap: 1.25 }}>
              <Typography variant="body2" color="text.secondary">{$t('guided_checkout_booking_review_note')}</Typography>
              <Button type="button" variant="contained" disableElevation color="secondary" endIcon={<ArrowForwardRounded />}
                disabled={!canReview} onClick={onReview} sx={{ minHeight: 42 }}>
                {$t('guided_checkout_review_booking')}
              </Button>
            </Box>
          </Paper>
        </Box>
      )}
    </Box>
  );
};

export default PrefilledClassBooking;
