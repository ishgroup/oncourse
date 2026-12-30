/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { ParticipantInvolvementType } from '@api/model';
import { Grid } from '@mui/material';
import $t from '@t';
import { mapSelectItems } from 'ish-ui';
import React from 'react';
import { Dispatch } from 'redux';
import { change } from 'redux-form';
import { ContactLinkAdornment } from '../../../../common/components/form/formFields/FieldAdornments';
import FormField from '../../../../common/components/form/formFields/FormField';
import ContactSelectItemRenderer from '../../contacts/components/ContactSelectItemRenderer';
import { getContactFullName } from '../../contacts/utils';
import { REMOTE_CONTACT_COLUMNS_DEFAULT } from '../entityConstants';

interface DeliveryPartnerValues {
  deliveryPartnerId?: number;
  deliveryPartnerName?: string;
  deliveryPartnerAbn?: string;
}

interface Props {
  values: DeliveryPartnerValues;
  form: string;
  dispatch: Dispatch<any>;
  twoColumn?: boolean;
  getFieldName?: (name: any) => string;
  partnerLabel: string;
  typeLabel: string;
  // the partner is inherited, so clearing it has to be sent explicitly
  inherited?: boolean;
}

const PARTNER_COLUMNS = `${REMOTE_CONTACT_COLUMNS_DEFAULT},abn`;

const involvementTypeValues = Object.keys(ParticipantInvolvementType).map(mapSelectItems);

const defaultGetFieldName = (name: string) => name;

const DeliveryPartnerFields: React.FC<Props> = (
  {
    values,
    form,
    dispatch,
    twoColumn,
    getFieldName = defaultGetFieldName,
    partnerLabel,
    typeLabel,
    inherited
  }
) => {
  const hasPartner = Boolean(values?.deliveryPartnerId);

  const onPartnerChange = partner => {
    dispatch(change(form, getFieldName("deliveryPartnerName"), partner ? getContactFullName(partner) : null));
    dispatch(change(form, getFieldName("deliveryPartnerAbn"), partner?.abn || null));
    if (inherited) {
      dispatch(change(form, getFieldName("noDeliveryPartner"), !partner));
    }
    if (!partner) {
      dispatch(change(form, getFieldName("participantInvolvementType"), null));
    }
  };

  return (
    <>
      <Grid size={twoColumn ? 5 : 12}>
        <FormField
          type="remoteDataSelect"
          entity="Contact"
          aqlFilter="isCompany is true"
          aqlColumns={PARTNER_COLUMNS}
          name={getFieldName("deliveryPartnerId")}
          label={partnerLabel}
          selectValueMark="id"
          selectLabelCondition={getContactFullName}
          defaultValue={values?.deliveryPartnerName}
          labelAdornment={<ContactLinkAdornment id={values?.deliveryPartnerId} />}
          itemRenderer={ContactSelectItemRenderer}
          onInnerValueChange={onPartnerChange}
          warning={hasPartner && !values.deliveryPartnerAbn ? $t('delivery_partner_has_no_abn') : null}
          rowHeight={55}
          allowEmpty
        />
      </Grid>
      <Grid size={twoColumn ? 4 : 12}>
        <FormField
          type="select"
          name={getFieldName("participantInvolvementType")}
          label={typeLabel}
          items={involvementTypeValues}
          disabled={!hasPartner}
          required={hasPartner}
        />
      </Grid>
    </>
  );
};

export default DeliveryPartnerFields;
