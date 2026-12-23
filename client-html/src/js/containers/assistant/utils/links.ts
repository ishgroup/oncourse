/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Location, NavigationType, parsePath } from 'react-router-dom';
import { getLocation, subscribeToRouter } from '../../../constants/Navigation';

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

/**
 * How long a link waits to open, from the click: the user confirms leaving a screen with unsaved changes in that time
 */
export const LINK_WAIT_MS = 15000;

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
 * it, and ask the user first: the route is then shown only once the user confirms. The wait ends, whichever comes first:
 * <ul>
 *   <li>when the route is shown, which calls back;</li>
 *   <li>when the user goes anywhere else (a push or pop; the app replacing the location, e.g. to drop a query
 *   parameter it has read, doesn't count);</li>
 *   <li>with {@link stopWaitingForLink}: when the user chooses to stay, or the screen refuses to be left at once;</li>
 *   <li>after {@link LINK_WAIT_MS}, which also ends a refusal nothing tells of;</li>
 *   <li>when the user follows another link.</li>
 * </ul>
 */
export const onceLinkShown = (route: string, callback: () => void) => {
  stopWaitingForLink();
  let unlisten: () => void = null;
  let timeout: ReturnType<typeof setTimeout> = null;
  const stop = () => {
    unlisten?.();
    clearTimeout(timeout);
    if (stopWaiting === stop) {
      stopWaiting = null;
    }
  };
  // the router tells of any change of its state: only a location shown counts
  let shownLocation = getLocation();
  unlisten = subscribeToRouter(({ location, historyAction }) => {
    if (location === shownLocation) {
      return;
    }
    shownLocation = location;
    if (historyAction === NavigationType.Replace) {
      return;
    }
    stop();
    if (showsRoute(location, route)) {
      callback();
    }
  });
  timeout = setTimeout(stop, LINK_WAIT_MS);
  stopWaiting = stop;
};
