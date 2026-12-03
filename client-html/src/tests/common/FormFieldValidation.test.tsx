/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import { Provider, useSelector } from 'react-redux';
import { applyMiddleware, combineReducers, createStore } from 'redux';
import { actionTypes, getFormSyncErrors, getFormValues, reducer, reduxForm } from 'redux-form';
import FormField from '../../js/common/components/form/formFields/FormField';
import { requiredFieldProps } from '../../js/common/components/form/formFields/requiredFieldProps';

jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return {
    __esModule: true,
    default: (key, values = []) => values.reduce((text, value) => text.replace(/{{.+}}/, String(value)), translations[key])
  };
});
jest.mock('ish-ui', () => ({
  stubFunction: () => {},
  EditInPlaceField: ({ input, label }) => <input {...input} aria-label={label} />
}));
jest.mock('../../js/common/components/form/formFields/EditInPlaceQuerySelect', () => () => null);
jest.mock('../../js/common/components/form/formFields/EditInPlaceRemoteDataSearchSelect', () => () => null);
jest.mock('../../js/common/api/fetch-errors-handlers/InstantFetchErrorHandler', () => () => {});

const FORM = 'nativeRequiredContactFields';

const Fields = reduxForm({ form: FORM })(() => {
  const values = useSelector(getFormValues(FORM));
  return (
    <>
      <FormField name="firstName" type="text" debounced={false} {...requiredFieldProps('First name')} />
      <FormField name="lastName" type="text" debounced={false} {...requiredFieldProps('Last name')} />
      <output>{Object.values(values || {}).join(' ')}</output>
    </>
  );
});

it('edits both required profile names without re-registering their native Redux form fields', () => {
  const registrations: string[] = [];
  const store = createStore(combineReducers({
    form: reducer,
    location: (state = {}) => state,
    fieldProcessing: (state = {}) => state
  }), applyMiddleware(() => next => action => {
    if (action.type === actionTypes.REGISTER_FIELD || action.type === actionTypes.UNREGISTER_FIELD) {
      registrations.push(action.type);
    }
    return next(action);
  }));
  render(<Provider store={store}><Fields /></Provider>);

  expect(getFormSyncErrors(FORM)(store.getState())).toEqual({
    firstName: 'Complete First name before saving.',
    lastName: 'Complete Last name before saving.'
  });
  const mountedRegistrations = registrations.length;
  expect(mountedRegistrations).toBeGreaterThan(0);

  fireEvent.change(screen.getByRole('textbox', { name: /First name/ }), { target: { value: 'Taylor' } });
  fireEvent.change(screen.getByRole('textbox', { name: /Last name/ }), { target: { value: 'Demo Student' } });

  expect(getFormValues(FORM)(store.getState())).toEqual({ firstName: 'Taylor', lastName: 'Demo Student' });
  expect(getFormSyncErrors(FORM)(store.getState())).toEqual({});
  expect(registrations).toHaveLength(mountedRegistrations);
});
