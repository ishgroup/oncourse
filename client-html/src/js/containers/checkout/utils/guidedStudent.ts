/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Invoice } from '@api/model';
import { CheckoutSummary } from '../../../model/checkout';

const isPositiveId = (id?: number) => Number.isSafeInteger(id) && id > 0;

export const parseCheckoutRecordId = (value: string | null) => {
  if (!value || !/^[1-9]\d*$/.test(value)) return undefined;
  const id = Number(value);
  return isPositiveId(id) ? id : undefined;
};

export const studentEnrolmentIds = (studentId: number, invoice?: Pick<Invoice, 'invoiceLines'>) => (
  [...new Set(invoice?.invoiceLines
    ?.filter(line => line.contactId === studentId && isPositiveId(line.enrolment?.id))
    .map(line => line.enrolment.id) ?? [])]
);

export const isFreeStudentBooking = (studentId: number, summary: CheckoutSummary) => {
  const contacts = summary.list ?? [];
  const items = contacts.flatMap(contact => contact.items ?? []).filter(item => item.checked);
  return contacts.some(contact => contact.contact?.id === studentId && contact.items?.some(item => item.checked))
    && items.length > 0
    && items.every(item => item.type === 'course' && item.class?.price === 0 && item.price === 0)
    && summary.finalTotal === 0
    && summary.payNowTotal === 0
    && !summary.voucherItems?.some(item => item.checked)
    && !summary.previousOwing?.invoices?.length
    && !summary.previousCredit?.invoices?.some(invoice => invoice.checked);
};
