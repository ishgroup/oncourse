/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { ThemeProvider, createTheme } from '@mui/material/styles';
import { fireEvent, render, screen, within } from '@testing-library/react';
import React from 'react';
import { MemoryRouter } from 'react-router-dom';
import TabsList from '../../../js/common/components/navigation/TabsList';
import { TAB_LIST_SCROLL_TARGET_ID } from '../../../js/constants/Config';
import { ClassCreationStep } from '../../../js/model/common/ListView';
import { classCreationSections } from '../../../js/containers/entities/courseClasses/components/CourseClassCreationPanel';

jest.mock('ish-ui', () => ({
  makeAppStyles: () => () => () => ({ classes: {} })
}));
jest.mock('../../../js/constants/Config', () => ({
  APP_BAR_HEIGHT: 64,
  TAB_LIST_SCROLL_TARGET_ID: 'TabsListScrollTarget'
}));
jest.mock('../../../js/common/components/news/NewsRender', () => () => null);
jest.mock('../../../js/common/utils/storage', () => ({ LSGetItem: () => null, LSSetItem: () => {} }));
jest.mock('@t', () => ({ __esModule: true, default: key => key }));

const renderSections = (withPresentation: boolean, twoColumn: boolean, editFee = () => {}) => render(
  <ThemeProvider theme={createTheme()}>
    <MemoryRouter initialEntries={['/class/5']}>
      <TabsList
        onParentScroll={() => {}}
        itemProps={{ rootEntity: 'CourseClass', twoColumn }}
        items={[
          {
            type: 'GENERAL',
            label: 'GENERAL',
            component: () => <label>Class code <input defaultValue="01" /></label>
          },
          {
            type: 'BUDGET',
            label: 'BUDGET',
            labelAdornment: <button type="button" onClick={editFee}>Edit class fee</button>,
            component: () => <label>Class fee <input defaultValue="95" /></label>
          }
        ]}
        presentation={withPresentation ? {
          header: <h1>Certificate II in Animal Care</h1>,
          navigationLabel: 'Class record sections',
          detailsLabel: 'Details'
        } : undefined}
      />
    </MemoryRouter>
  </ThemeProvider>
);

it('navigates existing sections without unmounting their editable fields', () => {
  const editFee = jest.fn();
  renderSections(true, true, editFee);
  const scrollContainer = document.getElementById(TAB_LIST_SCROLL_TARGET_ID);
  const scrollTo = jest.fn();
  scrollContainer.scrollTo = scrollTo;

  const originalCode = screen.getByLabelText('Class code');
  fireEvent.change(originalCode, { target: { value: '02' } });

  const navigation = screen.getByRole('navigation', { name: 'Class record sections' });
  const budget = within(navigation).getByRole('button', { name: 'Budget' });
  fireEvent.click(budget);
  expect(scrollTo).toHaveBeenCalledWith(expect.objectContaining({ behavior: 'smooth' }));
  expect(budget.getAttribute('aria-current')).toBe('location');
  expect(screen.getByLabelText('Class code')).toBe(originalCode);
  expect((originalCode as HTMLInputElement).value).toBe('02');
  expect(screen.getByLabelText('Class fee')).toBeTruthy();

  const disclosure = within(navigation).getByText('Budget · Details');
  fireEvent.click(disclosure);
  const compactBudget = disclosure.closest('details');
  fireEvent.click(within(compactBudget).getByRole('button', { name: 'Edit class fee' }));
  expect(editFee).toHaveBeenCalledTimes(1);
});

it('keeps the existing section layout unless presentation is explicitly supplied', () => {
  renderSections(false, false);
  expect(screen.queryByRole('navigation', { name: 'Class record sections' })).toBeNull();
  expect(screen.getByLabelText('Class code')).toBeTruthy();
  expect(screen.getByLabelText('Class fee')).toBeTruthy();
});

it('keeps native creation fields registered and their input nodes intact through all guided and standard views', () => {
  const items = [
    { type: 'GENERAL', label: 'GENERAL', component: () => <label>Class code <input defaultValue="01" /></label> },
    { type: 'BUDGET', label: 'BUDGET', component: () => <label>Fee <input defaultValue="5" /></label> },
    { type: 'TIMETABLE', label: 'TIMETABLE', component: () => <label>Study hours <input defaultValue="1" /></label> }
  ];
  const view = (step?: ClassCreationStep) => (
    <ThemeProvider theme={createTheme()}>
      <MemoryRouter initialEntries={['/class/new']}>
        <TabsList items={items} itemProps={{ rootEntity: 'CourseClass', twoColumn: true }} onParentScroll={() => {}}
          presentation={{ header: <h1>{step || 'Standard form'}</h1>, navigationLabel: 'Class settings', detailsLabel: 'Details', guide: step ? {
            step, sectionTypes: classCreationSections(step, items.map(item => item.type)), onRevealSection: jest.fn()
          } : undefined }} />
      </MemoryRouter>
    </ThemeProvider>
  );
  const { rerender } = render(view('details'));
  const code = screen.getByLabelText('Class code');
  const hours = screen.getByLabelText('Study hours');
  fireEvent.change(code, { target: { value: 'PRIVATE' } });
  expect(code).toBeVisible();
  expect(hours).not.toBeVisible();

  rerender(view('setup'));
  const navigation = screen.getByRole('navigation', { name: 'Class settings' });
  expect(within(navigation).getAllByRole('button')[0]).toHaveTextContent('Timetable');
  expect(within(navigation).getByRole('button', { name: 'Budget' })).toBeInTheDocument();
  expect(hours).toBeVisible();
  fireEvent.change(hours, { target: { value: '6' } });

  rerender(view('review'));
  expect(screen.queryByRole('navigation', { name: 'Class settings' })).not.toBeInTheDocument();
  expect(code).not.toBeVisible();
  expect(hours).not.toBeVisible();

  rerender(view());
  expect(screen.getByLabelText('Class code')).toBe(code);
  expect(screen.getByLabelText('Study hours')).toBe(hours);
  expect(code).toBeVisible();
  expect(code).toHaveValue('PRIVATE');
  expect(hours).toHaveValue('6');
});
