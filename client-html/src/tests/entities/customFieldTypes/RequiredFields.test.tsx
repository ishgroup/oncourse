/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen } from '@testing-library/react';
import React from 'react';
import FormField from '../../../js/common/components/form/formFields/FormField';
import { requiredFieldProps } from '../../../js/common/components/form/formFields/requiredFieldProps';
import RequiredCustomFieldsNotice from '../../../js/containers/entities/customFieldTypes/components/RequiredCustomFieldsNotice';

jest.mock('@t', () => {
  const translations = jest.requireActual('../../../../translate/translation_AU.json');
  return { __esModule: true, default: (key, [value]) => translations[key].replace(/\{\{.+\}\}/, value) };
});

jest.mock('../../../js/common/components/form/formFields/FormFieldBase', () => () => null);

jest.mock('redux-form', () => ({
  Field: ({ label, validate }) => (
    <>
      <span>{label}</span>
      <output aria-label="Blank value">{validate("")}</output>
      <output aria-label="Zero value">{validate(0)}</output>
    </>
  )
}));

jest.mock('../../../js/common/utils/hooks', () => ({
  useAppSelector: selector => selector({
    customFieldTypes: {
      types: {
        Contact: [
          { fieldKey: "portal", name: "Default portal", mandatory: true },
          { fieldKey: "internal", name: "Internal reference", mandatory: false },
          { fieldKey: "referral", name: "Referral source", mandatory: true }
        ]
      }
    }
  })
}));

it('marks required fields and explains a missing value with its field name', () => {
  render(<FormField type="text" name="code" {...requiredFieldProps("Code")} />);

  expect(screen.getByText("Code (required)")).toBeInTheDocument();
  expect(screen.getByLabelText("Blank value")).toHaveTextContent("Complete Code before saving.");
  expect(screen.getByLabelText("Zero value")).toBeEmptyDOMElement();
});

it('preserves the existing required message in other forms', () => {
  render(<FormField type="text" name="name" label="Name" required />);

  expect(screen.getByText("Name")).toBeInTheDocument();
  expect(screen.getByLabelText("Blank value")).toHaveTextContent("Field is mandatory");
});

it('shows a missing configured custom field in its section until a value is set', () => {
  const { rerender } = render(
    <RequiredCustomFieldsNotice groups={[{ entity: "Contact", section: "Contact", values: { referral: "Website" } }]} />
  );
  expect(screen.getByRole("status")).toHaveTextContent("Before saving, complete Default portal (Contact).");

  rerender(
    <RequiredCustomFieldsNotice
      groups={[{ entity: "Contact", section: "Contact", values: { portal: "staff", referral: "Website" } }]}
    />
  );
  expect(screen.queryByRole("status")).not.toBeInTheDocument();
});
