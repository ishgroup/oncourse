/*
 * Copyright ish group pty ltd 2021.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import { Lead, LeadStatus, Sale, Tag, User } from '@api/model';
import Chip from '@mui/material/Chip';
import Grid from '@mui/material/Grid';
import $t from '@t';
import clsx from 'clsx';
import { decimalMul, decimalPlus, makeAppStyles, mapSelectItems, normalizeNumberToZero } from 'ish-ui';
import React, { useEffect } from 'react';
import { connect } from 'react-redux';
import { useLocation } from 'react-router-dom';
import { Dispatch } from 'redux';
import { change } from 'redux-form';
import { IAction } from '../../../../common/actions/IshAction';
import instantFetchErrorHandler from '../../../../common/api/fetch-errors-handlers/InstantFetchErrorHandler';
import {
  ContactLinkAdornment,
  HeaderContactTitle
} from '../../../../common/components/form/formFields/FieldAdornments';
import FormField from '../../../../common/components/form/formFields/FormField';
import FullScreenStickyHeader
  from '../../../../common/components/list-view/components/full-screen-edit-view/FullScreenStickyHeader';
import EntityService from '../../../../common/services/EntityService';
import { getCustomColumnsMap } from '../../../../common/utils/common';
import { getLocation, navigate } from '../../../../constants/Navigation';
import { EditViewProps } from '../../../../model/common/ListView';
import { State } from '../../../../reducers/state';
import { EntityChecklists } from '../../../tags/components/EntityChecklists';
import RelationsCommon from '../../common/components/RelationsCommon';
import { RELATION_COURSE_COLUMNS_DEFAULT } from '../../common/entityConstants';
import { formatRelatedSalables, mapRelatedSalables } from '../../common/utils';
import ContactSelectItemRenderer from '../../contacts/components/ContactSelectItemRenderer';
import { getContactFullName } from '../../contacts/utils';
import CustomFields from '../../customFieldTypes/components/CustomFieldsTypes';
import { getProductAqlType } from '../../sales/utils';

const statusItems = Object.keys(LeadStatus).map(mapSelectItems);

const useStyles = makeAppStyles()(() => ({
  chipButton: {
    fontSize: "12px",
    height: "20px",
  }
}));

interface Props extends EditViewProps<Lead> {
  tags?: Tag[];
  users?: User[];
}

const asyncUpdateEstimatedValue = async (dispatch: Dispatch<IAction>, form: string, relatedSellables: Sale[], places: number) => {
  let sum = 0;
  await relatedSellables.map(sel => () => {
      if (sel.type === 'Course') {
        return EntityService.getPlainRecords(
          'CourseClass',
          'feeExGst',
          `course.id is ${sel.id} and isActive is true and isCancelled is false`,
          1,
          0,
          'startDateTime',
          false
        ).then(res => {
          if (res.rows.length) {
            const fee = parseFloat(res.rows[0].values[0]);
            sum = decimalPlus(sum, decimalMul(fee, places));
          }
        });
      }
      if (['Product', 'Membership', 'Voucher'].includes(sel.type)) {
        return EntityService.getPlainRecords(
          getProductAqlType(sel.type),
          'priceExTax',
          `id is ${sel.id}`,
          1
        ).then(res => {
          if (res.rows.length) {
            const fee = parseFloat(res.rows[0].values[0]);
            sum = decimalPlus(sum, decimalMul(fee, places));
          }
        });
      }
      return Promise.resolve();
    }).reduce(async (a, b) => {
    await a;
    await b();
  }, Promise.resolve());

  dispatch(change(form, 'estimatedValue', sum));
};

const LeadGeneral = (props: Props) => {
  const {
    values,
    tags,
    dispatch,
    form,
    rootEntity,
    submitSucceeded,
    twoColumn,
    isNew,
    users,
    syncErrors
  } = props;

  const location = useLocation();

  const { classes } = useStyles();

  const onContactChange = value => {
    dispatch(change(form, "contactName", getContactFullName(value)));
  };

  useEffect(() => {
    // the lead is still shown when a lookup ends
    let shown = true;
    if (location.search) {
      const params = new URLSearchParams(location.search);

      const courseIds = params.get('courseIds');
      const contactId = params.get('contactId');
      const contactName = params.get('contactName');
      
      const clearParams = () => {
        // runs after a request: replace the location that is current then
        navigate({
          pathname: getLocation().pathname,
          search: decodeURIComponent(params.toString())
        }, { replace: true });
      };
      
      if (contactId) {
        dispatch(change(form, "contactId", Number(contactId)));
        params.delete('contactId');
      }

      if (contactName) {
        dispatch(change(form, "contactName", contactName));
        params.delete('contactName');
      } else if (contactId) {
        // e.g. a link of the onCourse Assistant, which keeps the name out of the URL
        EntityService.getPlainRecords('Contact', 'fullName', `id is ${Number(contactId)}`, 1)
          .then(({ rows }) => {
            if (shown && rows.length) {
              dispatch(change(form, "contactName", rows[0].values[0]));
            }
          })
          .catch(res => instantFetchErrorHandler(dispatch, res));
      }

      if (courseIds) {
        EntityService.getPlainRecords(
          'Course',
          RELATION_COURSE_COLUMNS_DEFAULT,
          `id in (${courseIds})`,
        ).then(({ rows }) => {
          const items = rows.map(getCustomColumnsMap(RELATION_COURSE_COLUMNS_DEFAULT));
          const relatedSellables = formatRelatedSalables(items, 'Course').map(mapRelatedSalables);
          dispatch(change(form, "relatedSellables", relatedSellables));
        })
        .catch(res => instantFetchErrorHandler(dispatch, res))
        .finally(() => {
          params.delete('courseIds');
          clearParams();
        });
      } else {
        clearParams();
      }
    }
    return () => {
      shown = false;
    };
  }, []);

  return (
    <Grid container columnSpacing={3} rowSpacing={2} className="pl-3 pt-3 pr-3">
      <Grid size={12}>
        <FullScreenStickyHeader
          opened={isNew || Object.keys(syncErrors).includes("contactId")}
          disableInteraction={!isNew}
          twoColumn={twoColumn}
          title={(
            <HeaderContactTitle name={values?.contactName} id={values?.contactId} />
          )}
          fields={(
            <Grid size={twoColumn ? 6 : 12}>
              <FormField
                type="remoteDataSelect"
                label={$t('Contact')}
                entity="Contact"
                name="contactId"
                selectValueMark="id"
                selectLabelCondition={getContactFullName}
                defaultValue={values.contactName}
                onInnerValueChange={onContactChange}
                itemRenderer={ContactSelectItemRenderer}
                disabled={!isNew}
                labelAdornment={
                  <ContactLinkAdornment id={values?.contactId} />
                }
                rowHeight={55}
                required
              />
            </Grid>
          )}
        />
      </Grid>
      <Grid container rowSpacing={2} size={twoColumn ? 6 : 12}>
        <Grid size={12}>
          <FormField
            type="tags"
            name="tags"
            tags={tags}
            placeholder='Tags'
            trackCarretPosition={twoColumn}
          />
        </Grid>
        {!isNew
        && (
          <Grid size={12}>
            <FormField
              type="select"
              name="assignToId"
              label={$t('assigned_to')}
              selectValueMark="id"
              selectLabelCondition={getContactFullName}
              defaultValue={values.assignTo}
              disabled={!users}
              items={users}
              required
            />
          </Grid>
        )}
        <Grid size={12}>
          <FormField type="number" name="studentCount" label={$t('number_of_students')} />
        </Grid>
        <Grid size={12}>
          <FormField type="dateTime" name="nextActionOn" label={$t('next_action_on')} />
        </Grid>
      </Grid>
      <Grid size={twoColumn ? 6 : 12}>
        <EntityChecklists
          entity="Lead"
          form={form}
          entityId={values.id}
          checked={values.tags}
        />
      </Grid>
      <Grid size={twoColumn ? 6 : 12}>
        <div className="centeredFlex">
          <FormField
            type="money"
            name="estimatedValue"
            label={$t('estimated_value')}
            normalize={normalizeNumberToZero}
            debounced={false}
          />
          <Chip
            size="small"
            label={$t('calculate')}
            className={clsx(classes.chipButton, "ml-2, mt-1")}
            onClick={() => (
              asyncUpdateEstimatedValue(dispatch, form, values.relatedSellables, values.studentCount).catch(e => console.error(e))
            )}
          />
        </div>
      </Grid>

      <Grid size={twoColumn ? 6 : 12}>
        <FormField
          type="select"
          name="status"
          label={$t('status')}
          items={statusItems}
          required
        />
      </Grid>
      <CustomFields
        entityName="Lead"
        fieldName="customFields"
        entityValues={values}
        form={form}
        gridItemProps={{ size: { xs: twoColumn ? 6 : 12 } }}
      />
      <Grid size={12}>
        <RelationsCommon
          values={values}
          dispatch={dispatch}
          form={form}
          submitSucceeded={submitSucceeded}
          rootEntity={rootEntity}
          customAqlEntities={["Course", "Product"]}
          dataRowClass="grid-temp-col-2-fr"
        />
      </Grid>
    </Grid>
  );
};

const mapStateToProps = (state: State) => ({
  tags: state.tags.entityTags["Lead"],
  users: state.security.activeUsers,
});

export default connect(mapStateToProps)(LeadGeneral);
