/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen } from '@testing-library/react';
import React from 'react';
import DashboardClassCount from '../../js/containers/dashboard/components/action-body/components/DashboardClassCount';

it.each([
  { active: true, count: 80, label: ' classes open for enrolment' },
  { active: false, count: 0, label: ' preparing' }
])('opens the matching class list for enrolment eligibility $active', ({ active, count, label }) => {
  render(<DashboardClassCount active={active} count={count} label={label} showLink />);

  const url = new URL(screen.getByRole('link').getAttribute('href'), 'https://tafevic.cloud.oncourse.cc');
  expect(url.pathname).toBe('/class');
  expect(url.searchParams.get('search')).toBe(
    `isCancelled is false and endDateTime > now and isActive is ${active}`
  );
  expect(url.searchParams.has('filter')).toBe(false);
});

it('keeps the count as text when links are disabled', () => {
  render(<DashboardClassCount active={false} count={0} label=" preparing" showLink={false} />);

  expect(screen.queryByRole('link')).toBeNull();
  expect(screen.getByText('0 preparing')).toBeTruthy();
});
