/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import { GuidedBookingContext, GuidedBookingPrompt, GuidedCheckoutHeader } from '../../js/containers/checkout/components/GuidedCheckout';

jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return { __esModule: true, default: key => translations[key] };
});

it('opens the native review only when the booking is ready', () => {
  const onContinue = jest.fn();
  const onSubmit = jest.fn(event => event.preventDefault());
  const view = (continueDisabled: boolean) => (
    <form onSubmit={onSubmit}>
      <GuidedCheckoutHeader stage="class" funding={false} hasItem={false} hasContact={false} onContinue={onContinue}
        navigationDisabled={false} continueDisabled={continueDisabled} />
    </form>
  );
  const { rerender } = render(view(true));

  expect(screen.getByText('Class').closest('li').getAttribute('aria-current')).toBe('step');
  fireEvent.click(screen.getByRole('button', { name: 'Review booking' }));
  expect(onContinue).not.toHaveBeenCalled();

  rerender(view(false));
  fireEvent.click(screen.getByRole('button', { name: 'Review booking' }));
  expect(onContinue).toHaveBeenCalledTimes(1);
  expect(onSubmit).not.toHaveBeenCalled();
});

it('pauses navigation while checkout is busy and keeps the funding step identifiable', () => {
  const onContinue = jest.fn();
  const onBack = jest.fn();
  render(<GuidedCheckoutHeader stage="review" funding hasItem hasContact onBack={onBack} onContinue={onContinue}
    navigationDisabled continueDisabled={false} />);

  expect(screen.getByText('Funding Invoice').closest('li').getAttribute('aria-current')).toBe('step');
  fireEvent.click(screen.getByRole('button', { name: 'Back to booking' }));
  fireEvent.click(screen.getByRole('button', { name: 'Continue to payment' }));
  expect(onBack).not.toHaveBeenCalled();
  expect(onContinue).not.toHaveBeenCalled();
});

it('starts with class selection and offers a learner-first shortcut', () => {
  const onFindContact = jest.fn();
  const onFindClass = jest.fn();
  render(<GuidedBookingPrompt hasContact={false} hasItem={false} hasClass={false} loading={false} readyToReview={false} disabled={false}
    onFindContact={onFindContact} onFindClass={onFindClass} />);

  expect(screen.getByRole('heading', { name: 'Choose a class or item' })).toBeTruthy();
  const [findClass, learnerFirst] = screen.getAllByRole('button');
  expect(findClass).toHaveTextContent('Find a class or item');
  expect(learnerFirst).toHaveTextContent('Start with a learner');
  fireEvent.click(findClass);
  expect(onFindClass).toHaveBeenCalledTimes(1);
  fireEvent.click(learnerFirst);
  expect(onFindContact).toHaveBeenCalledTimes(1);
});

it('prompts for a learner after a class is ready and keeps the chosen class and payer readable', () => {
  const onFindContact = jest.fn();
  const onFindClass = jest.fn();
  render(
    <>
      <GuidedBookingContext items={['ACM-15 Animal care']} contacts={['Sam Nguyen']} payer="Demo Training Pty Ltd" />
      <GuidedBookingPrompt hasContact={false} hasItem hasClass loading={false} readyToReview={false} disabled={false}
        onFindContact={onFindContact} onFindClass={onFindClass} />
    </>
  );
  expect(screen.getByText('ACM-15 Animal care')).toBeTruthy();
  expect(screen.getByText('Sam Nguyen')).toBeTruthy();
  expect(screen.getByText('Demo Training Pty Ltd')).toBeTruthy();
  expect(screen.getByRole('heading', { name: 'Who’s attending?' })).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Find a learner' }));
  expect(onFindContact).toHaveBeenCalledTimes(1);
  expect(onFindClass).not.toHaveBeenCalled();
});

it('shows the learner-first step without marking an unselected class complete', () => {
  render(<GuidedCheckoutHeader stage="people" funding={false} hasItem={false} hasContact={false}
    navigationDisabled={false} continueDisabled />);

  expect(screen.getByText('Learner & payer').closest('li').getAttribute('aria-current')).toBe('step');
  expect(screen.getByText('Class').closest('li')).toHaveTextContent('1');
});

it('uses contact language for a product or voucher with no class', () => {
  render(<GuidedBookingPrompt hasContact={false} hasItem hasClass={false} loading={false}
    readyToReview={false} disabled={false} onFindContact={jest.fn()} onFindClass={jest.fn()} />);

  expect(screen.getByRole('button', { name: 'Find a contact' })).toBeTruthy();
});
