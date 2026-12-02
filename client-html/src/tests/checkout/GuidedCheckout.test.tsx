/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import { GuidedBookingPrompt, GuidedCheckoutHeader } from '../../js/containers/checkout/components/GuidedCheckout';

jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return { __esModule: true, default: key => translations[key] };
});

it('opens the native review only when the booking is ready', () => {
  const onContinue = jest.fn();
  const onSubmit = jest.fn(event => event.preventDefault());
  const view = (continueDisabled: boolean) => (
    <form onSubmit={onSubmit}>
      <GuidedCheckoutHeader stage="booking" funding={false} onContinue={onContinue}
        navigationDisabled={false} continueDisabled={continueDisabled} />
    </form>
  );
  const { rerender } = render(view(true));

  expect(screen.getByText('Booking').closest('li').getAttribute('aria-current')).toBe('step');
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
  render(<GuidedCheckoutHeader stage="review" funding onBack={onBack} onContinue={onContinue}
    navigationDisabled continueDisabled={false} />);

  expect(screen.getByText('Funding Invoice').closest('li').getAttribute('aria-current')).toBe('step');
  fireEvent.click(screen.getByRole('button', { name: 'Back to booking' }));
  fireEvent.click(screen.getByRole('button', { name: 'Continue to payment' }));
  expect(onBack).not.toHaveBeenCalled();
  expect(onContinue).not.toHaveBeenCalled();
});

it('prompts staff to choose a class once a contact has been selected', () => {
  const onFindContact = jest.fn();
  const onFindClass = jest.fn();
  render(<GuidedBookingPrompt hasContact readyToReview={false} disabled={false}
    onFindContact={onFindContact} onFindClass={onFindClass} />);

  expect(screen.getByRole('heading', { name: 'Choose a class or item' })).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Find a class or item' }));
  expect(onFindClass).toHaveBeenCalledTimes(1);
  expect(onFindContact).not.toHaveBeenCalled();
});
