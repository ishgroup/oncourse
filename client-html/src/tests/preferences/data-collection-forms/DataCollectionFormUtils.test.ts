/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Location } from 'react-router-dom';
import { isDuplicateFormNavigation } from '../../../js/containers/preferences/containers/data-collection-forms/utils';

const location = (state?: any): Location => ({
  pathname: '/preferences/collectionForms/new/Survey/',
  search: '',
  hash: '',
  state,
  key: 'test'
});

describe('isDuplicateFormNavigation', () => {
  it('matches the navigation made by copying the form', () => {
    expect(isDuplicateFormNavigation(location({ duplicateFormToken: '123' }), '123')).toBe(true);
  });

  it('does not match a later navigation after the copy navigation was blocked', () => {
    // The copy navigation was cancelled, so the token is still stored but the next location has no token
    expect(isDuplicateFormNavigation(location(), '123')).toBe(false);
    expect(isDuplicateFormNavigation(location(null), '123')).toBe(false);
  });

  it('does not match a location from an earlier copy', () => {
    expect(isDuplicateFormNavigation(location({ duplicateFormToken: '100' }), '123')).toBe(false);
  });

  it('does not match when no copy is pending', () => {
    // e.g. going Back/Forward to the copy entry after its token was used and cleared
    expect(isDuplicateFormNavigation(location({ duplicateFormToken: '123' }), null)).toBe(false);
  });
});
