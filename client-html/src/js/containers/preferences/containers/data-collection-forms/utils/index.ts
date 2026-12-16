/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Location } from 'react-router-dom';

// Copying a form navigates with a one-off token in location state, so only that navigation keeps the copied values.
// A blocked or cancelled navigation never produces a location with the token, so nothing is left to skip later.
export const isDuplicateFormNavigation = (location: Location, token: string): boolean =>
  Boolean(token) && location?.state?.duplicateFormToken === token;
