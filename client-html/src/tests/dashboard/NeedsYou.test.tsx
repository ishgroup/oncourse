/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import NeedsYou from '../../js/containers/dashboard/components/pilot/NeedsYou';
import type { NeedsYouClassRow } from '../../js/containers/dashboard/needsYou';

jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return {
    __esModule: true,
    default: (key, values = []) => values.reduce((copy, value) => copy.replace(/{{.+}}/, String(value)), translations[key])
  };
});

const rows: NeedsYouClassRow[] = Array.from({ length: 6 }, (_, index) => ({
  id: index + 1,
  name: `Demo class ${index + 1}`,
  code: `DEMO-${index + 1}`,
  start: '2027-02-03T23:00:00Z',
  zone: 'Australia/Melbourne',
  booked: index,
  minimum: 8
}));

it('shows class details and links and lets staff reveal every row', () => {
  render(<NeedsYou rows={rows} status="ready" onRetry={jest.fn()} />);

  expect(screen.getByRole('region', { name: 'Needs you (6)' })).toBeTruthy();
  expect(screen.getAllByRole('link')).toHaveLength(5);
  const firstClass = screen.getByRole('link', { name: /Demo class 1 DEMO-1/ });
  expect(firstClass.getAttribute('href')).toBe('/workspace/class-record/1?section=enrolments');
  expect(firstClass.textContent).toContain('Thu 4 Feb, 10:00 AM');
  expect(firstClass.textContent).toContain('0 booked');
  expect(firstClass.textContent).toContain('Minimum 8');

  const more = screen.getByRole('button', { name: 'Show all flagged classes' });
  expect(more.getAttribute('aria-expanded')).toBe('false');
  fireEvent.click(more);
  expect(screen.getByRole('button', { name: 'Show fewer' }).getAttribute('aria-expanded')).toBe('true');
  expect(screen.getByRole('link', { name: /Demo class 6 DEMO-6/ }).getAttribute('href')).toBe('/workspace/class-record/6?section=enrolments');

  fireEvent.click(screen.getByRole('button', { name: 'Show fewer' }));
  expect(screen.queryByRole('link', { name: /Demo class 6 DEMO-6/ })).toBeNull();
});

it('keeps data out of loading and error states and offers retry', () => {
  const retry = jest.fn();
  const { rerender } = render(<NeedsYou rows={rows} status="loading" onRetry={retry} />);

  expect(screen.getByRole('status').textContent).toBe('Checking upcoming classes…');
  expect(screen.queryByRole('link')).toBeNull();
  rerender(<NeedsYou rows={rows} status="error" onRetry={retry} />);
  expect(screen.getByRole('alert').textContent).toContain('Couldn’t check upcoming classes.');
  expect(screen.queryByRole('link')).toBeNull();

  fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
  expect(retry).toHaveBeenCalledTimes(1);
  rerender(<NeedsYou rows={[]} status="ready" onRetry={retry} />);
  expect(screen.getByRole('status').textContent).toBe('No upcoming classes are below minimum.');
  expect(screen.queryByRole('button')).toBeNull();
});
