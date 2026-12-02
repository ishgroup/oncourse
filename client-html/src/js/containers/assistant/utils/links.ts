/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Location, parsePath } from 'history';
import history from '../../../constants/History';

const decodedPath = (pathname: string): string => {
  let decoded = pathname || "/";
  try {
    decoded = decodeURI(decoded);
  } catch (e) {
    // a malformed escape stays as it is
  }
  return decoded.length > 1 ? decoded.replace(/\/+$/, "") || "/" : decoded;
};

const queryPairs = (search: string): string[] => Array.from(new URLSearchParams(search || ""))
  .map(([key, value]) => JSON.stringify([key, value]))
  .sort();

/**
 * @return true if the paths are the same, decoded and without a trailing slash, e.g. /paymentOut/new and /paymentOut/new/
 */
export const samePath = (a: string, b: string): boolean => decodedPath(a) === decodedPath(b);

/**
 * @return true if the location shows the route of a link: the same path, and the same query parameters in any order
 * and encoding. The hash doesn't matter.
 */
export const showsRoute = (location: Pick<Location, "pathname" | "search">, route: string): boolean => {
  const target = parsePath(route);
  if (!samePath(location.pathname, target.pathname)) {
    return false;
  }
  const shown = queryPairs(location.search);
  const wanted = queryPairs(target.search);
  return shown.length === wanted.length && shown.every((pair, index) => pair === wanted[index]);
};

// stops waiting for the link the user followed last to open
let stopWaiting: () => void = null;

/**
 * Stops waiting for a link to open, e.g. when the user chose to stay on a screen with unsaved changes.
 */
export const stopWaitingForLink = () => {
  stopWaiting?.();
};

/**
 * Calls back once the app shows the route of a link the user followed. A screen with unsaved changes may block leaving
 * it and ask the user first: the route is then shown only once the user confirms. The wait ends at the next location
 * shown, whatever it is, when the user stays (see {@link stopWaitingForLink}), and when they follow another link.
 */
export const onceLinkShown = (route: string, callback: () => void) => {
  stopWaitingForLink();
  let unlisten: () => void = null;
  const stop = () => {
    unlisten?.();
    if (stopWaiting === stop) {
      stopWaiting = null;
    }
  };
  unlisten = history.listen(location => {
    stop();
    if (showsRoute(location, route)) {
      callback();
    }
  });
  stopWaiting = stop;
};
