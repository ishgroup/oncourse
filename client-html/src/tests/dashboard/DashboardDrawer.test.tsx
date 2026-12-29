/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render } from '@testing-library/react';
import * as React from 'react';
import TestStore from '../../js/constants/Store';
import Dashboard from '../../js/containers/dashboard/Dashboard';
import { ThemeContext } from '../../js/containers/ThemeContext';
import { TestEntry } from '../TestEntry';

describe("The dashboard's menu", () => {
  it("opens beside the dashboard and closes when another screen replaces it in the window", () => {
    const { unmount } = render(
      <TestEntry>
        {/* Main provides the theme to the dashboard's logo and header */}
        <ThemeContext.Provider value={{ themeName: "default", themeHandler: () => null }}>
          <Dashboard />
        </ThemeContext.Provider>
      </TestEntry>
    );

    expect(TestStore.getState().swipeableDrawer).toEqual(expect.objectContaining({ opened: true, variant: "persistent" }));

    // e.g. a list the onCourse Assistant opened in this window: the menu would cover it
    unmount();

    expect(TestStore.getState().swipeableDrawer).toEqual(expect.objectContaining({ opened: false, variant: "temporary" }));
  });
});
