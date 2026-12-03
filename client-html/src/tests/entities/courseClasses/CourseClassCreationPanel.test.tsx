/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import CourseClassCreationPanel from '../../../js/containers/entities/courseClasses/components/CourseClassCreationPanel';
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
