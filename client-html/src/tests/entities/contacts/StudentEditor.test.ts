/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { isStudentCreationRequest, studentEditorScope } from '../../../js/containers/entities/contacts/utils/studentEditor';

it('limits new Student mode to the dedicated native creation entry', () => {
  expect(isStudentCreationRequest('/contact/new', '?student=1')).toBe(true);
  expect(isStudentCreationRequest('/contact/new', '?student=1&search=42')).toBe(true);
  expect(isStudentCreationRequest('/contact/new', '')).toBe(false);
  expect(isStudentCreationRequest('/contact/new', '?student=true')).toBe(false);
  expect(isStudentCreationRequest('/contact/42', '?student=1')).toBe(false);
  expect(isStudentCreationRequest('/checkout', '?student=1')).toBe(false);
  expect(studentEditorScope(true, undefined, true, true)).toBe('student');
  expect(studentEditorScope(true, { id: 0, student: {} }, true, false)).toBeUndefined();
  expect(studentEditorScope(false, undefined, true, true)).toBeUndefined();
});

it('uses the saved contact role to distinguish the full Student editor from other contact types', () => {
  const student = { id: 42, isCompany: false, student: { id: 7 } };
  expect(studentEditorScope(true, student, false, false)).toBe('student');
  expect(studentEditorScope(true, { ...student, tutor: { id: 12 } }, false, false)).toBe('student');
  expect(studentEditorScope(false, student, false, false)).toBeUndefined();
  expect(studentEditorScope(true, { ...student, isCompany: true }, false, false)).toBeUndefined();
  expect(studentEditorScope(true, { id: 43, tutor: { id: 12 } }, false, false)).toBeUndefined();
  expect(studentEditorScope(true, { id: 44 }, false, false)).toBeUndefined();
  expect(studentEditorScope(true, { ...student, id: 0 }, false, false)).toBeUndefined();
});
