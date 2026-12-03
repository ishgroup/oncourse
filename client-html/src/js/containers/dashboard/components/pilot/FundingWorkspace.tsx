/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowForwardRounded from '@mui/icons-material/ArrowForwardRounded';
import {
  Alert,
  Box,
  Button,
  Chip,
  Divider,
  Link,
  List,
  ListItem,
  ListItemButton,
  ListItemText,
  Paper,
  Stack,
  Typography
} from '@mui/material';
import $t from '@t';
import React, { useCallback, useEffect, useState } from 'react';
import { useLocation } from 'react-router-dom';
import { pilotHeroSx, pilotPanelSx, pilotTitleSx } from '../../../../common/styles/workspaceStyles';
import { useTodayView } from '../../useTodayView';
import {
  FUNDING_INVOICE_LIMIT,
  FundingEnrolment,
  FundingResult,
  getFundingEnrolments,
  getFundingInvoices
} from './fundingWorkspaceRecords';

function useFundingQuery<T>(load: () => Promise<FundingResult<T>>, enabled = true, sessionEpoch?: number) {
  const [attempt, setAttempt] = useState(0);
  const [response, setResponse] = useState<{
    load: typeof load;
    attempt: number;
    sessionEpoch: number | undefined;
    result: FundingResult<T>;
  }>();

  useEffect(() => {
    if (!enabled) return undefined;

    let active = true;
    load().then(result => {
      if (active) setResponse({ load, attempt, sessionEpoch, result });
    });

    return () => {
      active = false;
    };
  }, [load, enabled, attempt, sessionEpoch]);

  return {
    result: enabled && response?.load === load && response.attempt === attempt && response.sessionEpoch === sessionEpoch ? response.result : undefined,
    retry: () => setAttempt(current => current + 1)
  };
}

const notRecorded = (value: string) => value?.trim() ? value : $t('funding_workspace_not_recorded');

const classLabel = (record: FundingEnrolment) => [record.course, record.classCode].filter(Boolean).join(' · ');

function LinkedInvoices({ enrolmentId }: { enrolmentId: number }) {
  const load = useCallback(() => getFundingInvoices(enrolmentId), [enrolmentId]);
  const { result, retry } = useFundingQuery(load);

  return (
    <Box>
      <Typography component="h3" variant="subtitle1" sx={{ fontWeight: 700, mb: 1 }}>
        {$t('funding_workspace_invoices')}
      </Typography>
      {!result && <Typography role="status">{$t('loading')}</Typography>}
      {result?.status === 'denied' && (
        <Typography color="text.secondary">{$t('funding_workspace_no_invoice_access')}</Typography>
      )}
      {result?.status === 'error' && (
        <Alert severity="error" action={<Button color="inherit" onClick={retry}>{$t('try_again')}</Button>}>
          {$t('funding_workspace_invoice_error')}
        </Alert>
      )}
      {result?.status === 'ready' && (
        result.records.length ? (
          <>
            <Stack component="ul" spacing={0.5} sx={{ listStyle: 'none', m: 0, p: 0 }}>
              {result.records.slice(0, FUNDING_INVOICE_LIMIT).map(invoice => (
                <li key={invoice.id}>
                  <Link href={`/invoice/${invoice.id}`}>
                    {$t('invoice_number')} {notRecorded(invoice.invoiceNumber)}
                  </Link>
                </li>
              ))}
            </Stack>
            {result.records.length > FUNDING_INVOICE_LIMIT && (
              <Typography color="text.secondary" sx={{ mt: 1 }}>
                {$t('funding_workspace_more_invoices')}
              </Typography>
            )}
          </>
        ) : <Typography color="text.secondary">{$t('funding_workspace_no_invoices')}</Typography>
      )}
    </Box>
  );
}

function FundingDetail({ record }: { record: FundingEnrolment }) {
  const fields = [
    [$t('status'), record.status],
    [$t('funding_contract'), record.contract],
    [$t('funding_source_state'), record.stateFundingSource],
    [$t('funding_workspace_purchasing_contract'), record.purchasingContract],
    [$t('purchasing_contract_schedule_identifier2'), record.purchasingSchedule],
    [$t('training_contract_apprenticeships'), record.trainingContract],
    [$t('client_identifier_apprenticeships'), record.clientIdentifier]
  ];

  return (
    <Paper component="section" variant="outlined" sx={{ ...pilotPanelSx, p: { xs: 2, md: 3 } }}>
      <Stack direction={{ xs: 'column', sm: 'row' }} sx={{
        gap: 2,
        justifyContent: 'space-between',
        alignItems: { xs: 'flex-start', sm: 'center' }
      }}>
        <Box>
          <Typography component="h2" variant="h6">{notRecorded(record.learner)}</Typography>
          <Typography color="text.secondary">
            {[$t('funding_workspace_enrolment_ref', [record.id]), classLabel(record)].filter(Boolean).join(' · ')}
          </Typography>
        </Box>
        <Button href={`/enrolment/${record.id}`} variant="outlined" endIcon={<ArrowForwardRounded />}>
          {$t('funding_workspace_open')}
        </Button>
      </Stack>
      <Box component="dl" sx={{
        display: 'grid',
        gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, minmax(0, 1fr))' },
        gap: 2,
        my: 2.5
      }}>
        {fields.map(([label, value]) => (
          <Box key={label}>
            <Typography component="dt" variant="body2" color="text.secondary">{label}</Typography>
            <Typography component="dd" sx={{ m: 0, overflowWrap: 'anywhere', fontWeight: value ? 600 : 400 }}>
              {notRecorded(value)}
            </Typography>
          </Box>
        ))}
      </Box>
      <Divider sx={{ mb: 2 }} />
      <LinkedInvoices enrolmentId={record.id} />
    </Paper>
  );
}

export default function FundingWorkspace({ enrolmentId }: { enrolmentId?: number }) {
  const { pathname, search } = useLocation();
  const showAll = new URLSearchParams(search).get('view') === 'all';
  const { available, sessionEpoch, view, scope, retry: retryView } = useTodayView(showAll);
  const savedViewPending = available && !showAll && (!view || view.status === 'loading');
  const savedViewError = !showAll && view?.status === 'error';
  const missingCategories = !showAll && view?.status === 'ready' && (!scope || scope.missingIds.length > 0);
  const canLoadRecords = available && (showAll || (view?.status === 'ready' && !!scope && (!!scope.ids.length || !missingCategories)));
  const categoryIds = !showAll && scope?.ids.length ? scope.ids : undefined;
  const load = useCallback(() => getFundingEnrolments(enrolmentId, categoryIds), [enrolmentId, categoryIds]);
  const { result, retry } = useFundingQuery(load, canLoadRecords, sessionEpoch);
  const [selectedId, setSelectedId] = useState<number>();
  const records = result?.status === 'ready' ? result.records : undefined;
  const record = records?.length === 1 ? records[0] : records?.find(row => row.id === selectedId);

  return (
    <Stack spacing={2.5}>
      <Paper component="header" variant="outlined" sx={pilotHeroSx}>
        <Typography component="h1" sx={pilotTitleSx}>
          {$t('funding_workspace_title')}
        </Typography>
        <Typography color="text.secondary" sx={{ mt: 0.5 }}>
          {$t('funding_workspace_subtitle')}
        </Typography>
      </Paper>
      <Paper variant="outlined" sx={{ ...pilotPanelSx, p: 2 }}>
        <Stack direction={{ xs: 'column', md: 'row' }} sx={{ gap: 2, alignItems: 'flex-start', justifyContent: 'space-between' }}>
          <Box>
            <Typography variant="body2" sx={{ fontWeight: 700 }}>
              {$t(showAll ? 'funding_workspace_all_view' : 'funding_workspace_saved_view')}
            </Typography>
            {!showAll && !!scope?.labels.length && (
              <Stack direction="row" sx={{ flexWrap: 'wrap', gap: 0.75, mt: 0.75 }}>
                {scope.labels.map(label => <Chip key={label} size="small" label={label} />)}
              </Stack>
            )}
            {!showAll && canLoadRecords && !categoryIds && (
              <Typography variant="body2" color="text.secondary">{$t('all_records')}</Typography>
            )}
          </Box>
          <Link href={showAll ? pathname : `${pathname}?view=all`}>
            {$t(showAll ? 'funding_workspace_use_saved' : 'funding_workspace_show_all')}
          </Link>
        </Stack>
      </Paper>
      {(savedViewPending || (canLoadRecords && !result)) && <Typography role="status">{$t('loading')}</Typography>}
      {savedViewError && (
        <Alert severity="error" action={<Button color="inherit" onClick={retryView}>{$t('try_again')}</Button>}>
          {$t('funding_workspace_view_error')}
        </Alert>
      )}
      {missingCategories && (
        <Alert severity="warning" action={<Button color="inherit" onClick={retryView}>{$t('try_again')}</Button>}>
          {$t('funding_workspace_missing_categories')}
        </Alert>
      )}
      {result?.status === 'denied' && <Alert severity="warning">{$t('funding_workspace_no_access')}</Alert>}
      {result?.status === 'error' && (
        <Alert severity="error" action={<Button color="inherit" onClick={retry}>{$t('try_again')}</Button>}>
          {$t('funding_workspace_load_error')}
        </Alert>
      )}
      {records && !records.length && (
        <Alert severity="info">
          {enrolmentId != null
            ? $t(categoryIds ? 'funding_workspace_scoped_missing' : 'funding_workspace_missing')
            : $t(categoryIds ? 'funding_workspace_scoped_empty' : 'funding_workspace_empty')}
        </Alert>
      )}
      {!!records?.length && (
        <Box sx={{
          display: 'grid',
          gridTemplateColumns: enrolmentId == null ? { xs: '1fr', md: 'minmax(0, 1fr) minmax(0, 1.55fr)' } : '1fr',
          gap: 2
        }}>
          {enrolmentId == null && (
            <Paper variant="outlined" sx={{ ...pilotPanelSx, alignSelf: 'start' }}>
              <Typography variant="body2" color="text.secondary" sx={{ pt: 2, px: 2 }}>
                {$t('funding_workspace_list_scope')}
              </Typography>
              <List dense aria-label={$t('funding_workspace_title')}>
                {records.map(row => (
                  <ListItem key={row.id} disablePadding>
                    <ListItemButton
                      component="button"
                      aria-pressed={record?.id === row.id}
                      selected={record?.id === row.id}
                      onClick={() => setSelectedId(row.id)}
                      sx={{ width: '100%' }}
                    >
                      <ListItemText
                        primary={notRecorded(row.learner)}
                        secondary={[$t('funding_workspace_enrolment_ref', [row.id]), classLabel(row)].filter(Boolean).join(' · ')}
                      />
                    </ListItemButton>
                  </ListItem>
                ))}
              </List>
            </Paper>
          )}
          {record
            ? <FundingDetail record={record} />
            : <Alert severity="info" sx={{ alignSelf: 'start' }}>{$t('funding_workspace_choose')}</Alert>}
        </Box>
      )}
    </Stack>
  );
}
