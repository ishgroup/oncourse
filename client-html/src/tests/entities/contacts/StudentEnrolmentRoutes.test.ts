/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  pilotStudentCheckoutLink,
  pilotStudentRecordLink
} from '../../../js/containers/entities/contacts/utils/studentEnrolment';

it('uses the exact saved contact ID in the student booking and record routes', () => {
  expect(pilotStudentCheckoutLink(101)).toBe('/checkout?guided=1&studentId=101');
  expect(pilotStudentRecordLink(101)).toBe('/contact/101?filter=@Students');
});

it.each([undefined, 0, -1, 3.5, NaN, Infinity])('rejects invalid contact ID %s', id => {
  expect(pilotStudentCheckoutLink(id)).toBeUndefined();
  expect(pilotStudentRecordLink(id)).toBeUndefined();
});
