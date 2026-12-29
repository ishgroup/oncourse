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
// the class list with the Duplicate dialog prefilled
export const DUPLICATE_CLASSES_SCREEN = "duplicate_classes";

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

// the most classes one card of the assistant covers (L-10)
export const MAX_DUPLICATED_CLASSES = 50;

// parts of the classes the Duplicate dialog copies that a link may untick, by the name of the dialog's field
export const DUPLICATE_OPTION_FIELDS = [
  "copyTutors",
  "tutorRosterOverrides",
  "copySitesAndRooms",
  "copyCosts",
  "copyTrainingPlans",
  "applyDiscounts",
  "copyVetData",
  "copyAssessments",
  "copyNotes"
] as const;

export interface AssistantDuplicatePrefill {
  // ids of the classes to copy, as the dialog's selection
  classIds: string[];
  // how many days later the copies run, or null when the classes have no sessions to move
  daysTo: number | null;
  // the parts the user asked not to copy, unticked
  options: Partial<Record<typeof DUPLICATE_OPTION_FIELDS[number], boolean>>;
}

/**
 * The Duplicate dialog of the classes a link prefilled, or null if the values don't name the classes. Only the fields
 * the assistant prefills are taken: the classes, the days and the parts left out.
 */
export const duplicateFromAssistant = (values: Record<string, string>): AssistantDuplicatePrefill => {
  if (!values || typeof values.classIds !== "string") {
    return null;
  }
  const classIds = values.classIds.split(",").map(id => id.trim());
  if (!classIds.length || classIds.length > MAX_DUPLICATED_CLASSES || !classIds.every(id => /^[1-9]\d{0,17}$/.test(id))) {
    return null;
  }
  const days = Number(values.daysTo);
  const options: AssistantDuplicatePrefill["options"] = {};
  DUPLICATE_OPTION_FIELDS.forEach(field => {
    if (values[field] === "false") {
      options[field] = false;
    }
  });
  return {
    classIds,
    daysTo: values.daysTo && Number.isInteger(days) && days !== 0 ? days : null,
    options
  };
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
