/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import NeedsYou from '../../js/containers/dashboard/components/pilot/NeedsYou';
import type { NeedsYouClassRow, NeedsYouMissingTutorRow } from '../../js/containers/dashboard/needsYou';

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

const tutorFlag: NeedsYouMissingTutorRow = {
  reason: 'missingTutor',
  id: 20,
  classId: 1,
  name: 'Demo class 1',
  code: 'DEMO-1',
  start: '2027-02-02T23:00:00Z',
  zone: 'Australia/Melbourne'
};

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

it('shows distinct flags for the same class and takes staff to the relevant section', () => {
  render(<NeedsYou rows={rows} status="ready" onRetry={jest.fn()}
    tutorCheck={{ rows: [tutorFlag], status: 'ready', onRetry: jest.fn() }} />);

  expect(screen.getByRole('region', { name: 'Needs you (7)' })).toBeTruthy();
  const links = screen.getAllByRole('link');
  expect(links).toHaveLength(5);
  expect(links[0].getAttribute('href')).toBe('/workspace/class-record/1?section=timetable');
  expect(links[0].textContent).toContain('Wed 3 Feb, 10:00 AM');
  expect(links[0].textContent).toContain('No tutor assigned');
  expect(links[1].getAttribute('href')).toBe('/workspace/class-record/1?section=enrolments');
  expect(links[1].textContent).toContain('0 booked');

  fireEvent.click(screen.getByRole('button', { name: 'Show all flagged items' }));
  expect(screen.getAllByRole('link')).toHaveLength(7);
});

it('keeps a completed check usable when the other is loading or fails', () => {
  const retryClasses = jest.fn();
  const retryTutors = jest.fn();
  const check = { rows: [tutorFlag], onRetry: retryTutors };
  const { rerender } = render(<NeedsYou rows={rows} status="ready" onRetry={retryClasses}
    tutorCheck={{ ...check, status: 'loading' }} />);

  expect(screen.getByRole('status').textContent).toContain('Checking sessions for tutor assignments');
  expect(screen.getAllByRole('link')).toHaveLength(5);
  expect(screen.queryByText('No tutor assigned')).toBeNull();

  rerender(<NeedsYou rows={rows} status="ready" onRetry={retryClasses} tutorCheck={{ ...check, status: 'error' }} />);
  expect(screen.getByRole('alert').textContent).toContain('Couldn’t check which sessions need a tutor.');
  expect(screen.getAllByRole('link')).toHaveLength(5);
  fireEvent.click(screen.getByRole('button', { name: 'Check tutor assignments again' }));
  expect(retryTutors).toHaveBeenCalledTimes(1);
  expect(retryClasses).not.toHaveBeenCalled();

  rerender(<NeedsYou rows={rows} status="error" onRetry={retryClasses} tutorCheck={{ ...check, status: 'ready' }} />);
  expect(screen.getAllByRole('link')).toHaveLength(1);
  expect(screen.getByRole('link').getAttribute('href')).toBe('/workspace/class-record/1?section=timetable');
  fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
  expect(retryClasses).toHaveBeenCalledTimes(1);

  rerender(<NeedsYou rows={[]} status="ready" onRetry={retryClasses} tutorCheck={{ ...check, status: 'ready', rows: [] }} />);
  expect(screen.getByRole('status').textContent).toBe('No upcoming classes are below minimum and no sessions need a tutor.');
});
