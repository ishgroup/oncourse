/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

/**
 * Router props for class components, which can't use react-router hooks.
 * Function components should use useNavigate / useLocation / useParams directly.
 * */

import React from 'react';
import { Location, NavigateFunction, Params, useLocation, useNavigate, useParams } from 'react-router-dom';

export interface WithRouterProps<P extends string = string> {
  navigate: NavigateFunction;
  location: Location;
  params: Readonly<Params<P>>;
}

export const withRouter = <P extends WithRouterProps>(Component: React.ComponentType<P>) => {
  const ComponentWithRouter = (props: Omit<P, keyof WithRouterProps>) => {
    const navigate = useNavigate();
    const location = useLocation();
    const params = useParams();

    return <Component {...props as P} navigate={navigate} location={location} params={params} />;
  };

  ComponentWithRouter.displayName = `withRouter(${Component.displayName || Component.name})`;

  return ComponentWithRouter;
};
