/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen } from '@testing-library/react';
import React from 'react';
import { CHECK_PERMISSIONS_REQUEST_FULFILLED } from '../../js/common/actions';
import { AccessState, accessReducer } from '../../js/common/reducers/accessReducer';
import DashboardQuickActions from '../../js/containers/dashboard/components/action-body/components/DashboardQuickActions';

jest.mock('../../js/common/actions', () => ({
  CHECK_PERMISSIONS_REQUEST_FULFILLED: 'CHECK_PERMISSIONS_REQUEST_FULFILLED',
  checkPermissions: payload => ({ type: 'CHECK_PERMISSIONS', payload })
}));
jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return { __esModule: true, default: key => translations[key] };
});

const quickActionAccess = (canCreate: boolean) => [
  { keyCode: 'ENROLMENT_CREATE', hasAccess: canCreate },
  { path: '/a/v1/list/plain?entity=CourseClass', method: 'GET', hasAccess: true },
  { path: '/a/v1/list/entity/courseClass', method: 'POST', hasAccess: canCreate },
  { path: '/a/v1/list/plain?entity=Contact', method: 'GET', hasAccess: true },
  { path: '/a/v1/list/entity/contact', method: 'POST', hasAccess: canCreate }
].reduce<AccessState>((state, payload) => accessReducer(state, {
  type: CHECK_PERMISSIONS_REQUEST_FULFILLED, payload
}), {});

it('opens the native quick actions and student creation for an administrator with access', () => {
  const dispatch = jest.fn();
  render(<DashboardQuickActions dispatch={dispatch} access={quickActionAccess(true)} />);

  expect(screen.getByRole('link', { name: /quick enrol/i }).getAttribute('href')).toBe('/checkout?guided=1');
  expect(screen.getByRole('link', { name: /create a class/i }).getAttribute('href')).toBe('/class/new');
  expect(screen.getByRole('link', { name: /students/i }).getAttribute('href')).toBe('/contact?filter=@Students');
  expect(screen.getByRole('link', { name: /create a student/i }).getAttribute('href')).toBe('/contact/new?student=1');
  expect(screen.getByRole('link', { name: /find a contact/i }).getAttribute('href')).toBe('/contact');
  expect(dispatch).toHaveBeenCalledWith({
    type: 'CHECK_PERMISSIONS', payload: { path: '/a/v1/list/entity/contact', method: 'POST' }
  });
});

it('only shows actions allowed by existing permissions', () => {
  render(<DashboardQuickActions dispatch={jest.fn()} access={quickActionAccess(false)} />);

  expect(screen.getAllByRole('link').map(link => link.getAttribute('href'))).toEqual(['/contact?filter=@Students', '/contact']);
});
