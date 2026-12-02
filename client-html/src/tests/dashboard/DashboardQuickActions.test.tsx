/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen } from '@testing-library/react';
import React from 'react';
import DashboardQuickActions from '../../js/containers/dashboard/components/action-body/components/DashboardQuickActions';

jest.mock('../../js/common/actions', () => ({
  checkPermissions: payload => ({ type: 'CHECK_PERMISSIONS', payload })
}));
jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return { __esModule: true, default: key => translations[key] };
});

it('opens the three existing workflows for an administrator with access', () => {
  const dispatch = jest.fn();
  render(<DashboardQuickActions
    dispatch={dispatch}
    access={{
      ENROLMENT_CREATE: true,
      '/a/v1/list/plain?entity=CourseClass': { GET: true },
      '/a/v1/list/entity/courseClass': { POST: true },
      '/a/v1/list/plain?entity=Contact': { GET: true }
    }}
  />);

  expect(screen.getByRole('link', { name: /quick enrol/i }).getAttribute('href')).toBe('/checkout?guided=1');
  expect(screen.getByRole('link', { name: /create a class/i }).getAttribute('href')).toBe('/class/new');
  expect(screen.getByRole('link', { name: /find a contact/i }).getAttribute('href')).toBe('/contact');
});

it('only shows actions allowed by existing permissions', () => {
  render(<DashboardQuickActions
    dispatch={jest.fn()}
    access={{
      ENROLMENT_CREATE: false,
      '/a/v1/list/plain?entity=CourseClass': { GET: true },
      '/a/v1/list/entity/courseClass': { POST: false },
      '/a/v1/list/plain?entity=Contact': { GET: true }
    }}
  />);

  expect(screen.getAllByRole('link').map(link => link.getAttribute('href'))).toEqual(['/contact']);
});
