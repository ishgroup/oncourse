/*
 * Copyright ish group pty ltd 2022.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import { AdapterDateFns } from '@mui/x-date-pickers/AdapterDateFns';
import { LocalizationProvider } from '@mui/x-date-pickers/LocalizationProvider';
import * as React from 'react';
import { createContext, useContext, useState } from 'react';
import { createBrowserRouter, createMemoryRouter, RouterProvider, useRouteError } from 'react-router-dom';
import { AppRouter, setAppRouter } from './constants/Navigation';
import './constants/Prototype';

// Children are passed through context so the router is created once and still renders the latest children
const RootChildrenContext = createContext<React.ReactNode>(null);

const RootChildren = () => <>{useContext(RootChildrenContext)}</>;

// Rethrow so render errors reach the outer Bugsnag ErrorBoundary instead of the router's default error page
const RethrowRouteError = () => {
  throw useRouteError();
};

const createAppRouter = (): AppRouter => {
  const routes = [{ path: '*', element: <RootChildren />, errorElement: <RethrowRouteError /> }];
  const router = process.env.USE_MEMORY_ROUTER ? createMemoryRouter(routes) : createBrowserRouter(routes);
  setAppRouter(router);
  return router;
};

const RootComponent = ({ children }) => {
  const [router] = useState(createAppRouter);

  return (
    <LocalizationProvider dateAdapter={AdapterDateFns}>
      <RootChildrenContext.Provider value={children}>
        <RouterProvider router={router} />
      </RootChildrenContext.Provider>
    </LocalizationProvider>
  );
};

export default RootComponent;
