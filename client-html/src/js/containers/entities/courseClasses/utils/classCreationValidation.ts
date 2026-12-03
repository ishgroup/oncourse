/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

// Mirrors CourseClassApiService.validateModelBeforeSave and Java's default ASCII word characters.
const classCodePattern = /^\w+(\.\w+)*$/;

export const classCodeErrorKey = (code?: string) => {
  if (code == null || code === '') return 'class_creation_code_required';
  if (code.match(classCodePattern)?.[0] !== code) return 'class_creation_code_format';
  if (code.length > 50) return 'class_creation_code_length';
  return undefined;
};
