/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Currency } from '@api/model';
import { Alert, Box, Collapse, Paper, Stack, Typography } from '@mui/material';
import FormControlLabel from '@mui/material/FormControlLabel';
import $t from '@t';
import clsx from 'clsx';
import React from 'react';
import { connect } from 'react-redux';
import { DecoratedFormProps, getFormValues, reduxForm } from 'redux-form';
import { withStyles } from 'tss-react/mui';
import FormField from '../../../../common/components/form/formFields/FormField';
import AppBarContainer from '../../../../common/components/layout/AppBarContainer';
import { pilotHeroSx, pilotPanelSx, pilotTitleSx, workspaceContentWidth } from '../../../../common/styles/workspaceStyles';
import { CheckoutFundingInvoice } from '../../../../model/checkout/fundingInvoice';
import { State } from '../../../../reducers/state';
import { formatFundingSourceId } from '../../../entities/common/utils';
import CheckoutAppBar from '../CheckoutAppBar';
import CheckoutFundingInvoiceSummaryList, {
  CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM
} from './CheckoutFundingInvoiceSummaryList';

const styles = (() => ({
  fundingInvoiceSourceId: {
    marginTop: -12,
    flex: 0.5
  }
}));

interface Props extends DecoratedFormProps {
  classes?: any;
  syncErrors?: any;
  activeField?: string;
  titles?: any;
  contracts?: any;
  currency?: Currency;
  fundingInvoices?: CheckoutFundingInvoice[];
  guided?: boolean;
}

const validateFundingInvoices = (fundingInvoices: CheckoutFundingInvoice[]) => {
  let errors;
  fundingInvoices?.forEach((fi, index) => {
    if (fi.trackAmountOwing && !fi.fundingProviderId) {
      if (!Array.isArray(errors)) {
        errors = [];
      }
      errors[index] = { fundingProviderId: "Funding provider is required" };
    }
  });
  return errors;
};

const CheckoutFundingInvoiceFormBase = React.memo<Props>(props => {
  const {
    classes,
    dispatch,
    form,
    activeField,
    titles,
    contracts,
    currency,
    fundingInvoices = [],
    guided
  } = props;

  const selectedItemIndex = fundingInvoices?.findIndex(i => i.active);
  const selectedInvoice = fundingInvoices?.[selectedItemIndex];

  return (
    <AppBarContainer
      hideHelpMenu
      hideSubmitButton
      disableInteraction
      title={(
        <CheckoutAppBar title={titles[activeField]} />
      )}
    >
      <form autoComplete="off">
        <FormField type="stub" name="fundingInvoices" validate={validateFundingInvoices} />
        {selectedInvoice && (
          <Stack spacing={guided ? 2 : 0} sx={guided ? { maxWidth: workspaceContentWidth, mx: 'auto' } : undefined}>
            {guided && (
              <Paper component="section" variant="outlined" aria-labelledby="guided-provider-invoice" sx={pilotHeroSx}>
                <Typography id="guided-provider-invoice" component="h2" sx={pilotTitleSx}>
                  {$t('guided_checkout_provider_invoice')}
                </Typography>
                <Typography color="text.secondary" sx={{ mt: .75, maxWidth: '65ch' }}>
                  {$t('guided_checkout_provider_invoice_detail')}
                </Typography>
              </Paper>
            )}
            <Box sx={guided ? {
              ...pilotPanelSx, bgcolor: 'background.paper', border: '1px solid', borderColor: 'divider', p: { xs: 2, md: 3 }
            } : undefined}>
              <Box className={guided ? undefined : "centeredFlex"} sx={guided ? {
                display: 'grid', alignItems: 'center', gridTemplateColumns: { xs: 'minmax(0, 1fr)', md: 'repeat(2, minmax(0, 1fr))' },
                gap: 2, mb: 2
              } : undefined}>
                <FormControlLabel
                  classes={{ root: "pb-2 mr-0" }}
                  control={(
                    <FormField type="switch" name={`fundingInvoices[${selectedItemIndex}].trackAmountOwing`} />
                  )}
                  label={guided ? $t('guided_checkout_track_provider_invoice')
                    : `Track the amount owing against funding contract ${!contracts ? "provider" : ""}`}
                />
                {contracts && (
                  <div className={guided ? undefined : clsx("ml-0-5", classes.fundingInvoiceSourceId)}>
                    <FormField
                      type="select"
                      selectValueMark="id"
                      selectLabelMark="name"
                      name={`fundingInvoices[${selectedItemIndex}].relatedFundingSourceId`}
                      items={contracts}
                      format={formatFundingSourceId}
                      label={guided ? $t('funding_contract') : undefined}
                      inline={!guided}
                    />
                  </div>
                )}
              </Box>
              {guided && selectedInvoice.trackAmountOwing && !selectedInvoice.fundingProviderId && (
                <Alert severity="info" sx={{ mb: 2 }}>{$t('guided_checkout_select_funding_provider')}</Alert>
              )}
              {guided && !selectedInvoice.trackAmountOwing && (
                <Typography color="text.secondary">{$t('guided_checkout_provider_invoice_off')}</Typography>
              )}
              <Collapse in={selectedInvoice.trackAmountOwing} mountOnEnter unmountOnExit>
                <CheckoutFundingInvoiceSummaryList
                  dispatch={dispatch}
                  fundingInvoice={selectedInvoice}
                  selectedItemIndex={selectedItemIndex}
                  currency={currency}
                  form={form}
                  guided={guided}
                />
              </Collapse>
            </Box>
          </Stack>
        )}
      </form>
    </AppBarContainer>
  );
});

const mapStateToProps = (state: State) => ({
  fundingInvoices: (getFormValues(CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM)(state) as any)?.fundingInvoices,
  contracts: state.export.contracts,
  currency: state.location.currency
});

export default connect<any, any, any>(mapStateToProps, null)( reduxForm<{ fundingInvoices?: CheckoutFundingInvoice[] }, any>({
  form: CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM,
  initialValues: {
    fundingInvoices: []
  }
})(withStyles(
  CheckoutFundingInvoiceFormBase,
  styles
)));
