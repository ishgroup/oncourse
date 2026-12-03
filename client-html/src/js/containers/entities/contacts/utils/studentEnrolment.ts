/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

const isSavedContactId = (id: number | undefined) => Number.isSafeInteger(id) && id > 0;

export const pilotStudentCheckoutLink = (id: number | undefined) => (
  isSavedContactId(id) ? `/checkout?guided=1&studentId=${id}` : undefined
);

export const pilotStudentRecordLink = (id: number | undefined) => (
  isSavedContactId(id) ? `/contact/${id}?filter=@Students` : undefined
);
