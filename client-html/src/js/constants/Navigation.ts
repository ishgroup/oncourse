/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

/**
 * Navigation outside React components (epics, services, utils).
 * Components should use react-router hooks (useNavigate, useLocation) instead.
 * */

import { createMemoryRouter, Location, NavigateOptions, To } from 'react-router-dom';

export type AppRouter = ReturnType<typeof createMemoryRouter>;

let appRouter: AppRouter;

// Fallback used until RootComponent registers the app router (e.g. in epic tests)
const getRouter = (): AppRouter => {
  if (!appRouter) {
    appRouter = createMemoryRouter([{ path: '*' }]);
  }
  return appRouter;
};

export const setAppRouter = (router: AppRouter) => {
  appRouter = router;
};

export const navigate = (to: To, options?: NavigateOptions) => getRouter().navigate(to, options);

export const getLocation = (): Location => getRouter().state.location;

// Calls back on every change of the router state, e.g. a location shown (state.location, state.historyAction);
// returns the function that unsubscribes
export const subscribeToRouter = (listener: Parameters<AppRouter['subscribe']>[0]) => getRouter().subscribe(listener);

// A navigation a blocker (RouteChangeConfirm) holds until the user chooses to leave or stay
export const isNavigationBlocked = (): boolean => Array.from(getRouter().state.blockers.values())
  .some(blocker => blocker.state === 'blocked');

// Forms with unsaved changes on a screen that guards leaving it (RouteChangeConfirm). The guard asks only when the path
// changes, so whoever opens another query of the same path, e.g. a link of the onCourse Assistant, asks itself
const unsavedGuardedForms = new Set<string>();

export const setUnsavedChangesGuarded = (form: string, unsaved: boolean) => {
  if (unsaved) {
    unsavedGuardedForms.add(form);
  } else {
    unsavedGuardedForms.delete(form);
  }
};

export const getUnsavedGuardedForms = (): string[] => Array.from(unsavedGuardedForms);
