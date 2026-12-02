/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantUsageTotals } from '@api/model';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableHead from '@mui/material/TableHead';
import TableRow from '@mui/material/TableRow';
import Typography from '@mui/material/Typography';
import $t from '@t';
import { makeAppStyles } from 'ish-ui';
import * as React from 'react';
import { useEffect } from 'react';
import { useAppDispatch, useAppSelector } from '../../../../../common/utils/hooks';
import { getAssistantUsage } from '../actions';

const useStyles = makeAppStyles()(theme => ({
  root: {
    padding: theme.spacing(2, 0),
    borderTop: `1px solid ${theme.palette.divider}`
  },
  title: {
    fontWeight: 600
  },
  table: {
    maxWidth: 560,
    margin: theme.spacing(1, 0)
  },
  numeric: {
    textAlign: "right",
    fontVariantNumeric: "tabular-nums"
  }
}));

const formatNumber = (value: number) => (value || 0).toLocaleString("en-AU");

// costs of a reply are fractions of a cent, so small totals keep 4 decimals
const formatCost = (value: number) => {
  const cost = value || 0;
  return `US$${cost.toLocaleString("en-AU", { minimumFractionDigits: 2, maximumFractionDigits: cost < 1 ? 4 : 2 })}`;
};

// a total without the messages of models that have no price is too low, so it says so
const formatTotalCost = (totals: AssistantUsageTotals) => (totals.unpricedReplies
  ? `${formatCost(totals.estimatedCost)} ${$t("assistant_usage_cost_not_known", [formatNumber(totals.unpricedReplies)])}`
  : formatCost(totals.estimatedCost));

interface UsageRow {
  label: Parameters<typeof $t>[0];
  value: (totals: AssistantUsageTotals) => string;
}

const rows: UsageRow[] = [
  { label: "assistant_usage_replies", value: totals => formatNumber(totals.replies) },
  { label: "assistant_usage_active_users", value: totals => formatNumber(totals.activeUsers) },
  { label: "assistant_usage_input_tokens", value: totals => formatNumber(totals.inputTokens) },
  { label: "assistant_usage_output_tokens", value: totals => formatNumber(totals.outputTokens) },
  { label: "assistant_usage_cache_read_tokens", value: totals => formatNumber(totals.cacheReadTokens) },
  { label: "assistant_usage_cache_write_tokens", value: totals => formatNumber(totals.cacheWriteTokens) },
  { label: "assistant_usage_estimated_cost", value: formatTotalCost },
  { label: "assistant_usage_helpful", value: totals => formatNumber(totals.helpfulFeedback) },
  { label: "assistant_usage_not_helpful", value: totals => formatNumber(totals.unhelpfulFeedback) }
];

/**
 * The assistant's usage of this college for this month and last month, shown to admins.
 */
const AssistantUsage = () => {
  const { classes } = useStyles();
  const dispatch = useAppDispatch();
  const isAdmin = useAppSelector(state => Boolean(state.systemUser?.admin));
  const usage = useAppSelector(state => state.preferences.assistantUsage);

  useEffect(() => {
    // only admins may see the usage
    if (isAdmin) {
      dispatch(getAssistantUsage());
    }
  }, [isAdmin]);

  if (!isAdmin || !usage?.thisMonth || !usage?.lastMonth) {
    return null;
  }

  const thisWeek = usage.weeklyActiveUsers?.[usage.weeklyActiveUsers.length - 1];

  return (
    <section className={classes.root} aria-labelledby="assistant-usage-title">
      <Typography id="assistant-usage-title" component="h3" variant="body2" className={classes.title}>
        {$t("assistant_usage")}
      </Typography>
      <Typography variant="body2" color="textSecondary">
        {$t("assistant_usage_description")}
      </Typography>
      <Table size="small" className={classes.table}>
        <TableHead>
          <TableRow>
            <TableCell />
            <TableCell className={classes.numeric}>{$t("this_month")}</TableCell>
            <TableCell className={classes.numeric}>{$t("last_month")}</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {rows.map(row => (
            <TableRow key={row.label}>
              <TableCell component="th" scope="row">{$t(row.label)}</TableCell>
              <TableCell className={classes.numeric}>{row.value(usage.thisMonth)}</TableCell>
              <TableCell className={classes.numeric}>{row.value(usage.lastMonth)}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      {thisWeek && (
        <Typography variant="body2" color="textSecondary">
          {$t("assistant_usage_weekly_active_users", [formatNumber(thisWeek.activeUsers)])}
        </Typography>
      )}
    </section>
  );
};

export default AssistantUsage;
