/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  isFreeStudentBooking,
  parseCheckoutRecordId,
  studentEnrolmentIds
} from '../../js/containers/checkout/utils/guidedStudent';
import { CheckoutContact, CheckoutItem, CheckoutSummary } from '../../js/model/checkout';

it('accepts only positive safe integer IDs from guided links', () => {
  expect(parseCheckoutRecordId('90')).toBe(90);
  for (const value of [null, '', '0', '-1', '090', '9.1', '9007199254740992', '90 or id is 1']) {
    expect(parseCheckoutRecordId(value)).toBeUndefined();
  }
});

it('only links enrolments confirmed on the originating student’s invoice lines', () => {
  expect(studentEnrolmentIds(90, {
    invoiceLines: [
      { contactId: 90, enrolment: { id: 42, classId: 79 } },
      { contactId: 95, enrolment: { id: 43, classId: 79 } },
      { contactId: 90, enrolment: { id: 0, classId: 79 } },
      { contactId: 90, enrolment: { id: 42, classId: 79 } },
      { contactId: 90, enrolmentId: 300 },
      { contactId: 90, voucher: { code: 'DEMO' } }
    ]
  })).toEqual([42]);
  expect(studentEnrolmentIds(90)).toEqual([]);
});

it('only describes a known free class booking as requiring no payment', () => {
  const contact = { id: 90 } as CheckoutContact;
  const freeClass = { type: 'course', class: { price: 0 }, price: 0, checked: true } as CheckoutItem;
  const summary: CheckoutSummary = {
    list: [{ contact, items: [freeClass] }],
    finalTotal: 0,
    payNowTotal: 0
  };

  expect(isFreeStudentBooking(90, summary)).toBe(true);
  expect(isFreeStudentBooking(95, summary)).toBe(false);
  expect(isFreeStudentBooking(90, { ...summary, finalTotal: 200 })).toBe(false);
  expect(isFreeStudentBooking(90, { ...summary, payNowTotal: 10 })).toBe(false);
  expect(isFreeStudentBooking(90, { ...summary, list: [{ contact, items: [{ ...freeClass, price: 50 }] }] })).toBe(false);
  expect(isFreeStudentBooking(90, { ...summary, voucherItems: [{ checked: true }] })).toBe(false);
});
