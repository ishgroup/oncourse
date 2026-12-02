/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import Link from '@mui/material/Link';
import Typography from '@mui/material/Typography';
import { formatInTimeZone } from 'date-fns-tz';
import React from 'react';

interface Props {
  count: number;
  label: string;
  active: boolean;
  showLink: boolean;
  className?: string;
}

const DashboardClassCount = ({ count, label, active, showLink, className }: Props) => {
  const text = `${count} ${label.trim()}`;
  // The dashboard compares in the app's Sydney time. AQL 'now' uses the database clock.
  const cutoff = formatInTimeZone(new Date(), 'Australia/Sydney', 'yyyy-MM-dd HH:mm');
  const search = `isCancelled is false and endDateTime > ${cutoff} and isActive is ${active}`;

  return (
    <Typography className={className}>
      {showLink ? (
        <Link color="inherit" href={`/class?${new URLSearchParams({ search })}`} target="_blank" rel="noopener" underline="always">
          {text}
        </Link>
      ) : text}
    </Typography>
  );
};

export default DashboardClassCount;
