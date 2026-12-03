/**
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 * @jest-environment-options {"url":"https://tafevic.cloud.oncourse.cc/"}
 */

import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import React from 'react';
import { Dashboard } from '../../js/containers/dashboard/Dashboard';

jest.mock('ish-ui', () => ({
  makeAppStyles: () => () => () => ({ classes: {} })
}), { virtual: true });
jest.mock('../../js/common/actions', () => ({}));
jest.mock('../../js/common/components/layout/swipeable-sidebar/actions', () => ({}));
jest.mock('../../js/common/components/layout/swipeable-sidebar/SwipeableSidebar', () => ({ SWIPEABLE_SIDEBAR_WIDTH: 240 }));
jest.mock('../../js/common/components/layout/swipeable-sidebar/utils', () => ({ VARIANTS: { persistent: "persistent" } }));
jest.mock('../../js/common/components/layout/swipeable-sidebar/components/HamburgerMenu', () => () => null);
jest.mock('../../js/common/api/fetch-errors-handlers/InstantFetchErrorHandler', () => () => {});
jest.mock('../../js/common/utils/hooks', () => ({ useAppSelector: select => select({ systemUser: { firstName: "Peter" } }) }));
jest.mock('../../js/constants/Config', () => ({ APP_BAR_HEIGHT: 64 }));
jest.mock('../../js/containers/login/actions', () => ({ getSystemUserData: () => ({ type: "USER" }) }));
jest.mock('../../js/containers/ThemeContext', () => ({
  ThemeContext: jest.requireActual('react').createContext({})
}));
jest.mock('../../js/containers/dashboard/services/DashboardService', () => ({}));
jest.mock('@t', () => {
  const translations = jest.requireActual('../../../translate/translation_AU.json');
  return { __esModule: true, default: key => translations[key] };
});
jest.mock('../../js/containers/dashboard/components/action-body/ActionBody', () => ({ overviewLayout }) => {
  const { useTheme } = jest.requireActual('@mui/material/styles');
  const { palette } = useTheme();
  return <output data-overview={String(overviewLayout)} data-page-color={palette.background.default}>Dashboard data</output>;
});

const renderDashboard = (getDashboardPreferences = jest.fn()) => render(
  <Dashboard
    classes={{}}
    preferences={{}}
    dispatch={() => {}}
    drawerOpened
    getDashboardPreferences={getDashboardPreferences}
    toggleSwipeableDrawer={() => {}}
    checkPermissions={() => {}}
  />
);

beforeEach(() => localStorage.clear());

it('switches the Gippsland homepage layout without reinitialising the dashboard data', async () => {
  const user = userEvent.setup();
  const getDashboardPreferences = jest.fn();
  const { unmount } = renderDashboard(getDashboardPreferences);
  const data = screen.getByText("Dashboard data");
  const current = screen.getByRole("button", { name: "Current" });
  const next = screen.getByRole("button", { name: "New" });

  expect(next.getAttribute("aria-pressed")).toBe("true");
  expect(data.getAttribute("data-overview")).toBe("true");
  expect(data.getAttribute("data-page-color")).toBe('#F7F4EE');

  await user.click(current);
  expect(current.getAttribute("aria-pressed")).toBe("true");
  expect(data.getAttribute("data-overview")).toBe("false");
  expect(data.getAttribute("data-page-color")).not.toBe('#F7F4EE');
  expect(screen.getByText("Dashboard data")).toBe(data);

  await user.click(next);
  expect(next.getAttribute("aria-pressed")).toBe("true");
  expect(data.getAttribute("data-overview")).toBe("true");
  expect(screen.getByText("Dashboard data")).toBe(data);
  expect(getDashboardPreferences).toHaveBeenCalledTimes(1);

  unmount();
  renderDashboard();
  expect(screen.getByRole("button", { name: "New" }).getAttribute("aria-pressed")).toBe("true");

  await user.click(screen.getByRole("button", { name: "Current" }));
  expect(screen.getByText("Dashboard data").getAttribute("data-overview")).toBe("false");
});
