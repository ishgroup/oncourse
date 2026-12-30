/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import EntityService from '../../../../common/services/EntityService';
import { getCustomColumnsMap } from '../../../../common/utils/common';
import { getDefaultRemoteColumns } from '../../common/entityConstants';

interface PrefillContactHandlers {
  // true while the new invoice the contact is for is still shown: the lookup may end after the user went elsewhere
  isCurrent: () => boolean;
  // chooses the contact as if the user picked them
  apply: (contact: any) => void;
  // the route no longer prefills
  done: () => void;
  notFound: () => void;
  failed: (error: any) => void;
}

/**
 * Looks up the contact a new invoice opened with ?contactId= is to, e.g. by a link of the onCourse Assistant. Nothing
 * happens when the user has gone elsewhere meanwhile, also to another invoice. The route stops prefilling once the
 * contact is chosen or definitely not found; another failure keeps it, so a refresh tries again.
 */
export const prefillInvoiceContact = (contactId: number, handlers: PrefillContactHandlers): Promise<void> => {
  const columns = getDefaultRemoteColumns("Contact");
  return EntityService.getPlainRecords("Contact", columns, `id is ${contactId}`, 1).then(({ rows }) => {
    if (!handlers.isCurrent()) {
      return;
    }
    handlers.done();
    if (!rows.length) {
      handlers.notFound();
      return;
    }
    handlers.apply(getCustomColumnsMap(columns)(rows[0]));
  }).catch(e => {
    if (!handlers.isCurrent()) {
      return;
    }
    if (e?.status === 404) {
      handlers.done();
    }
    handlers.failed(e);
  });
};
