/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import '@testing-library/jest-dom';
import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import { MemoryRouter } from 'react-router-dom';
import {
  GuidedBookingContext, GuidedBookingPrompt, GuidedCheckoutHeader, GuidedCheckoutLayout, GuidedCheckoutStage,
  GuidedStudentBookingNotice, GuidedStudentSuccess
} from '../../js/containers/checkout/components/GuidedCheckout';
import PrefilledClassBooking from '../../js/containers/checkout/components/PrefilledClassBooking';
import { CheckoutContact, CheckoutCourseClass } from '../../js/model/checkout';

jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return { __esModule: true, default: (key, [value] = []) => translations[key]?.replace(/{{.+}}/, value) };
});

it('opens the native review only when the booking is ready', () => {
  const onContinue = jest.fn();
  const onSubmit = jest.fn(event => event.preventDefault());
  const view = (continueDisabled: boolean) => (
    <form onSubmit={onSubmit}>
      <GuidedCheckoutHeader stage="class" hasItem={false} hasContact={false} onContinue={onContinue}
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
  render(<GuidedCheckoutHeader stage="funding" fundingAvailable hasItem hasContact onBack={onBack} onContinue={onContinue}
    navigationDisabled continueDisabled={false} />);

  expect(screen.getByText('Funding').closest('li').getAttribute('aria-current')).toBe('step');
  fireEvent.click(screen.getByRole('button', { name: 'Back to review' }));
  fireEvent.click(screen.getByRole('button', { name: 'Continue to payment' }));
  expect(onBack).not.toHaveBeenCalled();
  expect(onContinue).not.toHaveBeenCalled();
});

it('offers the Funding step from Review and keeps the native payment action subject to validation', () => {
  const onContinue = jest.fn();
  const onBack = jest.fn();
  const header = (stage: GuidedCheckoutStage, continueDisabled = false) => (
    <GuidedCheckoutHeader stage={stage} fundingAvailable hasItem hasContact onBack={onBack} onContinue={onContinue}
      navigationDisabled={false} continueDisabled={continueDisabled} />
  );
  const { rerender } = render(header('review'));

  expect(screen.getByText('Review').closest('li').getAttribute('aria-current')).toBe('step');
  expect(screen.getByText('Funding').closest('li').getAttribute('aria-current')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Review funding invoice' }));
  expect(onContinue).toHaveBeenCalledTimes(1);
  expect(screen.queryByRole('button', { name: 'Continue to payment' })).toBeNull();

  rerender(header('funding', true));
  expect(screen.getByText('Review').closest('li').getAttribute('aria-current')).toBeNull();
  expect(screen.getByText('Funding').closest('li').getAttribute('aria-current')).toBe('step');
  fireEvent.click(screen.getByRole('button', { name: 'Continue to payment' }));
  expect(onContinue).toHaveBeenCalledTimes(1);
  fireEvent.click(screen.getByRole('button', { name: 'Back to review' }));
  expect(onBack).toHaveBeenCalledTimes(1);

  rerender(header('funding'));
  fireEvent.click(screen.getByRole('button', { name: 'Continue to payment' }));
  expect(onContinue).toHaveBeenCalledTimes(2);
});

it('offers Home and blocks it while a payment is processing', () => {
  const onHome = jest.fn(event => event.preventDefault());
  const header = (homeDisabled: boolean) => (
    <MemoryRouter initialEntries={['/checkout?guided=1']}>
      <GuidedCheckoutHeader stage="payment" hasItem hasContact onHome={onHome}
        homeDisabled={homeDisabled} navigationDisabled continueDisabled />
    </MemoryRouter>
  );
  const { rerender } = render(header(true));
  const home = screen.getByRole('link', { name: 'Home' });
  expect(screen.getByText('Payment').closest('li').getAttribute('aria-current')).toBe('step');
  expect(screen.getByText('Review').closest('li').getAttribute('aria-current')).toBeNull();
  expect(home).toHaveAttribute('href', '/');
  expect(home).toHaveAttribute('aria-disabled', 'true');
  fireEvent.click(home);
  expect(onHome).not.toHaveBeenCalled();

  rerender(header(false));
  fireEvent.click(home);
  expect(onHome).toHaveBeenCalledTimes(1);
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
  render(<GuidedCheckoutHeader stage="people" hasItem={false} hasContact={false}
    navigationDisabled={false} continueDisabled />);

  expect(screen.getByText('Learner & payer').closest('li').getAttribute('aria-current')).toBe('step');
  expect(screen.getByText('Class').closest('li')).toHaveTextContent('1');
});

it('shows the supplied student first and retains the native Continue callback for a free booking', () => {
  const onContinue = jest.fn();
  render(<GuidedCheckoutHeader stage="review" hasItem hasContact studentFirst noPaymentRequired
    onContinue={onContinue} navigationDisabled={false} continueDisabled={false} />);

  expect(screen.getAllByRole('listitem')[0].textContent).toBe('Learner & payer');
  expect(screen.getByText('Review').closest('li').getAttribute('aria-current')).toBe('step');
  fireEvent.click(screen.getByRole('button', { name: 'Continue with no payment' }));
  expect(onContinue).toHaveBeenCalledTimes(1);
});

it('shows loading, a safe fallback and only the actual success links', () => {
  const studentHref = '/contact/90?filter=@Students';
  const notice = (status: 'loading' | 'unavailable') => (
    <MemoryRouter><GuidedStudentBookingNotice studentHref={studentHref} status={status} onBack={jest.fn()} /></MemoryRouter>
  );
  const { rerender } = render(notice('loading'));
  expect(screen.getByRole('status').textContent).toBe('Loading student…');

  rerender(notice('unavailable'));
  expect(screen.getByRole('alert')).toBeTruthy();
  expect(screen.getByRole('link', { name: 'Start new checkout' }).getAttribute('href')).toBe('/checkout?guided=1');

  rerender(<MemoryRouter><GuidedStudentSuccess studentHref={studentHref} enrolmentIds={[]} /></MemoryRouter>);
  expect(screen.queryByRole('link', { name: 'Open enrolment' })).toBeNull();

  rerender(<MemoryRouter><GuidedStudentSuccess studentHref={studentHref} enrolmentIds={[42]} /></MemoryRouter>);
  expect(screen.getByRole('link', { name: 'Back to student record' }).getAttribute('href')).toBe(studentHref);
  expect(screen.getByRole('link', { name: 'Open enrolment' }).getAttribute('href')).toBe('/enrolment/42');
});

it('uses contact language for a product or voucher with no class', () => {
  render(<GuidedBookingPrompt hasContact={false} hasItem hasClass={false} loading={false}
    readyToReview={false} disabled={false} onFindContact={jest.fn()} onFindClass={jest.fn()} />);

  expect(screen.getByRole('button', { name: 'Find a contact' })).toBeTruthy();
});

it('puts learner search and results together with the prefilled class and native review action', () => {
  const classRecord = {
    id: 42, courseName: 'Animal Care', courseCode: 'ACM20121', code: 'DEMO15',
    site: 'Gippsland', startDateTime: '2026-12-15T00:00:00Z', siteTimezone: 'Australia/Melbourne'
  } as CheckoutCourseClass;
  const contact = { id: 8, firstName: 'Sam', lastName: 'Nguyen' } as CheckoutContact;
  const onReview = jest.fn();
  const onEditContact = jest.fn();
  const onRemoveContact = jest.fn();
  const onEditCart = jest.fn();
  const onUseStandardCheckout = jest.fn();
  const view = (canReview: boolean, contacts: CheckoutContact[] = [], readOnlyContactId?: number) => (
    <PrefilledClassBooking classWorkspace="/workspace/class/42" classRecord={classRecord} contacts={contacts} otherItems={[]}
      readOnlyContactId={readOnlyContactId} loading={false} search={<input aria-label="Find a learner" />}
      results={<button type="button">Search result</button>} canReview={canReview} canEditCart onEditContact={onEditContact}
      onRemoveContact={onRemoveContact} onEditCart={onEditCart} onReview={onReview} onUseStandardCheckout={onUseStandardCheckout} />
  );
  const { rerender } = render(view(false));
  const search = screen.getByRole('region', { name: 'Find a learner' });
  expect(search).toContainElement(screen.getByRole('textbox', { name: 'Find a learner' }));
  expect(search).toContainElement(screen.getByRole('button', { name: 'Search result' }));
  expect(screen.getByText('ACM20121-DEMO15')).toBeInTheDocument();
  expect(screen.getByRole('heading', { name: 'Class and items' })).toBeInTheDocument();
  expect(screen.getByRole('complementary', { name: 'Review' })).toContainElement(screen.getByRole('button', { name: 'Review booking' }));
  expect(screen.getByText('Gippsland')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Back to class' })).toHaveAttribute('href', '/workspace/class/42');
  expect(screen.getByRole('button', { name: 'Review booking' })).toBeDisabled();

  rerender(view(true, [contact]));
  fireEvent.click(screen.getByRole('button', { name: 'Sam Nguyen' }));
  fireEvent.click(screen.getByRole('button', { name: 'Remove Sam Nguyen' }));
  fireEvent.click(screen.getByRole('button', { name: 'Edit cart items' }));
  fireEvent.click(screen.getByRole('button', { name: 'Use standard checkout' }));
  fireEvent.click(screen.getByRole('button', { name: 'Review booking' }));
  expect(onEditContact).toHaveBeenCalledWith(contact);
  expect(onRemoveContact).toHaveBeenCalledWith(contact, 0);
  expect(onEditCart).toHaveBeenCalledTimes(1);
  expect(onUseStandardCheckout).toHaveBeenCalledTimes(1);
  expect(onReview).toHaveBeenCalledTimes(1);

  rerender(view(true, [contact], contact.id));
  expect(screen.queryByRole('button', { name: 'Remove Sam Nguyen' })).not.toBeInTheDocument();
});

it('removes the guided header and layout without remounting the existing checkout', () => {
  const NativeCheckout = () => {
    const [learner, setLearner] = React.useState('');
    return <input aria-label="Learner" value={learner} onChange={event => setLearner(event.target.value)} />;
  };
  const view = (guided: boolean) => (
    <GuidedCheckoutLayout workspaceClass="guided-workspace" bodyClass="guided-body" header={guided && <header>Guided checkout</header>}>
      <NativeCheckout />
    </GuidedCheckoutLayout>
  );
  const { rerender } = render(view(true));
  const learner = screen.getByRole('textbox', { name: 'Learner' });
  fireEvent.change(learner, { target: { value: 'Sam Nguyen' } });
  expect(screen.getByText('Guided checkout')).toBeInTheDocument();

  rerender(view(false));

  expect(screen.queryByText('Guided checkout')).not.toBeInTheDocument();
  expect(screen.getByRole('textbox', { name: 'Learner' })).toBe(learner);
  expect(learner).toHaveValue('Sam Nguyen');
  expect(learner.closest('.guided-body')).toBeNull();
});
