/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Course, EmailTemplate } from '@api/model';
import { State } from '../../../reducers/state';
import { MESSAGE_TEMPLATE_ENTITIES } from '../../automation/constants';

// the new-record screens a link of the onCourse Assistant prefills with values it drafted, as the server names them
export const NEW_COURSE_SCREEN = "new_course";
export const NEW_EMAIL_TEMPLATE_SCREEN = "new_email_template";

/**
 * The values a link prefilled the screen with, while the screen hasn't taken them yet: only for that screen.
 */
export const assistantPrefillValues = (state: State, screen: string): Record<string, string> => {
  const prefill = state.assistant?.prefill;
  return prefill?.screen === screen && prefill.values ? prefill.values : null;
};

const text = (value: string): string => (typeof value === "string" && value.trim() ? value : null);

/**
 * A new course with the values the link prefilled, on top of the screen's initial values. Only the fields the
 * assistant prefills are taken, as the course screen's own handlers would set them: a qualification also fills its
 * national code, title, level and field of education and makes the course VET; a traineeship satisfies its whole
 * qualification, as ticking Traineeship does.
 */
export const courseFromAssistant = (initial: Course, values: Record<string, string>): Course => {
  if (!values) {
    return initial;
  }
  const course: Course = { ...initial };
  if (text(values.name)) {
    course.name = values.name;
  }
  if (text(values.code)) {
    course.code = values.code;
  }
  if (values.isTraineeship === "true") {
    course.isTraineeship = true;
    course.isSufficientForQualification = true;
  }
  const qualificationId = Number(values.qualificationId);
  if (values.qualificationId && Number.isInteger(qualificationId) && qualificationId > 0) {
    course.qualificationId = qualificationId;
    course.qualNationalCode = text(values.qualNationalCode);
    course.qualTitle = text(values.qualTitle);
    course.qualLevel = text(values.qualLevel);
    course.fieldOfEducation = text(values.fieldOfEducation);
    course.isVET = true;
  }
  return course;
};

/**
 * A new email template with the values the link prefilled, on top of the screen's initial values. Only the fields the
 * assistant prefills are taken; the server checked that the subject and bodies hold no code.
 */
export const emailTemplateFromAssistant = (initial: EmailTemplate, values: Record<string, string>): EmailTemplate => {
  if (!values) {
    return initial;
  }
  const template: EmailTemplate = { ...initial };
  ["name", "keyCode", "subject", "plainBody", "body"].forEach(field => {
    if (text(values[field])) {
      template[field] = values[field];
    }
  });
  if ((MESSAGE_TEMPLATE_ENTITIES as readonly string[]).includes(values.entity)) {
    template.entity = values.entity;
  }
  if (values.type === "Email") {
    template.type = "Email";
  }
  return template;
};

/**
 * The fields of a new email template to change for the values the link prefilled, with their values: those that
 * differ from the screen's initial values. They are changed rather than initial values, as the screen saves only a
 * changed form, and the user saves the draft as it is.
 */
export const emailTemplateChanges = (
  initial: EmailTemplate,
  values: Record<string, string>
): { field: string, value: any }[] => {
  const prefilled = emailTemplateFromAssistant(initial, values);
  return Object.keys(prefilled)
    .filter(field => prefilled[field] !== initial[field])
    .map(field => ({ field, value: prefilled[field] }));
};
