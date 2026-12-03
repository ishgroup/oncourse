/*
 * Copyright ish group pty ltd 2023.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */
import React, { useMemo } from "react";
import { Field } from "redux-form";
import { COMMON_PLACEHOLDER } from "../../../../constants/Forms";
import { FormFieldWrapperProps } from "../../../../model/common/Fields";
import { validateSingleMandatoryField, validateTagsList } from "../../../utils/validation";
import FormFieldBase from "./FormFieldBase";

const FormField = React.forwardRef<any, FormFieldWrapperProps & { missingValueMessage?: string }>((props, ref) => {
  const {
    name,
    validate,
    type,
    missingValueMessage,
    ...rest
  } = props;

  const tags = type === "tags" ? props.tags : undefined;
  const required = type !== "stub" && type !== "color" && type !== "radio" ? props.required : false;

  const validateResolver = useMemo(() => {
    const result = [];
    if (required) {
      result.push(missingValueMessage
        ? value => validateSingleMandatoryField(value) && missingValueMessage
        : validateSingleMandatoryField);
    }
    if (validate) {
      result.push(validate);
    }
    if (type === "tags") {
      result.push(
        (value, allValues, formProps) => validateTagsList(tags || [], value, allValues, formProps, (type === "tags"
            ? props.validateEntity
            : null
        ))
      );
    }
    return result.length > 1 ? result : result.length ? result[0] : undefined;
  }, [validate, required, missingValueMessage, type, tags, type === "tags" && props.validateEntity]);

  return (
    <Field
      ref={ref as any}
      type={type}
      name={name}
      component={FormFieldBase}
      validate={validateResolver}
      placeholder={COMMON_PLACEHOLDER}
      {...rest}
    />
  );
});

export default FormField;
