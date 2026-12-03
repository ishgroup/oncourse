/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Grid, Typography } from '@mui/material';
import $t from '@t';
import { AppTheme } from 'ish-ui';
import React from 'react';
import { change, FieldArray } from 'redux-form';
import { withStyles } from 'tss-react/mui';
import { ContactLinkAdornment } from '../../../../common/components/form/formFields/FieldAdornments';
import FormField from '../../../../common/components/form/formFields/FormField';
import NestedTable from '../../../../common/components/list-view/components/list/ReactTableNestedList';
import { validateVetPurchasingContractIdentifier } from '../../../../common/utils/validation';
import { CheckoutFundingInvoice } from '../../../../model/checkout/fundingInvoice';
import { NestedTableColumn } from '../../../../model/common/NestedTable';
import ContactSelectItemRenderer from '../../../entities/contacts/components/ContactSelectItemRenderer';
import { getContactFullName } from '../../../entities/contacts/utils';
import { summaryListStyles } from '../../styles/summaryListStyles';
import CheckoutFundingInvoicePaymentPlans from './CheckoutFundingInvoicePaymentPlans';
import CheckoutFundingInvoiceSummaryExpandableItemRenderer from './CheckoutFundingInvoiceSummaryExpandableItemRenderer';

export const CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM = "checkout_funding_invoice_summary_list_form";

const styles = (theme: AppTheme) => ({
  tableTabRow: {
    padding: theme.spacing(0, 2.625, 0, 2)
  }
});

const trainingPlansColumns: NestedTableColumn[] = [
  {
    name: "date",
    title: "Date",
    type: "date",
    width: 125
  },
  {
    name: "unitsCommenced",
    title: "Units commenced"
  },
  {
    name: "unitsCompleted",
    title: "Units completed"
  }
];

interface Props {
  classes?: any;
  dispatch?: any;
  fundingInvoice?: CheckoutFundingInvoice;
  currency?: any;
  form?: string;
  selectedItemIndex?: number;
  guided?: boolean;
}

const CheckoutFundingInvoiceSummaryList = React.memo<Props>(props => {
  const {
    classes,
    dispatch,
    currency,
    fundingInvoice,
    selectedItemIndex,
    form,
    guided
  } = props;

  const onChangeCompany = company => {
    dispatch(change(CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM, `fundingInvoices[${selectedItemIndex}].company`, company));
  };

  return (
    <Grid container columnSpacing={3} className="align-content-between">
      <Grid size={guided ? { xs: 12, md: 6 } : 6}>
        <FormField
          type="remoteDataSelect"
          name={`fundingInvoices[${selectedItemIndex}].fundingProviderId`}
          entity="Contact"
          aqlFilter="isCompany is true"
          label={$t('funding_provider')}
          selectValueMark="id"
          selectLabelCondition={getContactFullName}
          defaultValue={fundingInvoice.company && getContactFullName(fundingInvoice.company)}
          itemRenderer={ContactSelectItemRenderer}
          onInnerValueChange={onChangeCompany}
          rowHeight={55}
          labelAdornment={(
            <ContactLinkAdornment id={fundingInvoice?.fundingProviderId} />
          )}
        />
      </Grid>
      <Grid size={guided ? { xs: 12, md: 6 } : 6}>
        <FormField
          type="text"
          name={`fundingInvoices[${selectedItemIndex}].vetPurchasingContractID`}
          label={$t('purchasing_contract_identifier_nsw_commitment_id')}
          validate={validateVetPurchasingContractIdentifier}
        />
      </Grid>
      <Grid size={12} className="pb-3">
        <CheckoutFundingInvoiceSummaryExpandableItemRenderer
          classes={classes}
          header={getContactFullName(fundingInvoice.item.enrolment.contact as any)}
          items={fundingInvoice.item.enrolment.items}
          itemTotal={fundingInvoice ? fundingInvoice.total : 0}
          currencySymbol={currency && currency.shortCurrencySymbol}
          dispatch={dispatch}
          paymentPlans={fundingInvoice ? fundingInvoice.paymentPlans : []}
          selectedItemIndex={selectedItemIndex}
          form={form}
        />
      </Grid>
      <Grid size={12} container>
        {fundingInvoice && fundingInvoice.paymentPlans && (
          <Grid size={{ sm: 4 }} className="pr-2">
            <CheckoutFundingInvoicePaymentPlans
              name={`fundingInvoices[${selectedItemIndex}].paymentPlans`}
              currency={currency}
              form={CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM}
              dispatch={dispatch}
              total={fundingInvoice ? fundingInvoice.total : 0}
            />
          </Grid>
        )}
        {fundingInvoice && fundingInvoice.trainingPlans && fundingInvoice.trainingPlans.length > 0 && (
          <Grid size={{ sm: 8 }}>
            <div className="centeredFlex">
              <Typography className="heading pt-1 pb-1">
                {$t('training_plan2')}
              </Typography>
            </div>
            <FieldArray
              name={`fundingInvoices[${selectedItemIndex}].trainingPlans` as string}
              className="saveButtonTableOffset"
              component={NestedTable}
              columns={trainingPlansColumns}
              calculateHeight
              hideHeader
            />
          </Grid>
        )}
      </Grid>
    </Grid>
  );
});

export default withStyles(
  CheckoutFundingInvoiceSummaryList,
  (theme: AppTheme, p, classes) => ({ ...summaryListStyles(theme, p, classes), ...styles(theme) })
);
