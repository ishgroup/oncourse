/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { appendComponents, ParseScriptBody } from "../../../js/containers/automation/containers/scripts/utils";

jest.mock("../../../js/common/services/EntityService", () => ({
  __esModule: true,
  default: { getPlainRecords: jest.fn(() => Promise.resolve({ rows: [] })) }
}));

// The body the server renders for an automation the onCourse Assistant drafts from approved blocks (SST-263): the same
// as AutomationBlocksTest.GOLDEN_BODY on the server
const GOLDEN_BODY = "\nrecords = query {\n    entity \"Enrolment\"\n    query \"status is SUCCESS and courseClass.course.code is \\\"HLTAID011\\\"\"\n  }\n\n"
  + "\nfile = report {\n    keycode \"ish.onCourse.enrolmentReport\"\n\t\tfileName \"Enrolments\"\n    record records\n  }\n\n"
  + "\nmessage {\n    template \"ish.email.enrolmentConfirmation\"\n\t\tfrom \"office@example.edu\"\n\t\trecord records\n    attachment file\n  }\n\n"
  + "\nmessage {\n    to \"manager@example.edu\"\n\t\tsubject \"Weekly enrolments\"\n\t\tcontent \"\"\"Hello,\nthe enrolments of the week are attached.\"\"\"\n    attachment file\n  }\n\n";

// awkward but valid values: the same as AutomationScriptShapeTest.AWKWARD_BODY on the server (SST-264)
const AWKWARD_BODY = "\nrecords = query {\n    entity \"Contact\"\n    query \"email contains \\\"@example.edu\\\" and firstName is \\\"Zoë\\\"\"\n  }\n\n"
  + "\nmessage {\n    to \"ops+alerts@example.edu\"\n\t\tsubject \"Weekly report: 50% done (draft) #2\"\n"
  + "\t\tcontent \"\"\"Hi team,\n\n// not a comment\n/* nor this */ see https://example.edu/a?b=c&d=e\nCafé – 中文 ✓ 😀\"\"\"\n    attachment file\n  }\n\n";

describe("An automation the onCourse Assistant drafts", () => {
  it("opens as cards on the Automations screen, with no Groovy card and no imports", async () => {
    const parsed = await ParseScriptBody({
      name: "Weekly enrolments", status: "Installed but Disabled", trigger: { type: "Schedule" }, content: GOLDEN_BODY
    });

    expect(parsed.components.map(c => c.type)).toEqual(["Query", "Report", "Message", "Message"]);
    expect(parsed.components.some(c => c.type === "Script")).toBe(false);
    expect(parsed.imports).toBeNull();

    const [query, report, template, email] = parsed.components;
    expect(query).toMatchObject({
      entity: "Enrolment",
      query: "status is SUCCESS and courseClass.course.code is \"HLTAID011\"",
      queryClosureReturnValue: "records"
    });
    expect(report).toMatchObject({ keycode: "ish.onCourse.enrolmentReport", fileName: "Enrolments" });
    expect(template).toMatchObject({ template: "ish.email.enrolmentConfirmation", from: "office@example.edu" });
    expect(email).toMatchObject({ to: "manager@example.edu", subject: "Weekly enrolments" });
  });

  it("saves from its cards as the same body, byte for byte, so the server's guard of the assistant's automations accepts it (SST-264)", async () => {
    const parsed = await ParseScriptBody({
      name: "Weekly enrolments", status: "Installed but Disabled", trigger: { type: "Schedule" }, content: GOLDEN_BODY
    });

    // what the Automations screen sends when the automation is saved in the Cards view, e.g. to enable it
    expect(appendComponents(parsed as any, "Cards").content).toBe(GOLDEN_BODY);
  });

  it("with awkward but valid values opens as the same cards, with no Groovy card, and saves as the same body (SST-264)", async () => {
    const parsed = await ParseScriptBody({
      name: "Weekly report", status: "Installed but Disabled", trigger: { type: "On demand" }, content: AWKWARD_BODY
    });

    expect(parsed.components.map(c => c.type)).toEqual(["Query", "Message"]);
    expect(parsed.components[0]).toMatchObject({
      entity: "Contact", query: "email contains \"@example.edu\" and firstName is \"Zoë\""
    });
    expect(parsed.components[1]).toMatchObject({
      to: "ops+alerts@example.edu",
      subject: "Weekly report: 50% done (draft) #2",
      content: "Hi team,\n\n// not a comment\n/* nor this */ see https://example.edu/a?b=c&d=e\nCafé – 中文 ✓ 😀"
    });
    expect(appendComponents(parsed as any, "Cards").content).toBe(AWKWARD_BODY);
  });
});
