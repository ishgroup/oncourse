/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import CourseClassCreationPanel from '../../../js/containers/entities/courseClasses/components/CourseClassCreationPanel';
import { classCodeErrorKey } from '../../../js/containers/entities/courseClasses/utils/classCreationValidation';
import { CourseClassExtended } from '../../../js/model/entities/CourseClass';

jest.mock('@t', () => {
  const translations = jest.requireActual('../../../../translate/translation_AU.json');
  return { __esModule: true, default: key => translations[key] };
});

it('reviews the actual draft, shows enrolment and web visibility separately, and sends native validation errors back to setup', () => {
  const onStepChange = jest.fn();
  const onUseStandardForm = jest.fn();
  const values = {
    courseName: 'Animal care', courseCode: 'ACM20121', code: 'PRIVATE', type: 'Distant Learning',
    isActive: false, isShownOnWeb: false, startDateTime: '2026-12-12T22:00:00.000Z', sessions: []
  } as CourseClassExtended;
  render(<CourseClassCreationPanel guide={{ step: 'review', showDetailsErrors: false, onStepChange, onUseStandardForm }}
    values={values} invalid syncErrors={{ expectedHours: 'Required' }} />);

  expect(screen.getByRole('heading', { name: 'Review and save' })).toHaveFocus();
  expect(screen.getByText('ACM20121-PRIVATE')).toBeInTheDocument();
  expect(screen.getByText('Enrolment disabled')).toBeInTheDocument();
  expect(screen.getByText('Not visible')).toBeInTheDocument();
  expect(screen.getByText('Self-paced')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: 'Check class settings' }));
  expect(onStepChange).toHaveBeenCalledWith('setup');
  fireEvent.click(screen.getByRole('button', { name: 'Use standard class form' }));
  expect(onUseStandardForm).toHaveBeenCalledTimes(1);
});

it('shows the exact class-code error on Details and the server field error on Review', () => {
  const values = { courseId: 3, courseName: 'Animal care', courseCode: 'ACM20121', code: 'PILOT-CREATE' } as CourseClassExtended;
  const onStepChange = jest.fn();
  const guide = { showDetailsErrors: true, onStepChange, onUseStandardForm: jest.fn() };
  const view = render(<CourseClassCreationPanel guide={{ ...guide, step: 'details' }} values={values} invalid />);

  expect(screen.getByRole('alert')).toHaveTextContent('Class code must start and end with letters or numbers and may contain full stops.');

  const message = 'The class code must be unique within the course.';
  view.rerender(<CourseClassCreationPanel guide={{ ...guide, step: 'review', submitErrors: { code: message } }}
    values={{ ...values, code: 'PILOT.CREATE' }} invalid={false} />);
  expect(screen.getByRole('alert')).toHaveTextContent(message);
  fireEvent.click(screen.getByRole('button', { name: 'Check class settings' }));
  expect(onStepChange).toHaveBeenCalledWith('details');
});

it('accepts the native dot-separated class code and rejects invalid codes or excessive length', () => {
  expect(classCodeErrorKey('PILOT.CREATE')).toBeUndefined();
  expect(classCodeErrorKey('PILOT_1.CODE2')).toBeUndefined();
  expect(classCodeErrorKey('A'.repeat(50))).toBeUndefined();
  expect(classCodeErrorKey('PILOT-CREATE')).toBe('class_creation_code_format');
  expect(classCodeErrorKey('PILOT..CREATE')).toBe('class_creation_code_format');
  expect(classCodeErrorKey('PILOT.CREATE.')).toBe('class_creation_code_format');
  expect(classCodeErrorKey('PILOT.CREATE\n')).toBe('class_creation_code_format');
  expect(classCodeErrorKey('ÉTUDE')).toBe('class_creation_code_format');
  expect(classCodeErrorKey('A'.repeat(51))).toBe('class_creation_code_length');
  expect(classCodeErrorKey(undefined)).toBe('class_creation_code_required');
});
