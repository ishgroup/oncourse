/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard, Course, EmailTemplate } from '@api/model';
import {
  assistantLinkOpened,
  clearAssistantPrefill,
  consumeAssistantPrefillValues
} from '../../js/containers/assistant/actions';
import { AssistantInitialState, assistantReducer } from '../../js/containers/assistant/reducers';
import {
  assistantPrefillValues,
  courseFromAssistant,
  DUPLICATE_CLASSES_SCREEN,
  duplicateFromAssistant,
  emailTemplateChanges,
  emailTemplateFromAssistant,
  NEW_COURSE_SCREEN,
  NEW_EMAIL_TEMPLATE_SCREEN
} from '../../js/containers/assistant/utils/prefillValues';
import { State } from '../../js/reducers/state';

const courseCard: AssistantCard = {
  type: "link",
  title: "Open a new traineeship: Fashion Design Traineeship",
  route: "/course/new",
  screen: "new_course",
  entity: "Course",
  prefilledFields: ["name", "isTraineeship", "qualificationId"],
  prefillValues: {
    name: "Fashion Design Traineeship",
    isTraineeship: "true",
    qualificationId: "1",
    qualNationalCode: "MST40519",
    qualTitle: "Fashion Design",
    qualLevel: "Certificate IV in",
    fieldOfEducation: "0303"
  }
};

const templateCard: AssistantCard = {
  type: "link",
  title: "Open a new email template: Class reminder",
  route: "/automation/email-template/new",
  screen: "new_email_template",
  prefilledFields: ["name", "keyCode", "entity", "subject", "plainBody", "body"],
  prefillValues: {
    name: "Class reminder",
    keyCode: "custom.class-reminder",
    entity: "Enrolment",
    type: "Email",
    subject: "Your class starts soon",
    plainBody: "Hi ${to.firstName}",
    body: "<p>Hi ${to.firstName}</p>"
  }
};

const initialCourse: Course = {
  id: null,
  name: null,
  code: null,
  isTraineeship: false,
  isSufficientForQualification: false,
  isVET: false,
  fieldOfEducation: null,
  reportableHours: 0
};

const initialTemplate: EmailTemplate = {
  name: null,
  keyCode: null,
  entity: null,
  subject: null,
  plainBody: "",
  body: null,
  type: null
};

const asState = (assistant): State => ({ assistant } as State);

describe("Screens prefilled with values the onCourse Assistant drafted", () => {
  it("keeps the values of the link opened until the screen takes them, and the marks until the user leaves", () => {
    const opened = assistantReducer(AssistantInitialState, assistantLinkOpened(courseCard));

    expect(opened.prefill).toEqual({
      pathname: "/course/new",
      screen: "new_course",
      fields: ["name", "isTraineeship", "qualificationId"],
      values: courseCard.prefillValues
    });

    const taken = assistantReducer(opened, consumeAssistantPrefillValues());
    expect(taken.prefill).toEqual({ pathname: "/course/new", screen: "new_course", fields: ["name", "isTraineeship", "qualificationId"] });
    // nothing left to take: the state stays as it is
    expect(assistantReducer(taken, consumeAssistantPrefillValues())).toBe(taken);

    expect(assistantReducer(opened, clearAssistantPrefill()).prefill).toBeNull();
  });

  it("gives the values only to the screen they are for", () => {
    const opened = assistantReducer(AssistantInitialState, assistantLinkOpened(courseCard));

    expect(assistantPrefillValues(asState(opened), NEW_COURSE_SCREEN)).toEqual(courseCard.prefillValues);
    expect(assistantPrefillValues(asState(opened), NEW_EMAIL_TEMPLATE_SCREEN)).toBeNull();
    expect(assistantPrefillValues(asState(assistantReducer(opened, consumeAssistantPrefillValues())), NEW_COURSE_SCREEN)).toBeNull();
    expect(assistantPrefillValues(asState(AssistantInitialState), NEW_COURSE_SCREEN)).toBeNull();
  });

  it("a later link replaces the values of the one before", () => {
    const first = assistantReducer(AssistantInitialState, assistantLinkOpened(courseCard));
    const second = assistantReducer(first, assistantLinkOpened({ ...courseCard, prefillValues: { name: "Other" } }));

    expect(second.prefill.values).toEqual({ name: "Other" });
  });

  it("a link followed again while its screen is shown gives the screen fresh values after it took the earlier ones", () => {
    const opened = assistantReducer(AssistantInitialState, assistantLinkOpened(templateCard));
    const taken = assistantReducer(opened, consumeAssistantPrefillValues());
    const again = assistantReducer(taken, assistantLinkOpened({
      ...templateCard,
      prefillValues: { ...templateCard.prefillValues, name: "Second reminder", keyCode: "custom.second-reminder" }
    }));

    expect(assistantPrefillValues(asState(again), NEW_EMAIL_TEMPLATE_SCREEN)).toEqual({
      ...templateCard.prefillValues, name: "Second reminder", keyCode: "custom.second-reminder"
    });
    // the screen is shown afresh for each link followed
    expect(again.linksOpened).toBe(taken.linksOpened + 1);
  });

  it("fills a new course as the course screen would", () => {
    expect(courseFromAssistant(initialCourse, courseCard.prefillValues)).toEqual({
      ...initialCourse,
      name: "Fashion Design Traineeship",
      isTraineeship: true,
      isSufficientForQualification: true,
      qualificationId: 1,
      qualNationalCode: "MST40519",
      qualTitle: "Fashion Design",
      qualLevel: "Certificate IV in",
      fieldOfEducation: "0303",
      isVET: true
    });
  });

  it("takes only the course fields the assistant prefills", () => {
    const course = courseFromAssistant(initialCourse, {
      name: "Plain course", code: "PC1", isTraineeship: "false", qualificationId: "abc", reportableHours: "999", id: "5"
    });

    expect(course).toEqual({ ...initialCourse, name: "Plain course", code: "PC1" });
    expect(courseFromAssistant(initialCourse, null)).toBe(initialCourse);
  });

  it("fills a new email template, with a known entity only", () => {
    expect(emailTemplateFromAssistant(initialTemplate, templateCard.prefillValues)).toEqual({
      ...initialTemplate,
      name: "Class reminder",
      keyCode: "custom.class-reminder",
      entity: "Enrolment",
      type: "Email",
      subject: "Your class starts soon",
      plainBody: "Hi ${to.firstName}",
      body: "<p>Hi ${to.firstName}</p>"
    });

    const other = emailTemplateFromAssistant(initialTemplate, { name: "X", entity: "SystemUser", type: "Sms", status: "Enabled" });
    expect(other).toEqual({ ...initialTemplate, name: "X" });
    expect(emailTemplateFromAssistant(initialTemplate, null)).toBe(initialTemplate);
  });

  it("changes the fields of a new email template that the values fill, from the initial values", () => {
    expect(emailTemplateChanges(initialTemplate, templateCard.prefillValues)).toEqual([
      { field: "name", value: "Class reminder" },
      { field: "keyCode", value: "custom.class-reminder" },
      { field: "entity", value: "Enrolment" },
      { field: "subject", value: "Your class starts soon" },
      { field: "plainBody", value: "Hi ${to.firstName}" },
      { field: "body", value: "<p>Hi ${to.firstName}</p>" },
      { field: "type", value: "Email" }
    ]);
    // a second draft starts from the initial values: nothing of the first one is kept
    expect(emailTemplateChanges(initialTemplate, { name: "Only a name" })).toEqual([{ field: "name", value: "Only a name" }]);
    expect(emailTemplateChanges(initialTemplate, null)).toEqual([]);
  });
});

describe("Duplicate dialog prefilled by the onCourse Assistant (A-02)", () => {
  const duplicateCard: AssistantCard = {
    type: "link",
    title: "Duplicate 3 classes, 84 days later",
    route: "/class?search=id+in+%281%2C+2%2C+3%29",
    screen: "duplicate_classes",
    entity: "CourseClass",
    prefilledFields: ["classIds", "daysTo", "copyTutors", "tutorRosterOverrides"],
    prefillValues: {
      classIds: "1,2,3",
      daysTo: "84",
      copyTutors: "false",
      tutorRosterOverrides: "false"
    }
  };

  it("keeps the values for the class list once the link opens", () => {
    const state = assistantReducer(AssistantInitialState, assistantLinkOpened(duplicateCard));

    expect(state.prefill.pathname).toBe("/class");
    expect(assistantPrefillValues({ assistant: state } as State, DUPLICATE_CLASSES_SCREEN)).toEqual(duplicateCard.prefillValues);
    expect(assistantPrefillValues({ assistant: state } as State, NEW_COURSE_SCREEN)).toBeNull();
  });

  it("takes the classes, the days and the parts left out", () => {
    expect(duplicateFromAssistant(duplicateCard.prefillValues)).toEqual({
      classIds: ["1", "2", "3"],
      daysTo: 84,
      options: { copyTutors: false, tutorRosterOverrides: false }
    });
  });

  it("takes no days when the classes have none to move, and no unknown fields", () => {
    expect(duplicateFromAssistant({ classIds: "7", courseId: "3", copyTutors: "true", daysTo: "x" })).toEqual({
      classIds: ["7"],
      daysTo: null,
      options: {}
    });
  });

  it("opens no dialog without valid classes, or with more than one card covers", () => {
    expect(duplicateFromAssistant(null)).toBeNull();
    expect(duplicateFromAssistant({ daysTo: "7" })).toBeNull();
    expect(duplicateFromAssistant({ classIds: "1,abc" })).toBeNull();
    expect(duplicateFromAssistant({ classIds: "" })).toBeNull();
    expect(duplicateFromAssistant({ classIds: Array.from({ length: 51 }, (v, i) => i + 1).join(",") })).toBeNull();
  });
});
