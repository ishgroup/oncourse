/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';

export const requiredFieldProps = (label: string) => ({
  label: $t('required_field_label', [label]),
  missingValueMessage: $t('complete_required_field', [label]),
  required: true
});
