/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowOutwardRounded from '@mui/icons-material/ArrowOutwardRounded';
import { Box, Button, Dialog, DialogActions, DialogContent, DialogTitle, Typography } from '@mui/material';
import $t from '@t';
import { format, isValid, parseISO, startOfDay } from 'date-fns';
import React, { useId, useState } from 'react';
import NewsRender from '../../../../../common/components/news/NewsRender';
import { pilotSectionSx, pilotSectionTitleSx } from '../../../../../common/styles/workspaceStyles';
import { useAppSelector } from '../../../../../common/utils/hooks';

interface UpdatePost {
  title?: string;
  published?: string;
  page?: string;
  adminNotice?: string;
  adminNoticeUntil?: string;
}

const publishedDate = (value: string) => typeof value === 'string' ? parseISO(value) : null;
const timestamp = (post: UpdatePost) => publishedDate(post.published)?.getTime() || 0;

export const getDashboardUpdateSummary = (posts: UpdatePost[], today = new Date()) => {
  const updates = posts.filter(post => post && !post.page && typeof post.title === 'string' && post.title.trim())
    .reverse().sort((left, right) => timestamp(right) - timestamp(left));
  const latest = updates[0];
  const date = publishedDate(latest?.published);
  const currentDay = startOfDay(today);
  // The feed publisher explicitly supplies this plain-text notice and its optional last display date.
  const notice = updates.find(post => {
    if (typeof post.adminNotice !== 'string' || !post.adminNotice.trim()) return false;
    const until = publishedDate(post.adminNoticeUntil);
    return !post.adminNoticeUntil || (isValid(until) && until >= currentDay);
  });
  return {
    title: latest?.title.trim(),
    date: isValid(date) ? format(date, 'd MMM yyyy') : undefined,
    adminNotice: notice?.adminNotice.trim()
  };
};

const DashboardUpdates = () => {
  const posts = useAppSelector(state => state.dashboard.blogPosts);
  const { title, date, adminNotice } = getDashboardUpdateSummary(Array.isArray(posts) ? posts : []);
  const [open, setOpen] = useState(false);
  const dialogTitle = useId();

  if (!title) return null;

  return (
    <Box component="aside" aria-label={$t('dashboard_updates_latest')} sx={pilotSectionSx}>
      {adminNotice && (
        <Box sx={{ mb: 1, overflowWrap: 'anywhere' }}>
          <Typography component="h3" variant="caption" sx={{ fontWeight: 700 }}>{$t('dashboard_updates_admin_notice')}</Typography>
          <Typography variant="body2" sx={{ display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}>{adminNotice}</Typography>
        </Box>
      )}
      <Typography component="h3" sx={pilotSectionTitleSx}>{$t('dashboard_updates_latest')}</Typography>
      <Typography variant="body2" sx={{ mt: .75, fontWeight: 600, overflowWrap: 'anywhere' }}>
        {title}
      </Typography>
      {date && <Typography variant="caption" color="text.secondary">{date}</Typography>}
      <Button type="button" color="secondary" size="small" aria-haspopup="dialog" endIcon={<ArrowOutwardRounded />}
        onClick={() => setOpen(true)} sx={{ display: 'flex', p: 0, mt: .25 }}>
        {$t('dashboard_updates_open')}
      </Button>
      <Dialog open={open} onClose={() => setOpen(false)} aria-labelledby={dialogTitle} fullWidth maxWidth="md" scroll="paper">
        <DialogTitle id={dialogTitle}>{$t('dashboard_updates_history')}</DialogTitle>
        <DialogContent dividers>
          {adminNotice && (
            <Box sx={{ mb: 2, overflowWrap: 'anywhere' }}>
              <Typography component="h3" variant="subtitle2">{$t('dashboard_updates_admin_notice')}</Typography>
              <Typography variant="body2">{adminNotice}</Typography>
            </Box>
          )}
          <NewsRender showHistory />
        </DialogContent>
        <DialogActions><Button onClick={() => setOpen(false)}>{$t('close')}</Button></DialogActions>
      </Dialog>
    </Box>
  );
};

export default DashboardUpdates;
