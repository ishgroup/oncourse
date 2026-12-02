/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { debounce } from 'es-toolkit/compat';
import React from 'react';
import { connect } from 'react-redux';
import { Dispatch } from 'redux';
import { getCommonPlainRecords, setCommonPlainSearch } from '../../../../common/actions/CommonPlainRecordsActions';
import { CheckoutSummary } from '../../../../model/checkout';
import { CHECKOUT_CONTACT_COLUMNS, CheckoutPage } from '../../constants';
import HeaderField from '../HeaderField';
import SelectedContactRenderer from './SelectedContactRenderer';

export interface Props {
  setActiveField: (field: string) => void;
  selectedContacts: any[];
  form: string;
  dispatch: string;
  value: any;
  handleFocusCallback: any;
  setContactsSearch?: (value: string) => void;
  onClearContactsSearch: () => void;
  getContacts?: (offset: number) => void;
  onContactDeleteHandler: (index: number) => void;
  selectedItems: any[];
  selectedContact: any;
  openContactRow: (item: any) => void;
  summary: CheckoutSummary;
  guided?: boolean;
  inline?: boolean;
}

const CheckoutContactSearch = React.memo<Props>(props => {
  const {
    form,
    dispatch,
    value,
    handleFocusCallback,
    setContactsSearch,
    onClearContactsSearch,
    getContacts,
    onContactDeleteHandler,
    selectedContacts,
    selectedItems,
    selectedContact,
    openContactRow,
    summary,
    guided,
    inline
  } = props;

  const onSetContactsSearch = React.useCallback<any>(debounce((name, value) => {
    setContactsSearch(value ? `~"${value}"` : "");
    if (value) {
      getContacts(0);
    }
  }, 800), []);
  React.useEffect(() => () => onSetContactsSearch.cancel(), [onSetContactsSearch]);

  const onFocus = React.useCallback(e => {
    handleFocusCallback(e);
  }, []);

  const voucherLinkedToPayer = summary.vouchers.find(v => v.redeemableById);

  return (
    <HeaderField
      heading={inline ? undefined : 'Contacts'}
      name={CheckoutPage.contacts}
      placeholder={$t(inline ? 'guided_checkout_search_learner_placeholder' : 'find_contact')}
      inputLabel={inline ? $t('guided_checkout_find_learner') : undefined}
      autoFocus={inline && window.matchMedia('(pointer: fine)').matches}
      onFocus={guided ? handleFocusCallback : onFocus}
      SelectedItemView={!inline && (
        <SelectedContactRenderer
          cartSelectedItems={selectedItems}
          selected={selectedContact}
          items={selectedContacts}
          openRow={openContactRow}
          onDelete={onContactDeleteHandler}
          disabledDeleteId={voucherLinkedToPayer && voucherLinkedToPayer.redeemableById}
          {...props}
        />
      )}
      form={form}
      dispatch={dispatch}
      onSearch={inline ? undefined : onSetContactsSearch}
      onClearSearch={onClearContactsSearch}
      value={value}
    />
  );
});

const mapDispatchToProps = (dispatch: Dispatch<any>) => ({
  getContacts: (offset?: number) => dispatch(getCommonPlainRecords("Contact", offset, CHECKOUT_CONTACT_COLUMNS, true, "lastName,firstName", 65000)),
  setContactsSearch: (search: string) => dispatch( setCommonPlainSearch("Contact", search))
});

export default connect<any, any, any>(null, mapDispatchToProps)(CheckoutContactSearch);
