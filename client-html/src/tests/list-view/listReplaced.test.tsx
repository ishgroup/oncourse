/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { ThemeProvider } from '@mui/material/styles';
import { act, render } from '@testing-library/react';
import { defaultTheme, GlobalStylesProvider } from 'ish-ui';
import * as React from 'react';
import { Provider } from 'react-redux';
import { Route, Routes } from 'react-router-dom';
import { change } from 'redux-form';
import { LIST_EDIT_VIEW_FORM_NAME } from '../../js/common/components/list-view/constants';
import { navigate } from '../../js/constants/Navigation';
import TestStore from '../../js/constants/Store';
import CourseClasses from '../../js/containers/entities/courseClasses/CourseClasses';
import Courses from '../../js/containers/entities/courses/Courses';
import Main from '../../js/containers/Main';
import { ThemeContext } from '../../js/containers/ThemeContext';
import RootComponent from '../../js/RootComponent';
import { mockedAPI } from '../TestEntry';

// two whole list screens are rendered, which takes longer than the default 5 s on a busy CI machine
jest.setTimeout(30000);

// jsdom has no user timing, which the list view measures itself with
["mark", "measure", "clearMarks", "clearMeasures"].forEach(name => {
  window.performance[name] = window.performance[name] || jest.fn();
});
window.performance.getEntriesByName = window.performance.getEntriesByName || (() => []);

// the store itself, not TestEntry's copy of its state, which is a new object each time it is read
const App = ({ children }) => (
  <Provider store={TestStore as any}>
    <RootComponent>
      <ThemeProvider theme={defaultTheme}>
        <ThemeContext.Provider value={{ themeName: "default", themeHandler: () => null }}>
          <GlobalStylesProvider>{children}</GlobalStylesProvider>
        </ThemeContext.Provider>
      </ThemeProvider>
    </RootComponent>
  </Provider>
);

const list = () => TestStore.getState().list;

const groupTitles = () => list().filterGroups.map(group => group.title);

const requestedFilters = (entity: string): string[] => mockedAPI.api.history.post
  .filter(request => request.url === "/v1/list" && request.params?.entity === entity)
  .map(request => JSON.parse(request.data).filter);

const settle = () => act(async () => {
  await new Promise(resolve => { setTimeout(resolve, 300); });
});

const goTo = async (to: string) => {
  await act(async () => {
    await navigate(to);
  });
  await settle();
};

const renderLists = async (url: string) => {
  window.history.replaceState(null, "", url);
  render(
    <App>
      <Routes>
        <Route path="/course/:id?/*" element={<Courses />} />
        <Route path="/class/:id?/*" element={<CourseClasses />} />
      </Routes>
    </App>
  );
  await settle();
};

describe("A list that replaces another one in the same window", () => {
  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  it("starts with its own filters and records, also after a record of the previous list", async () => {
    await renderLists("/course");
    expect(groupTitles()).toEqual(["TYPE", "CORE FILTER"]);
    expect(list().records.entity).toBe("Course");

    await goTo("/course/1");
    expect(list().editRecord.id).toBe(1);

    await goTo("/class");

    // the filter groups of the courses were kept before the classes' ones, and their filters were sent for the classes
    expect(groupTitles()).toEqual(["TYPE", "CORE FILTER"]);
    expect(list().filterGroups[1].filters.map(filter => filter.name)).toContain("Current classes");
    requestedFilters("CourseClass").forEach(filter => {
      expect(filter).not.toContain("currentlyOffered");
      expect(filter).not.toContain("isTraineeship");
    });
    expect(requestedFilters("CourseClass")).not.toHaveLength(0);
    expect(new URLSearchParams(window.location.search).get("filter")).not.toContain("@Enabled");
    expect(list().records.entity).toBe("CourseClass");
    expect(list().editRecord).toBeNull();
    // the edit view form of the course is gone too
    expect(TestStore.getState().form[LIST_EDIT_VIEW_FORM_NAME]?.values).toBeUndefined();
  });

  it("isn't filled by responses the previous list still waited for", async () => {
    let answerCourses: () => void;
    const answer = (entity: string) => [200, {
      entity,
      columns: [],
      rows: [{ id: "1", values: [] }],
      sort: [],
      offset: 0,
      pageSize: 50,
      search: null,
      filteredCount: 1,
      layout: "Two column",
      filterColumnWidth: 250,
      tagsOrder: []
    }];
    mockedAPI.api.onPost("/v1/list").reply(({ params }) => (params.entity === "Course"
      ? new Promise(resolve => { answerCourses = () => resolve(answer("Course")); })
      : answer(params.entity)));

    await renderLists("/course");
    await goTo("/class");
    expect(list().records.entity).toBe("CourseClass");

    answerCourses();
    await settle();

    expect(list().records.entity).toBe("CourseClass");
    // the course request still ends the loading progress
    expect(TestStore.getState().fetch.pending).toBe(false);
  });
});

describe("The warning about unsaved changes when the window is closed", () => {
  const environment = process.env.NODE_ENV;

  afterEach(() => {
    (process.env as any).NODE_ENV = environment;
  });

  const closeWindow = () => {
    const event = new Event("beforeunload", { cancelable: true });
    (process.env as any).NODE_ENV = "production";
    window.dispatchEvent(event);
    (process.env as any).NODE_ENV = environment;
    return event.defaultPrevented;
  };

  it("goes once the changes are saved or discarded", async () => {
    render(
      <Provider store={TestStore as any}>
        <RootComponent><Main /></RootComponent>
      </Provider>
    );
    await settle();
    expect(closeWindow()).toBe(false);

    act(() => { TestStore.dispatch(change("SomeForm", "name", "changed") as any); });
    expect(closeWindow()).toBe(true);

    act(() => { TestStore.dispatch(change("SomeForm", "name", "") as any); });
    expect(closeWindow()).toBe(false);
  });
});
