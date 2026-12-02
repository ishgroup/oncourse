/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import Alert from '@mui/material/Alert';
import $t from '@t';
import React from 'react';
import { useAppSelector } from '../../../../common/utils/hooks';
import { validateSingleMandatoryField } from '../../../../common/utils/validation';
import { EntityName } from '../../../../model/entities/common';

interface FieldGroup {
  entity: EntityName;
  values?: Record<string, string>;
  section?: string;
}

const RequiredCustomFieldsNotice = ({ groups }: { groups: FieldGroup[] }) => {
  const types = useAppSelector(state => state.customFieldTypes.types);
  const missing = groups.flatMap(({ entity, values, section }) => {
    if (!values) return [];
    return (types?.[entity] || [])
      .filter(field => field.mandatory && validateSingleMandatoryField(values[field.fieldKey]))
      .map(field => (section ? `${field.name} (${section})` : field.name));
  });

  return missing.length ? (
    <Alert severity="info" role="status" sx={{ my: 1 }}>
      {$t('complete_required_fields', [missing.join(', ')])}
    </Alert>
  ) : null;
};

export default RequiredCustomFieldsNotice;
