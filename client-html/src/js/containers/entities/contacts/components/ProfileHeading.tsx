/*
 * Copyright ish group pty ltd 2023.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import { Contact } from '@api/model';
import { Grid } from '@mui/material';
import $t from '@t';
import { ShowConfirmCaller } from 'ish-ui';
import React, { useCallback } from 'react';
import { Dispatch } from 'redux';
import { Field } from 'redux-form';
import { IAction } from '../../../../common/actions/IshAction';
import FormField from '../../../../common/components/form/formFields/FormField';
import { requiredFieldProps } from '../../../../common/components/form/formFields/requiredFieldProps';
import FullScreenStickyHeader
  from '../../../../common/components/list-view/components/full-screen-edit-view/FullScreenStickyHeader';
import { getContactFullName } from '../utils';
import AvatarRenderer from './AvatarRenderer';

interface Props {
  form: string;
  dispatch: Dispatch<IAction>
  showConfirm: ShowConfirmCaller;
  values: Contact;
  twoColumn: boolean;
  isCompany: boolean;
  usiLocked: boolean;
  syncErrors: any;
  isNew: boolean;
  isFixed?: boolean;
  sidebarWidth?: number;
  pilotStudent?: boolean;
}

const ProfileHeading = (props: Props) => {
  const {
    form,
    dispatch,
    showConfirm,
    values,
    twoColumn,
    isCompany,
    usiLocked,
    syncErrors,
    isNew,
    isFixed,
    sidebarWidth,
    pilotStudent
  } = props;

  const Avatar = useCallback(aProps => (
    <Field
      name="profilePicture"
      label={$t('profile_picture')}
      component={AvatarRenderer}
      showConfirm={showConfirm}
      email={values.email}
      twoColumn={twoColumn}
      props={{
        dispatch,
        form
      }}
      {...aProps}
    />
  ), [values.email]);

  return (
    <FullScreenStickyHeader
      isFixed={pilotStudent ? false : isFixed}
      customStuck={pilotStudent ? false : undefined}
      opened={isNew || Object.keys(syncErrors).some(k => ['title', 'firstName', 'middleName', 'lastName'].includes(k))}
      twoColumn={twoColumn}
      Avatar={Avatar}
      sidebarWidth={sidebarWidth}
      title={pilotStudent ? $t('student_editor_identity') : (
        <>
          {values && !isCompany && values.title && values.title.trim().length > 0 ? `${values.title} ` : ""}
          {values ? (!isCompany ? getContactFullName(values) : values.lastName) : ""}
        </>
      )}
      fields={(
        <Grid container size={12} rowSpacing={2} columnSpacing={3}>
          {!isCompany && (
            <>
              <Grid size={twoColumn ? 2 : 6}>
                <FormField type="text" name="title" label={$t('title')} />
              </Grid>
              <Grid size={twoColumn ? 2 : 6}>
                <FormField type="text" name="firstName" disabled={usiLocked} {...requiredFieldProps($t('first_name'))} />
              </Grid>
              <Grid size={twoColumn ? 2 : 6}>
                <FormField type="text" name="middleName" label={$t('middle_name')} />
              </Grid>
            </>
          )}
          <Grid size={isCompany ? 12 : twoColumn ? 2 : 6}>
            <FormField
              type="text"
              name="lastName"
              disabled={usiLocked}
              {...requiredFieldProps(isCompany ? $t('company_name') : $t('last_name'))}
            />
          </Grid>
        </Grid>
      )}
    />
  );
};

export default ProfileHeading;
