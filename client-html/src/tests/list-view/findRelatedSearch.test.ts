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
    const customExpression = ids => `invoices.id in (${ids}) or quotes.id in (${ids})`;

    expect(getFindRelatedSearch({ customExpression }, ['5', '7']))
      .toBe('invoices.id in (5, 7) or quotes.id in (5, 7)');
  });

  it('finds classes of selected invoices and quotes through the abstractInvoices attribute', () => {
    expect(getFindRelatedSearch({ expression: 'abstractInvoices.id' }, ['5', '7'])).toBe('abstractInvoices.id in (5, 7)');
  });

  it('returns empty search when item has no expression', () => {
    expect(getFindRelatedSearch({}, ['1'])).toBe('');
  });
});
