/*
 * Copyright ish group pty ltd 2020.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

/**
 * Main app layout
 * */

import createCache from '@emotion/cache';
import { CacheProvider } from '@emotion/react';
import CssBaseline from '@mui/material/CssBaseline';
import { ThemeProvider } from '@mui/material/styles';
import {
  AnyArgFunction,
  AppTheme,
  BrowserWarning,
  currentTheme,
  DefaultThemeKey,
  getTheme,
  GlobalStylesProvider,
  ThemeValues
} from 'ish-ui';
import React, { useEffect, useMemo, useState } from 'react';
import { connect } from 'react-redux';
import { Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { Dispatch } from 'redux';
import { getFormNames, isDirty } from 'redux-form';
import { TssCacheProvider } from 'tss-react';
import { getLogo, getUserPreferences, showMessage } from '../common/actions';
import ConfirmProvider from '../common/components/dialog/ConfirmProvider';
import MessageProvider from '../common/components/dialog/MessageProvider';
import { getGoogleTagManagerParameters } from '../common/components/google-tag-manager/actions';
import { ErrorBoundary } from '../common/components/layout/ErrorBoundary';
import SwipeableSidebar from '../common/components/layout/swipeable-sidebar/SwipeableSidebar';
import { LSGetItem, LSRemoveItem, LSSetItem } from '../common/utils/storage';
import {
  APPLICATION_THEME_STORAGE_NAME,
  ASSISTANT_AVAILABLE_KEY,
  DASHBOARD_THEME_KEY,
  FORM_NAMES_ALLOWED_FOR_REFRESH,
  LICENSE_SCRIPTING_KEY,
  READ_NEWS,
  RECORD_NAVIGATION_LEFT_KEY,
  SPECIAL_TYPES_DISPLAY_KEY,
  SYSTEM_USER_ADMINISTRATION_CENTER
} from '../constants/Config';
import { EnvironmentConstants } from '../constants/EnvironmentConstants';
import { AppMessage } from '../model/common/Message';
import { State } from '../reducers/state';
import { loginRoute, MainRoute, routes } from '../routes';
import AssistantLauncher from './assistant/components/AssistantLauncher';
import { getDashboardBlogPosts } from './dashboard/actions';
import { getSystemUserData } from './login/actions';
import { getLocation, isLoggedIn } from './preferences/actions';
import { ThemeContext } from './ThemeContext';

export const muiCache = createCache({
  key: 'mui',
  prepend: true,
});

const tssCache = createCache({
  key: "tss"
});

const RouteContentWrapper = props => {
  const { route: { title }, route } = props;

  useEffect(() => {
    document.title = title;
  }, []);

  // pass the sub-routes down to keep nesting
  return <route.main routes={route.routes} />;
};

// v6 matches the whole path by default: non-exact routes also match nested paths, a route without path matches anything
export const getRoutePath = (route: MainRoute) => {
  if (!route.path) return "*";
  return route.exact || route.path === "/" ? route.path : `${route.path}/*`;
};

const renderRoute = (route: MainRoute, i: number) => (
  <Route
    key={i}
    path={getRoutePath(route)}
    element={<RouteContentWrapper route={route} />}
  />
);

interface Props {
  showMessage: AnyArgFunction<void, AppMessage>;
  getPreferencesTheme: AnyArgFunction;
  preferencesTheme: ThemeValues;
  onInit: AnyArgFunction;
  getLogo: AnyArgFunction;
  isLogged: boolean;
  isAnyFormDirty: boolean;
  isLoggedIn: AnyArgFunction;
  displayAUSReporting: boolean;
  assistantLinksOpened: number;
}

function MainBase(
  {
    showMessage,
    getPreferencesTheme,
    preferencesTheme,
    onInit,
    isLogged,
    isAnyFormDirty,
    isLoggedIn,
    displayAUSReporting,
    getLogo,
    assistantLinksOpened
  }: Props) {
    const location = useLocation();
    const navigate = useNavigate();
    const theme = getTheme();
    
    const [themeName, setThemeName] = useState(DefaultThemeKey);
    const [currentTtheme, setTheme] = useState<AppTheme>({
      ...theme,
      palette: {
        ...theme.palette,
        secondary: {
          ...theme.palette.secondary,
          main: '#434EA1',
        }
      }
    });

  const updateStateFromStorage = () => {
    setThemeName(LSGetItem(APPLICATION_THEME_STORAGE_NAME) as ThemeValues || DefaultThemeKey);
    setTheme(getTheme());
  };

  const onWindowClose = e => {
    if (process.env.NODE_ENV !== EnvironmentConstants.production || navigator.webdriver === true) {
      return;
    }

    if (isAnyFormDirty) {
      e.preventDefault();
      e.returnValue = "All unsaved data will be lost. Are you sure want to close window ?";
    }
  };
  
  useEffect(() => {
    getLogo();
  }, []);
  
  useEffect(() => {
    if (routes) {
      const notFound = routes.find(route => route.url === location.pathname);
      if (!notFound) {
        let pathMatched = false;
        routes.forEach(route => {
          if (route.url && route.url !== "/") {
            const path = route.url.replace("/", "");
            // const url = new RegExp(`\\B${path}|${path}\\B`);
            const url = new RegExp(`\\B${path}\\b`);
            if (url.test(location.pathname)) {
              navigate(route.url);
              pathMatched = true;
            }
          }
        });
      }
    }

    const isLoginFrame = location.pathname.match(/login/) || location.pathname.match(/invite/);

    if (!isLogged && !isLoginFrame) {
      isLoggedIn();
    }
  }, [
    location.pathname,
    isLogged
  ]);
  
  useEffect(() => {
    window.addEventListener("beforeunload", onWindowClose, true);

    return () => {
      // with the same phase it was added with, or it stays and warns of changes saved or discarded since
      window.removeEventListener("beforeunload", onWindowClose, true);
    };
  }, [isAnyFormDirty]);

  useEffect(() => {
    window.addEventListener("storage", updateStateFromStorage);

    return () => {
      LSRemoveItem(APPLICATION_THEME_STORAGE_NAME);
      window.removeEventListener("storage", updateStateFromStorage);
    };
  }, []);

  useEffect(() => {
    if (isLogged) {
      onInit();
      if (!preferencesTheme) {
        getPreferencesTheme();
      }
    }
  }, [isLogged]);

  const themeHandler = (name: ThemeValues) => {
    setThemeName(name);
    setTheme(currentTheme(name));
    LSSetItem(APPLICATION_THEME_STORAGE_NAME, name);
  };

  useEffect(() => {
    if (preferencesTheme) {
      themeHandler(preferencesTheme);
    }
  }, [preferencesTheme]);
  
  const filteredRoutes = useMemo(() => {
    return routes.filter(r => displayAUSReporting || ![
      "/avetmiss-export",
      "/vetReporting",
    ].includes(r.url));
  }, [displayAUSReporting]);
  
  return (
    <ErrorBoundary showMessage={showMessage}>
      <CacheProvider value={muiCache}>
        <TssCacheProvider value={tssCache}>
          <ThemeContext.Provider
            value={{
              themeHandler,
              themeName
            }}
          >
            <ThemeProvider theme={currentTtheme}>
              <CssBaseline />
              <GlobalStylesProvider>
                <BrowserWarning />
                {/* a link of the onCourse Assistant shows its screen afresh, also when it is open already: the screen reads
                    its prefill when it is shown */}
                <Routes key={assistantLinksOpened}>
                  {isLogged ? (
                    filteredRoutes.map(renderRoute)
                  ) : (
                    loginRoute.map(renderRoute)
                  )}
                </Routes>
                <ConfirmProvider />
                {isLogged && <SwipeableSidebar />}
                {isLogged && <AssistantLauncher />}
              </GlobalStylesProvider>
              <MessageProvider />
            </ThemeProvider>
          </ThemeContext.Provider>
        </TssCacheProvider>
      </CacheProvider>
    </ErrorBoundary>
  );
}

const mapStateToProps = (state: State) => ({
  isLogged: state.preferences.isLogged,
  assistantLinksOpened: state.assistant.linksOpened,
  preferencesTheme: state.userPreferences[DASHBOARD_THEME_KEY],
  displayAUSReporting: state.location.countryCode === 'AU',
  isAnyFormDirty: getFormNames()(state).filter(name => !FORM_NAMES_ALLOWED_FOR_REFRESH.includes(name)).reduce((p, name) => isDirty(name)(state) || p, false)
});

const mapDispatchToProps = (dispatch: Dispatch<any>) => ({
  showMessage: message => dispatch(showMessage(message)),
  isLoggedIn: () => dispatch(isLoggedIn()),
  getPreferencesTheme: () => dispatch(getUserPreferences([DASHBOARD_THEME_KEY])),
  getLogo: () => dispatch(getLogo()),
  onInit: () => {
    dispatch(getLocation());
    dispatch(getGoogleTagManagerParameters());
    dispatch(getUserPreferences([
      SYSTEM_USER_ADMINISTRATION_CENTER, READ_NEWS, LICENSE_SCRIPTING_KEY, SPECIAL_TYPES_DISPLAY_KEY, ASSISTANT_AVAILABLE_KEY,
      RECORD_NAVIGATION_LEFT_KEY
    ]));
    dispatch(getDashboardBlogPosts());
    // the dashboard and the assistant on any page greet the user by first name
    dispatch(getSystemUserData());
  }
});

export default connect(mapStateToProps, mapDispatchToProps)(MainBase);