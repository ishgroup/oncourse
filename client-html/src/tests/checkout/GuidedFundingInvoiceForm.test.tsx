/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { act, render, screen, waitFor } from '@testing-library/react';
import React from 'react';
import { Provider } from 'react-redux';
import { createStore, Reducer } from 'redux';
import { change, initialize, reducer } from 'redux-form';
import CheckoutFundingInvoiceForm from '../../js/containers/checkout/components/fundingInvoice/CheckoutFundingInvoiceForm';
import {
  CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM as form
} from '../../js/containers/checkout/components/fundingInvoice/CheckoutFundingInvoiceSummaryList';

jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return { __esModule: true, default: key => translations[key] };
});

jest.mock('../../js/common/components/layout/AppBarContainer', () => ({
  __esModule: true,
  default: ({ children }) => children
}));

jest.mock('../../js/containers/entities/common/utils', () => ({
  formatFundingSourceId: value => value
}));

jest.mock('../../js/common/components/form/formFields/FormField', () => ({
  __esModule: true,
  default: ({ label, name, type }) => type === 'stub' ? null : <input aria-label={label || name} type="text" />
}));

jest.mock('../../js/containers/checkout/components/fundingInvoice/CheckoutFundingInvoiceSummaryList', () => ({
  __esModule: true,
  default: () => <div>Native provider details</div>,
  CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM: 'checkout_funding_invoice_summary_list_form'
}));

const renderFunding = (guided: boolean) => {
  const state = {
    export: { contracts: [{ id: 4, name: 'Demo funding contract' }] },
    location: {},
    form: reducer(undefined, { ...initialize(form, {
      fundingInvoices: [{ active: true, relatedFundingSourceId: 4, trackAmountOwing: true, fundingProviderId: null }]
    }) })
  };
  const fundingState: Reducer<typeof state> = (current = state, action) => {
    const nextForm = reducer(current.form, action);
    return nextForm === current.form ? current : { ...current, form: nextForm };
  };
  const store = createStore(fundingState);
  render(
    <Provider store={store}>
      <CheckoutFundingInvoiceForm activeField="fundingInvoice" titles={{ fundingInvoice: 'Funding invoice' }} guided={guided} />
    </Provider>
  );
  return store;
};

it('explains the separate provider invoice and clears the missing-provider guidance once selected', () => {
  const store = renderFunding(true);

  expect(screen.getByRole('heading', { name: 'Provider invoice' })).toBeInTheDocument();
  expect(screen.getByText(/Review shows the booking payer/)).toBeInTheDocument();
  expect(screen.getByRole('textbox', { name: 'Funding contract' })).toBeInTheDocument();
  expect(screen.getByRole('alert')).toHaveTextContent('Choose a funding provider');
  expect(screen.getByText('Native provider details')).toBeInTheDocument();

  act(() => { store.dispatch({ ...change(form, 'fundingInvoices[0].fundingProviderId', 12) }); });

  expect(screen.queryByRole('alert')).not.toBeInTheDocument();
});

it('lets staff turn off provider invoice tracking without removing the contract selection', async () => {
  const store = renderFunding(true);

  act(() => { store.dispatch({ ...change(form, 'fundingInvoices[0].trackAmountOwing', false) }); });

  expect(screen.getByText('You can continue without tracking an invoice for the funding provider.')).toBeInTheDocument();
  expect(screen.getByRole('textbox', { name: 'Funding contract' })).toBeInTheDocument();
  expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  await waitFor(() => expect(screen.queryByText('Native provider details')).not.toBeInTheDocument());
});

it('keeps the original funding fields in standard checkout without guided copy', () => {
  renderFunding(false);

  expect(screen.getByText('Track the amount owing against funding contract')).toBeInTheDocument();
  expect(screen.queryByRole('heading', { name: 'Provider invoice' })).not.toBeInTheDocument();
  expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  expect(screen.getByText('Native provider details')).toBeInTheDocument();
});
