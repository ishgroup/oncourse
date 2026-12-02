/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import DashboardUpdates, { getDashboardUpdateSummary } from '../../js/containers/dashboard/components/action-body/components/DashboardUpdates';

jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return { __esModule: true, default: key => translations[key] };
});

jest.mock('../../js/common/utils/hooks', () => ({
  useAppSelector: select => select({ dashboard: { blogPosts: [{ title: 'Test release', published: '2026-07-02' }] } })
}));

jest.mock('../../js/common/components/news/NewsRender', () => ({
  __esModule: true,
  default: ({ showHistory }) => showHistory && <p>Full update history</p>
}));

it('uses the latest dashboard release and only shows an explicitly authored, current administrator notice', () => {
  const today = new Date(2026, 7, 5);
  const feed = [
    { title: 'New release', published: '2026-08-04' },
    { title: 'Action Required - generic title', published: '2026-07-30' },
    { title: 'Newer, but for another screen', published: '2026-08-05', page: 'class' },
    { title: 'Old release', published: '2026-07-25', adminNotice: 'Old notice', adminNoticeUntil: '2026-08-04' }
  ];

  expect(getDashboardUpdateSummary(feed, today)).toEqual({ title: 'New release', date: '4 Aug 2026', adminNotice: undefined });
  expect(getDashboardUpdateSummary([
    ...feed,
    { title: 'Older note', published: '2026-07-26', adminNotice: 'Check the notice', adminNoticeUntil: '2026-08-05' }
  ], today).adminNotice).toBe('Check the notice');
});

it('expands a compact release summary into the existing update history', () => {
  render(<DashboardUpdates />);

  expect(screen.getByText('Test release')).toBeInTheDocument();
  expect(screen.getByText(/2 Jul 2026/)).toBeInTheDocument();
  expect(screen.queryByText('For administrators')).not.toBeInTheDocument();
  expect(screen.queryByText('Full update history')).not.toBeInTheDocument();

  fireEvent.click(screen.getByRole('button', { name: 'View update notes' }));
  expect(screen.getByRole('dialog', { name: 'Update notes' })).toBeInTheDocument();
  expect(screen.getByText('Full update history')).toBeInTheDocument();
});
