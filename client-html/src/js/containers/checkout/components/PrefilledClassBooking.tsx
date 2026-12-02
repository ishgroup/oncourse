/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowBackRounded from '@mui/icons-material/ArrowBackRounded';
import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded';
import PersonRemoveOutlined from '@mui/icons-material/PersonRemoveOutlined';
import { Alert, Box, Button, Divider, IconButton, Link, Paper, Typography } from '@mui/material';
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
    <Box sx={{ maxWidth: 1120, mx: 'auto', display: 'grid', gap: { xs: 2, md: 3 }, pb: 4 }}>
      <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, flexWrap: 'wrap' }}>
        <Link href={classWorkspace} color="secondary" sx={{ display: 'inline-flex', alignItems: 'center', gap: 1 }}>
          <ArrowBackRounded fontSize="small" />
          {$t('guided_checkout_return_to_class')}
        </Link>
        <Button type="button" color="secondary" size="small" onClick={onUseStandardCheckout}>
          {$t('guided_checkout_use_standard_checkout')}
        </Button>
      </Box>
      <Box>
        <Typography component="h2" sx={{ fontSize: { xs: '1.6rem', md: '2.15rem' }, fontWeight: 750, letterSpacing: '-.035em' }}>
          {$t('guided_checkout_class_booking_title')}
        </Typography>
        {classRecord && <Typography color="text.secondary" sx={{ mt: .5 }}>{classRecord.courseName}</Typography>}
      </Box>
      {loading && <Typography role="status">{$t('guided_checkout_prefill_loading')}</Typography>}
      {!loading && !classRecord && <Alert severity="error">{$t('guided_checkout_missing_class')}</Alert>}
      {classRecord && (
        <Box sx={{ display: 'grid', alignItems: 'start', gap: { xs: 2, md: 3 }, gridTemplateColumns: { xs: 'minmax(0, 1fr)', md: 'minmax(0, 1fr) minmax(265px, 340px)' } }}>
          <Paper component="section" variant="outlined" aria-label={$t('guided_checkout_find_learner')} sx={{ borderRadius: 3, p: { xs: 2, md: 3 }, minWidth: 0 }}>
            <Typography color="text.secondary" variant="body2" sx={{ mb: 2 }}>{$t('guided_checkout_people_detail')}</Typography>
            {search}
            {results}
          </Paper>
          <Paper component="aside" variant="outlined" aria-labelledby="prefilled-class-booking-summary" sx={{ borderRadius: 3, p: { xs: 2, md: 3 }, minWidth: 0, display: 'grid', gap: 1.5 }}>
            <Typography id="prefilled-class-booking-summary" component="h3" variant="h6" sx={{ fontWeight: 700 }}>
              {$t('guided_checkout_booking_context')}
            </Typography>
            <Box component="dl" sx={{ display: 'grid', gap: 1, m: 0 }}>
              <Box>
                <Typography component="dt" variant="caption" color="text.secondary">{$t('class_code')}</Typography>
                <Typography component="dd" variant="body2" sx={{ m: 0, fontWeight: 650 }}>{classRecord.courseCode}-{classRecord.code}</Typography>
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
            <Box>
              <Typography variant="caption" color="text.secondary">{$t('guided_checkout_context_contact')}</Typography>
              {contacts.length === 0 && <Typography variant="body2">{$t('guided_checkout_booking_empty_learners')}</Typography>}
              {contacts.map((contact, index) => {
                const { firstName, lastName, middleName } = contact;
                const name = getContactFullName({ firstName, lastName, middleName });
                return (
                  <Box key={contact.id}>
                    <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1 }}>
                      <Button type="button" size="small" color="secondary" onClick={() => onEditContact(contact)} sx={{ p: 0, minWidth: 0, textAlign: 'left' }}>{name}</Button>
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
                <Typography variant="caption" color="text.secondary">{$t('guided_checkout_context_items')}</Typography>
                <Typography variant="body2">{otherItems.join(', ')}</Typography>
              </Box>
            )}
            <Button type="button" color="secondary" onClick={onEditCart} disabled={!canEditCart} sx={{ justifySelf: 'start', p: 0 }}>
              {$t('guided_checkout_manage_cart')}
            </Button>
            <Divider />
            <Typography variant="body2" color="text.secondary">{$t('guided_checkout_booking_review_note')}</Typography>
            <Button type="button" variant="contained" color="secondary" endIcon={<ArrowForwardRounded />} disabled={!canReview} onClick={onReview}>
              {$t('guided_checkout_review_booking')}
            </Button>
          </Paper>
        </Box>
      )}
    </Box>
  );
};

export default PrefilledClassBooking;
