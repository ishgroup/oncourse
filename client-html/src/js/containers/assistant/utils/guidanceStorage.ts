/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY } from '../constants';

// Guidance only is kept in session storage: it stays on across pages and reloads of the tab, and is cleared on logout.
// Storage that refuses to be read or written (private mode, blocked storage) only loses the switch on reload.

export const readGuidanceOnly = (): boolean => {
  try {
    return sessionStorage.getItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY) === "true";
  } catch (e) {
    return false;
  }
};

export const storeGuidanceOnly = (on: boolean) => {
  try {
    if (on) {
      sessionStorage.setItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY, "true");
    } else {
      sessionStorage.removeItem(ASSISTANT_GUIDANCE_ONLY_STORAGE_KEY);
    }
  } catch (e) {
    // kept in the state until the page is reloaded
  }
};
