/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import Link from '@mui/material/Link';
import Typography from '@mui/material/Typography';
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
  // Match the eligibility/date conditions used by DashboardApiImpl for these two counts.
  const search = `isCancelled is false and endDateTime > now and isActive is ${active}`;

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
