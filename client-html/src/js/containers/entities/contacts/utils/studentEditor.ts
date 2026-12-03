/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Contact } from '@api/model';
import { PilotEditor } from '../../../../model/common/ListView';

export const isStudentCreationRequest = (pathname: string, search: string) => (
  pathname === '/contact/new' && new URLSearchParams(search).get('student') === '1'
);

export const studentEditorScope = (
  pilot: boolean,
  initialValues: Contact | undefined,
  creatingNew: boolean,
  studentCreationRequested: boolean
): PilotEditor | undefined => {
  if (!pilot) return undefined;
  if (creatingNew) return studentCreationRequested ? 'student' : undefined;
  const persistedStudent = Number.isSafeInteger(initialValues?.id) && initialValues.id > 0
    && initialValues.isCompany !== true && Boolean(initialValues.student);
  return persistedStudent ? 'student' : undefined;
};
