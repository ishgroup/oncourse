/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { getFindRelatedSearch } from '../../js/common/components/list-view/utils/listSearchUtils';

describe('getFindRelatedSearch', () => {
  it('appends selected ids to plain expression', () => {
    expect(getFindRelatedSearch({ expression: 'invoices.id' }, ['1', '2'])).toBe('invoices.id in (1, 2)');
  });

  it('uses custom expression as is, without appending ids again', () => {
    const customExpression = ids => `abstractInvoiceLines.abstractInvoice.id in (${ids}) or enrolments.abstractInvoiceLines.abstractInvoice.id in (${ids})`;

    expect(getFindRelatedSearch({ customExpression }, ['5', '7']))
      .toBe('abstractInvoiceLines.abstractInvoice.id in (5, 7) or enrolments.abstractInvoiceLines.abstractInvoice.id in (5, 7)');
  });

  it('returns empty search when item has no expression', () => {
    expect(getFindRelatedSearch({}, ['1'])).toBe('');
  });
});
