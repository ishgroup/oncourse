/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowBackRounded from '@mui/icons-material/ArrowBackRounded';
import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded';
import PersonRemoveOutlined from '@mui/icons-material/PersonRemoveOutlined';
import PersonSearchOutlined from '@mui/icons-material/PersonSearchOutlined';
import { Alert, Box, Button, Divider, IconButton, Link, Paper, Typography } from '@mui/material';
import $t from '@t';
import { format, isValid } from 'date-fns';
import { appendTimezone, III_DD_MMM_YYYY_HH_MM_AAAA } from 'ish-ui';
import React from 'react';
import {
  pilotActionSx, pilotNavigationLinkSx, pilotPanelSx, pilotSectionTitleSx, pilotTitleSx, workspaceContentWidth
} from '../../../common/styles/workspaceStyles';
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
      maxWidth: workspaceContentWidth, mx: 'auto', display: 'grid', gap: { xs: 2, md: 2.5 }, pb: 2.5,
      '& .MuiButton-root': pilotActionSx
    }}>
      <Box component="header" sx={{ display: 'flex', alignItems: 'flex-end', justifyContent: 'space-between', gap: 1, flexWrap: 'wrap' }}>
        <Box sx={{ minWidth: 0 }}>
          <Link href={classWorkspace} color="secondary" underline="hover" sx={pilotNavigationLinkSx}>
            <ArrowBackRounded fontSize="small" aria-hidden="true" />
            {$t('guided_checkout_return_to_class')}
          </Link>
          <Typography component="h2" sx={pilotTitleSx}>
            {$t('guided_checkout_class_booking_title')}
          </Typography>
        </Box>
        <Button type="button" variant="outlined" color="secondary" onClick={onUseStandardCheckout}>
          {$t('guided_checkout_use_standard_checkout')}
        </Button>
      </Box>
      {loading && <Typography role="status">{$t('guided_checkout_prefill_loading')}</Typography>}
      {!loading && !classRecord && <Alert severity="error">{$t('guided_checkout_missing_class')}</Alert>}
      {classRecord && (
        <Box sx={{
          display: 'grid', alignItems: 'start', gap: { xs: 2, md: 2.5 },
          gridTemplateColumns: {
            xs: 'minmax(0, 1fr)',
            md: 'minmax(0, 1.6fr) minmax(260px, 1fr)',
            lg: 'minmax(0, 1.5fr) minmax(240px, 1fr) minmax(235px, .9fr)'
          },
          gridTemplateAreas: {
            xs: '"learners" "cart" "review"',
            md: '"learners cart" "learners review"',
            lg: '"learners cart review"'
          }
        }}>
          <Paper
            component="section"
            variant="outlined"
            aria-label={$t('guided_checkout_find_learner')}
            sx={{ ...pilotPanelSx, gridArea: 'learners', p: 2, display: 'grid', gap: 1.25 }}
          >
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
              <PersonSearchOutlined color="secondary" fontSize="small" aria-hidden="true" />
              <Typography component="h3" sx={pilotSectionTitleSx}>{$t('guided_checkout_booking_learners')}</Typography>
            </Box>
            {search}
            {results}
            {contacts.length > 0 && (
              <Box component="ul" sx={{ m: 0, p: 0, listStyle: 'none' }}>
                {contacts.map((contact, index) => {
                  const { firstName, lastName, middleName } = contact;
                  const name = getContactFullName({ firstName, lastName, middleName });
                  return (
                    <Box component="li" key={contact.id} sx={{ pt: .5, borderTop: 1, borderColor: 'divider' }}>
                      <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1 }}>
                        <Button type="button" color="secondary" onClick={() => onEditContact(contact)}
                          sx={{ px: 0, minWidth: 0, textAlign: 'left', overflowWrap: 'anywhere' }}>
                          {name}
                        </Button>
                        {readOnlyContactId !== contact.id && (
                          <IconButton
                            type="button"
                            aria-label={$t('guided_checkout_remove_learner', [name])}
                            onClick={() => onRemoveContact(contact, index)}
                            sx={{ width: 44, height: 44, flexShrink: 0 }}
                          >
                            <PersonRemoveOutlined fontSize="small" aria-hidden="true" />
                          </IconButton>
                        )}
                      </Box>
                      {contact.message && <CheckoutAlertTextMessage message={contact.message} />}
                    </Box>
                  );
                })}
              </Box>
            )}
          </Paper>
          <Paper component="section" variant="outlined" sx={{
            ...pilotPanelSx, gridArea: 'cart', p: 2, display: 'grid', gap: 1.25
          }}>
            <Typography component="h3" sx={pilotSectionTitleSx}>
              {$t('guided_checkout_booking_items')}
            </Typography>
            <Typography variant="body2" sx={{ fontWeight: 600, overflowWrap: 'anywhere' }}>{classRecord.courseName}</Typography>
            <Box component="dl" sx={{
              display: 'grid', gap: 1, m: 0, overflowWrap: 'anywhere'
            }}>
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
            {otherItems.length > 0 && (
              <>
                <Divider />
                <Typography variant="body2" sx={{ overflowWrap: 'anywhere' }}>{otherItems.join(', ')}</Typography>
              </>
            )}
            <Button type="button" variant="outlined" color="secondary" onClick={onEditCart} disabled={!canEditCart} sx={{ justifySelf: 'start' }}>
              {$t('guided_checkout_manage_cart')}
            </Button>
          </Paper>
          <Paper component="aside" variant="outlined" aria-labelledby="prefilled-class-booking-summary" sx={{
            ...pilotPanelSx, gridArea: 'review', p: 2, display: 'grid', gap: 1.25,
            borderColor: canReview ? 'secondary.main' : 'divider',
            position: { lg: 'sticky' }, top: { lg: 16 },
            '@media (max-height: 700px)': { position: 'static' }
          }}>
            <Typography id="prefilled-class-booking-summary" component="h3" sx={pilotSectionTitleSx}>
              {$t('guided_checkout_review_step')}
            </Typography>
            <Typography variant="body2" color="text.secondary">
              {$t(contacts.length ? 'guided_checkout_booking_review_note' : 'guided_checkout_booking_empty_learners')}
            </Typography>
            <Button type="button" variant="contained" disableElevation color="secondary" endIcon={<ArrowForwardRounded />}
              disabled={!canReview} onClick={onReview}>
              {$t('guided_checkout_review_booking')}
            </Button>
          </Paper>
        </Box>
      )}
    </Box>
  );
};

export default PrefilledClassBooking;
