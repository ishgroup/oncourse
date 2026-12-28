/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  AssistantCard,
  AssistantChangeSetStatus,
  AssistantConversationMessage,
  AssistantFeedbackRequest,
  AssistantUsage
} from "@api/model";
import { parseJson, promiseResolve } from "../../MockAdapter";

export const MOCK_CONVERSATION_ID = "mock-conversation";

// the next steps a plain reply suggests, shown as chips under it
export const MOCK_SUGGESTIONS = ["Show classes starting next week", "What else can you do?"];

export const MOCK_REFUND_REPLY = "I can't issue refunds, but I've prefilled the refund screen for you to review.";

/**
 * The card the server sends for "Refund Invoice <number>", as in the SST-268 mock.
 */
export const mockRefundCard = (invoiceNumber: string): AssistantCard => ({
  type: "link",
  title: `Open refund for Invoice ${invoiceNumber}`,
  route: `/paymentOut/new?invoiceId=${invoiceNumber}`,
  screen: "refund",
  entity: "Invoice",
  entityId: Number(invoiceNumber),
  prefilledFields: ["payeeName", "invoices", "amount"]
});

export const MOCK_CANCEL_CLASS_REPLY = "Here's how to cancel HLTAID011-04. Cancelling notifies all 11 enrolled students.";

/**
 * The steps card the server sends for "How do I cancel a class?", as in the SST-274 mock.
 */
export const mockCancelClassSteps = (): AssistantCard => ({
  type: "steps",
  title: "Cancel a class",
  steps: [
    "Go to Classes and open HLTAID011-04 (Sat 19 Dec).",
    "Click Cancel class in the cogwheel menu.",
    "Choose a refund or a transfer for the 11 enrolled students.",
    "Click Confirm cancellation."
  ],
  helpUrl: "https://ishoncourse.readme.io/docs/cancelling-a-class",
  helpTitle: "Cancelling a Class",
  helpRelease: "124.2",
  docsAvailable: true,
  // the mock pretends it could do it, so the dev server shows "Do it for me"
  canDoForUser: true,
  prefilledFields: []
});

export const MOCK_OPEN_PREFERENCES_REPLY = "Here's how to open Preferences.";

// steps the assistant can only explain: it can't open screens, so no "Do it for me"
export const mockOpenPreferencesSteps = (): AssistantCard => ({
  type: "steps",
  title: "Open Preferences",
  steps: [
    "Type Preferences into the dashboard search bar.",
    "Open the Preferences screen from the result."
  ],
  helpUrl: "https://ishoncourse.readme.io/docs/setting-your-general-preferences",
  helpTitle: "Setting your General Preferences",
  helpRelease: "124.2",
  docsAvailable: true,
  canDoForUser: false,
  prefilledFields: []
});

export const MOCK_REFUSAL_REPLY = "I can't delete classes: you can, with the Class: Delete access right.";

/**
 * The refusal card the server sends for "Delete class <code>".
 */
export const mockDeleteClassRefusal = (): AssistantCard => ({
  type: "refusal",
  title: "Delete a class",
  reason: "I never delete records: deleting can't be undone, so a person must do it.",
  accessRight: "Class: Delete",
  accessRightStatus: "known",
  roles: ["Registrar"],
  steps: [
    "Go to Classes and select the class.",
    "Choose Delete record from the cogwheel menu.",
    "Click Delete to confirm."
  ],
  helpUrl: "https://ishoncourse.readme.io/docs/classes",
  helpTitle: "Classes",
  helpRelease: "124.2",
  docsAvailable: true,
  prefilledFields: []
});

export const MOCK_DRAFT_REPLY = "Here's a draft. Nothing was sent: copy it into a message and send it yourself.";

/**
 * The draft card the server sends for "Email the students of <class code>".
 */
export const mockDraftMessage = (classCode: string): AssistantCard => ({
  type: "draft",
  title: `Students enrolled in ${classCode}`,
  recipients: `Students enrolled in ${classCode}`,
  subject: `${classCode}: class time change`,
  body: `Hi [first name],\n\nYour ${classCode} class now starts at 9:30am.\n\nThanks`,
  prefilledFields: []
});

export const MOCK_STUDENT_QUESTION_REPLY = "I found 2 students named Jane Smith. Which one?";

export const MOCK_STUDENT_REPLY = "Jane Smith has 3 enrolments; $120.00 is still owing for Excel Basics.";

/**
 * The choices card the server sends for "Show me Jane Smith's enrolments", as in the SST-266 mock.
 */
export const mockStudentChoices = (): AssistantCard => ({
  type: "choices",
  title: "Which student?",
  choices: [
    { label: "Jane Smith · b. 1992 · Parramatta", message: "Jane Smith · b. 1992 · Parramatta (contact 1)" },
    { label: "Jane Smith · b. 1978 · Sydney", message: "Jane Smith · b. 1978 · Sydney (contact 2)" }
  ],
  prefilledFields: []
});

/**
 * The table card the server sends for the Jane Smith chosen, as in the SST-266 mock.
 */
export const mockStudentTable = (): AssistantCard => ({
  type: "table",
  title: "Jane Smith · 1992",
  columns: ["Class", "Date", "Status", "Paid", "Result"],
  rows: [
    ["Provide First Aid (HLTAID011-4)", "19 Dec 2026", "Active", "Paid", ""],
    ["Excel Basics (EXCEL-2)", "20 Dec 2026", "Active", "$120.00 owing", ""],
    ["WHS Induction (WHS-1)", "10 Aug 2026", "Active", "Paid", "Competency achieved/pass"]
  ],
  source: "Jane Smith contact record",
  asOf: "2026-11-18T10:42:00+11:00",
  prefilledFields: []
});

export const MOCK_ASSISTANT_USAGE: AssistantUsage = {
  currency: "USD",
  thisMonth: {
    month: "2026-12",
    replies: 120,
    failedReplies: 1,
    activeUsers: 4,
    modelCalls: 310,
    toolCalls: 190,
    inputTokens: 620000,
    outputTokens: 74000,
    cacheReadTokens: 1240000,
    cacheWriteTokens: 31000,
    estimatedCost: 2.4644,
    helpfulFeedback: 9,
    unhelpfulFeedback: 2
  },
  lastMonth: {
    month: "2026-11",
    replies: 0,
    failedReplies: 0,
    activeUsers: 0,
    modelCalls: 0,
    toolCalls: 0,
    inputTokens: 0,
    outputTokens: 0,
    cacheReadTokens: 0,
    cacheWriteTokens: 0,
    estimatedCost: 0,
    helpfulFeedback: 0,
    unhelpfulFeedback: 0
  },
  weeklyActiveUsers: [
    { weekStart: "2026-11-23", activeUsers: 2 },
    { weekStart: "2026-11-30", activeUsers: 3 }
  ]
};

export const MOCK_CONFLICTS_REPLY = "There are 3 conflicts in December 2026: 1 room double-booking, 1 tutor rostered "
  + "twice and 1 session on a college holiday. Source: onCourse timetable, as of 4 Dec 2026 9:00am.";

/**
 * The conflicts card the server sends for "Check conflicts for all December classes".
 */
export const mockDecemberConflicts = (): AssistantCard => ({
  type: "conflicts",
  title: "Conflicts in December 2026",
  conflictCount: 3,
  fromDate: "2026-12-01",
  toDate: "2026-12-31",
  conflicts: [
    {
      type: "room",
      date: "2026-12-02",
      name: "Room S1",
      sessions: [
        {
          classId: 1, classCode: "HLTAID011-03", route: "/class/1", start: "10:00", end: "12:00", roomName: "Room S1"
        },
        {
          classId: 2, classCode: "BSBWHS-01", route: "/class/2", start: "11:00", end: "13:00", roomName: "Room S1"
        }
      ]
    },
    {
      type: "tutor",
      date: "2026-12-02",
      name: "John Smith",
      sessions: [
        {
          classId: 1, classCode: "HLTAID011-03", route: "/class/1", start: "10:00", end: "12:00", roomName: "Room S1"
        },
        {
          classId: 3, classCode: "HLTAID011-04", route: "/class/3", start: "11:30", end: "13:00", roomName: "Room S2"
        }
      ]
    },
    {
      type: "holiday",
      date: "2026-12-25",
      name: "Christmas Day",
      sessions: [
        {
          classId: 2, classCode: "BSBWHS-01", route: "/class/2", start: "09:00", end: "12:00", roomName: "Room S2"
        }
      ]
    }
  ],
  prefilledFields: []
});

export const MOCK_SCHEDULE_REPLY = "I've proposed 4 Saturday sessions of HLTAID011 at Sydney campus, 5 Dec 2026 to 9 Jan "
  + "2027. 26 Dec and 2 Jan are holidays, so session 4 moved to Sat 9 Jan, and on Sat 19 Dec Room 2 and the tutor are "
  + "booked, so that session has another room and tutor. Nothing was created. Source: onCourse timetable, as of 4 Dec "
  + "2026 9:00am.";

/**
 * The schedule card the server sends for "Schedule HLTAID011 in Sydney, Room 2, 9:00am-4:30pm, 4 Saturdays from 5 Dec,
 * 12 places".
 */
export const mockSchedule = (): AssistantCard => ({
  type: "schedule",
  title: "Proposed schedule: HLTAID011 Provide First Aid",
  entity: "Course",
  entityId: 5,
  schedule: {
    courseId: 5,
    courseCode: "HLTAID011",
    courseName: "Provide First Aid",
    places: 12,
    siteName: "Sydney campus",
    timeZone: "Australia/Sydney",
    sessions: [
      {
        sessionNumber: 1, date: "2026-12-05", start: "09:00", end: "16:30", roomId: 2, roomName: "Room 2", tutorContactId: 10,
        tutorName: "Jaya Patel", changed: false, unresolved: false
      },
      {
        sessionNumber: 2, date: "2026-12-12", start: "09:00", end: "16:30", roomId: 2, roomName: "Room 2", tutorContactId: 10,
        tutorName: "Jaya Patel", changed: false, unresolved: false
      },
      {
        sessionNumber: 3, date: "2026-12-19", start: "09:00", end: "16:30", roomId: 3, roomName: "Room 3", tutorContactId: 11,
        tutorName: "Minh Nguyen", changed: true, unresolved: false
      },
      {
        sessionNumber: 4, date: "2027-01-09", start: "09:00", end: "16:30", roomId: 2, roomName: "Room 2", tutorContactId: 10,
        tutorName: "Jaya Patel", changed: true, unresolved: false
      }
    ],
    changes: [
      "Sat 19 Dec: Room 2 is booked by HLTAID011-03 (09:00–12:00) → Room 3",
      "Sat 19 Dec: Jaya Patel is rostered on BSBWHS-01 (13:00–16:00) → Minh Nguyen",
      "Sat 26 Dec is a public holiday (Boxing Day, NSW) → session 4 moved to Sat 2 Jan",
      "Sat 2 Jan is a college holiday (Summer closedown) → session 4 moved to Sat 9 Jan"
    ],
    unresolvedCount: 0,
    conflictCount: 4,
    conflicts: [
      {
        type: "room",
        date: "2026-12-19",
        name: "Room 2",
        sessions: [{
          classId: 1, classCode: "HLTAID011-03", route: "/class/1", start: "09:00", end: "12:00", roomName: "Room 2"
        }]
      },
      {
        type: "tutor",
        date: "2026-12-19",
        name: "Jaya Patel",
        sessions: [{
          classId: 2, classCode: "BSBWHS-01", route: "/class/2", start: "13:00", end: "16:00", roomName: "Room 5"
        }]
      },
      {
        type: "holiday", date: "2026-12-26", name: "Boxing Day (NSW public holiday)", sessions: []
      },
      {
        type: "holiday", date: "2027-01-02", name: "Summer closedown", sessions: []
      }
    ]
  },
  prefilledFields: []
});

// the status of a change set, for Check again: tests replace this handler by giving the same matcher
export const MOCK_CHANGE_SET_STATUS_URL = /\/v1\/assistant\/changeSet\/[^/]+$/;

export const MOCK_FEE_REPLY = "I've proposed the new fee on the card below. Nothing changes until you confirm it.";

/**
 * The review card the server sends for "Change the fee of <class> to <fee>", when the server allows data changes.
 */
export const mockFeeReview = (classCode: string, fee: string, changeSetId: string): AssistantCard => ({
  type: "review",
  title: `Change the fee of ${classCode} Basic computer skills to ${fee}`,
  changeSetId,
  changes: [{
    entity: "CourseClass",
    entityId: 1,
    record: `${classCode} Basic computer skills`,
    field: "Fee (inc tax)",
    before: "220.00",
    after: fee
  }],
  notAffected: [
    "The 3 existing enrolments and their invoices keep the fees the students were charged.",
    "Discounts and the other budget items of the classes."
  ],
  warnings: [],
  sideEffects: ["The website lists this class: it will show the new fee."],
  sideEffectTypes: ["website"],
  problems: [],
  canConfirm: true,
  status: "proposed",
  canUndo: false,
  notUndoable: [
    "Undo gives the classes their old fee back, but enrolments made at the new fee before the undo keep the fee they were charged, and their invoices."
  ],
  prefilledFields: []
});

export const MOCK_AUTOMATION_REPLY = "I've proposed the automation on the card below. It is saved disabled once you "
  + "confirm it, and you enable it yourself on the Automations screen.";

/**
 * The card the server sends for a new automation (SST-263): built from approved blocks, saved disabled, no Undo.
 */
export const mockAutomationReview = (changeSetId: string): AssistantCard => {
  const record = "Automation \"Weekly enrolment confirmations\"";
  const row = (field: string, after: string) => ({ entity: "Script", record, field, after });
  return {
    type: "review",
    title: "Save the automation \"Weekly enrolment confirmations\", disabled",
    changeSetId,
    changes: [
      row("Name", "Weekly enrolment confirmations"),
      row("Trigger", "Schedule: Weekly (Monday about 7am)"),
      row("Block 1: Query", "Enrolment records where createdOn last week"),
      row("Block 2: Message", "Email template ish.email.enrolmentConfirmation to the records"),
      row("Status", "Installed but disabled")
    ],
    notAffected: [
      "Nothing runs now: the automation is saved disabled. Someone whose role allows editing automations enables it "
      + "on the Automations screen.",
      "No records change: it only saves the automation.",
      "Your other automations."
    ],
    warnings: [
      "Once enabled, it sends emails every time it runs: check who receives them before enabling it.",
      "Once enabled, it runs weekly (monday about 7am)."
    ],
    sideEffects: [],
    problems: [],
    canConfirm: true,
    status: "proposed",
    canUndo: false,
    notUndoable: ["Undo isn't offered: to remove the automation, delete it yourself on the Automations screen."],
    prefilledFields: []
  };
};

export function AssistantApiMock() {
  // the conversation of the logged in user, kept like on the server until it is restarted
  let conversationId: string = null;
  let messages: AssistantConversationMessage[] = [];
  let replyId = 0;
  // the feedback the server got, by reply
  const feedback: { [replyId: number]: AssistantFeedbackRequest } = {};
  // the change sets proposed on review cards, by id
  const changeSets: { [changeSetId: string]: AssistantChangeSetStatus } = {};

  this.api.onPost("/v1/assistant/message").reply(config => {
    const { conversationId: continued, text } = parseJson(config.data);
    // an unknown conversation starts a new one
    if (continued !== conversationId) {
      messages = [];
    }
    conversationId = continued || MOCK_CONVERSATION_ID;
    const refund = /^refund invoice (\d+)$/i.exec(text?.trim() || "");
    const howTo = /^how do i cancel a class\??$/i.test(text?.trim() || "");
    const openPreferences = /^how do i open preferences\??$/i.test(text?.trim() || "");
    const deleteClass = /^delete class \S+$/i.test(text?.trim() || "");
    const email = /^email the students of (\S+)$/i.exec(text?.trim() || "");
    const student = /^show me jane smith'?s enrolments\??$/i.test(text?.trim() || "");
    const studentChosen = /\(contact \d+\)$/.test(text?.trim() || "");
    const conflicts = /^check conflicts for all december classes$/i.test(text?.trim() || "");
    const schedule = /^schedule hltaid011 in sydney/i.test(text?.trim() || "");
    const fee = /^change the fee of (\S+) to \$?(\d+(?:\.\d{1,2})?)$/i.exec(text?.trim() || "");
    const automation = /^every monday,? email the enrolment confirmation/i.test(text?.trim() || "");
    let reply = `Mock reply to: ${text}`;
    let cards: AssistantCard[] = [];
    if (refund) {
      reply = MOCK_REFUND_REPLY;
      cards = [mockRefundCard(refund[1])];
    } else if (howTo) {
      reply = MOCK_CANCEL_CLASS_REPLY;
      cards = [mockCancelClassSteps()];
    } else if (openPreferences) {
      reply = MOCK_OPEN_PREFERENCES_REPLY;
      cards = [mockOpenPreferencesSteps()];
    } else if (deleteClass) {
      reply = MOCK_REFUSAL_REPLY;
      cards = [mockDeleteClassRefusal()];
    } else if (email) {
      reply = MOCK_DRAFT_REPLY;
      cards = [mockDraftMessage(email[1])];
    } else if (student) {
      reply = MOCK_STUDENT_QUESTION_REPLY;
      cards = [mockStudentChoices()];
    } else if (studentChosen) {
      reply = MOCK_STUDENT_REPLY;
      cards = [mockStudentTable()];
    } else if (conflicts) {
      reply = MOCK_CONFLICTS_REPLY;
      cards = [mockDecemberConflicts()];
    } else if (schedule) {
      reply = MOCK_SCHEDULE_REPLY;
      cards = [mockSchedule()];
    } else if (fee) {
      const changeSetId = `mock-change-set-${replyId + 1}`;
      changeSets[changeSetId] = "proposed";
      reply = MOCK_FEE_REPLY;
      cards = [mockFeeReview(fee[1], Number(fee[2]).toFixed(2), changeSetId)];
    } else if (automation) {
      const changeSetId = `mock-change-set-${replyId + 1}`;
      changeSets[changeSetId] = "proposed";
      reply = MOCK_AUTOMATION_REPLY;
      cards = [mockAutomationReview(changeSetId)];
    }
    replyId++;
    // a plain reply suggests next steps, shown as chips under it
    const suggestions = cards.length ? [] : MOCK_SUGGESTIONS;
    const answer = {
      text: reply, replyId, ...cards.length ? { cards } : {}, ...suggestions.length ? { suggestions } : {}
    };
    messages = [...messages, { role: "user", text }, { role: "assistant", ...answer }];

    return promiseResolve(config, { conversationId, ...answer });
  });

  this.api.onGet("/v1/assistant/conversation").reply(config => promiseResolve(
    config,
    conversationId ? { conversationId, messages } : { messages: [] }
  ));

  this.api.onDelete("/v1/assistant/conversation").reply(config => {
    conversationId = null;
    messages = [];
    return promiseResolve(config);
  });

  this.api.onPost("/v1/assistant/feedback").reply(config => {
    const request: AssistantFeedbackRequest = parseJson(config.data);
    feedback[request.replyId] = request;
    return promiseResolve(config);
  });

  this.api.onGet("/v1/assistant/feedback").reply(config => promiseResolve(
    config,
    Object.values(feedback).map(item => ({ replyId: item.replyId, rating: item.rating, comment: item.comment }))
  ));

  this.api.onGet("/v1/assistant/usage").reply(config => promiseResolve(config, MOCK_ASSISTANT_USAGE));

  const decide = (config, status: AssistantChangeSetStatus) => {
    const { changeSetId } = parseJson(config.data);
    if (!changeSets[changeSetId]) {
      return [404, { errorMessage: "This proposal of the onCourse Assistant has expired. Ask it again." }];
    }
    if (changeSets[changeSetId] !== "proposed") {
      return [409, { changeSetId, status: changeSets[changeSetId], errorMessage: "This proposal is no longer waiting to be confirmed." }];
    }
    changeSets[changeSetId] = status;
    return promiseResolve(config, { changeSetId, status, canUndo: status === "applied" });
  };

  const undo = config => {
    const { changeSetId } = parseJson(config.data);
    if (!changeSets[changeSetId]) {
      return [404, { errorMessage: "This proposal of the onCourse Assistant has expired. Ask it again." }];
    }
    if (changeSets[changeSetId] !== "applied") {
      return [409, {
        changeSetId,
        status: changeSets[changeSetId],
        errorMessage: changeSets[changeSetId] === "undone"
          ? "This change was undone already."
          : "Only a change that was made can be undone, and this one wasn't.",
        canUndo: false
      }];
    }
    changeSets[changeSetId] = "undone";
    return promiseResolve(config, { changeSetId, status: "undone", canUndo: false });
  };

  this.api.onGet(MOCK_CHANGE_SET_STATUS_URL).reply(config => {
    const changeSetId = decodeURIComponent(config.url.split("/").pop());
    return changeSets[changeSetId]
      ? promiseResolve(config, { changeSetId, status: changeSets[changeSetId] })
      : [404, { errorMessage: "This proposal of the onCourse Assistant has expired. Ask it again." }];
  });

  this.api.onPost("/v1/assistant/changeSet/confirm").reply(config => decide(config, "applied"));

  this.api.onPost("/v1/assistant/changeSet/cancel").reply(config => decide(config, "cancelled"));

  this.api.onPost("/v1/assistant/changeSet/undo").reply(config => undo(config));
}
