/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { act, render } from '@testing-library/react';
import { createMemoryHistory } from 'history';
import React from 'react';
import { Route, Router } from 'react-router-dom';
import UrlSync from '../../js/containers/timetable/components/calendar/components/UrlSync';
import { TimetableContext } from '../../js/containers/timetable/Timetable';
import { CalendarMode } from '../../js/model/timetable';

let mockGippsland = true;
let mockHistory: ReturnType<typeof createMemoryHistory>;

jest.mock('../../js/containers/dashboard/pilot', () => ({
  isGippslandPilot: () => mockGippsland
}));

jest.mock('../../js/containers/timetable/Timetable', () => ({
  TimetableContext: jest.requireActual('react').createContext({})
}));

jest.mock('../../js/common/utils/common', () => ({
  updateHistory: (params, url) => mockHistory.push({ pathname: url, search: params.toString() })
}));

const record = '/workspace/class-record/42?section=timetable';
const timetable = '/timetable?selectedDate=28-Jan-2027&search=courseClass.id+is+42';
const view = (calendarMode: CalendarMode, targetDay = '28-Jan-2027') => (
  <Router history={mockHistory}>
    <Route path="/timetable">
      <TimetableContext.Provider value={{
        calendarMode, targetDay, calendarGrouping: 'No grouping', tagsState: 'Tag names',
        selectedMonth: new Date(2027, 0, 1), selectedWeekDays: [], selectedDayPeriods: []
      }}>
        <UrlSync />
      </TimetableContext.Provider>
    </Route>
  </Router>
);
const query = () => new URLSearchParams(mockHistory.location.search);

beforeEach(() => {
  mockGippsland = true;
  mockHistory = createMemoryHistory({ initialEntries: [record, timetable], initialIndex: 1 });
});

it('keeps one Back step when adding the saved mode to a Gippsland class timetable', () => {
  render(view('Gap(Hours)'));

  expect(mockHistory.action).toBe('REPLACE');
  expect(mockHistory.index).toBe(1);
  expect(query().get('calendarMode')).toBe('Gap(Hours)');
  expect(query().get('selectedDate')).toBe('28-Jan-2027');
  expect(query().get('search')).toBe('courseClass.id is 42');

  act(() => mockHistory.goBack());
  expect(mockHistory.location.pathname + mockHistory.location.search).toBe(record);
});

it('still adds history entries for later timetable changes', () => {
  const { rerender } = render(view('Compact'));

  rerender(view('Gap(Days)'));
  expect(mockHistory.action).toBe('PUSH');
  expect(mockHistory.index).toBe(2);
  expect(query().get('calendarMode')).toBe('Gap(Days)');

  rerender(view('Gap(Days)', '29-Jan-2027'));
  expect(mockHistory.index).toBe(3);
  expect(query().get('selectedDate')).toBe('29-Jan-2027');
  expect(query().get('search')).toBe('courseClass.id is 42');
});

it('keeps normal URL history on other hosts', () => {
  mockGippsland = false;
  render(view('Compact'));

  expect(mockHistory.action).toBe('PUSH');
  expect(mockHistory.index).toBe(2);
});
