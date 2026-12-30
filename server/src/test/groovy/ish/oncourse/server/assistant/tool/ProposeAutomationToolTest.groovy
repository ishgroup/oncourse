/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.tool

import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

/**
 * The automation the assistant asks for, checked without the database: the name and description are free text that
 * may name a credential, e.g. "Password reset", but never hold one's value.
 */
@CompileStatic
class ProposeAutomationToolTest {

    private static Map<String, Object> input(String name, String description) {
        return [name       : name,
                description: description,
                trigger    : [type: 'On demand', entity: '', schedule: ''],
                blocks     : [[type: 'query', entity: 'Contact', query: 'email is "x"']]] as Map<String, Object>
    }

    /**
     * A template message after a report block would send the PDF of all the records to every record's contacts.
     */
    @Test
    void templateMessageAfterAReportIsRefused() {
        AutomationBlocks.Block query = new AutomationBlocks.Block(AutomationBlocks.QUERY, [entity: 'Enrolment', query: 'status is SUCCESS'])
        AutomationBlocks.Block report = new AutomationBlocks.Block(AutomationBlocks.REPORT, [keycode: 'ish.onCourse.enrolmentReport'])
        AutomationBlocks.Block template = new AutomationBlocks.Block(AutomationBlocks.MESSAGE, [template: 'ish.email.enrolmentConfirmation'])
        AutomationBlocks.Block email = new AutomationBlocks.Block(AutomationBlocks.MESSAGE, [to: 'a@example.edu', subject: 'S', content: 'C'])

        Assertions.assertEquals(ProposeAutomationTool.REPORT_TO_TEMPLATE, ProposeAutomationTool.reportToTemplateProblem([query, report, template]))
        Assertions.assertEquals(ProposeAutomationTool.REPORT_TO_TEMPLATE, ProposeAutomationTool.reportToTemplateProblem([query, report, email, template]))
        // before the report, or only plain emails after it (checked against the users at the proposal): fine
        Assertions.assertNull(ProposeAutomationTool.reportToTemplateProblem([query, template, report]))
        Assertions.assertNull(ProposeAutomationTool.reportToTemplateProblem([query, report, email]))
        // shown whole at Confirm
        Assertions.assertTrue(ProposeAutomationTool.REPORT_TO_TEMPLATE.length() <= 200)
        Assertions.assertTrue(ProposeAutomationTool.TO_OUTSIDE.length() <= 200)
        Assertions.assertTrue(ProposeAutomationTool.FROM_NOT_COLLEGE.length() <= 200)
        Assertions.assertTrue(ProposeAutomationTool.NO_COLLEGE_FROM.length() <= 200)
    }

    /**
     * A message without a from is sent from the college's email from address: the proposal names it (SST-264, B3).
     */
    @Test
    void messageWithoutAFromIsSentFromTheCollegeAddress() {
        AutomationBlocks.Block query = new AutomationBlocks.Block(AutomationBlocks.QUERY, [entity: 'Enrolment', query: 'status is SUCCESS'])
        AutomationBlocks.Block template = new AutomationBlocks.Block(AutomationBlocks.MESSAGE, [template: 'ish.email.enrolmentConfirmation'])
        AutomationBlocks.Block email = new AutomationBlocks.Block(AutomationBlocks.MESSAGE, [to: 'a@example.edu', subject: 'S', content: 'C'])
        AutomationBlocks.Block named = new AutomationBlocks.Block(AutomationBlocks.MESSAGE, [from: 'b@example.edu', to: 'a@example.edu', subject: 'S', content: 'C'])

        List<AutomationBlocks.Block> blocks = ProposeAutomationTool.withCollegeFrom([query, template, email, named], 'office@example.edu')

        Assertions.assertSame(query, blocks[0])
        Assertions.assertEquals('office@example.edu', blocks[1].get(AutomationBlocks.FROM))
        Assertions.assertEquals('office@example.edu', blocks[2].get(AutomationBlocks.FROM))
        Assertions.assertEquals(['from', 'to', 'subject', 'content'], blocks[2].fields.keySet().toList())
        // a from given stays, for the check to refuse unless it is the college's
        Assertions.assertSame(named, blocks[3])
        // no college address: nothing to name, and the check refuses every message
        Assertions.assertEquals([query, template], ProposeAutomationTool.withCollegeFrom([query, template], null))
    }

    @Test
    void nameAndDescriptionMayNameCredentials() {
        ProposeAutomationTool.Draft draft = ProposeAutomationTool.draft(input('Password reset reminders',
                'Emails a password reset reminder to the contacts without a login, with the API key page link.'))

        Assertions.assertEquals('Password reset reminders', draft.name)
    }

    @Test
    void nameAndDescriptionNeverHoldACredentialsValue() {
        [input('Sync AKIAABCDEFGHIJKLMNOP', ''),
         // a word with a value after it; the name can't hold "!"
         input('Temp password: Abc123', ''),
         input('Sync', 'Temp password: Abc123!'),
         input('Sync', 'The API key is x9f2'),
         input('Sync', 'Uses the key sk3a9f0c2b7e4d1a8b6c5d4e3f2a1b0c9d8e7f6 to sign in.'),
         input('Sync', '-----BEGIN PRIVATE KEY-----')].each { Map<String, Object> value ->
            AssistantToolException e = Assertions.assertThrows(AssistantToolException, { ProposeAutomationTool.draft(value) } as Executable)
            Assertions.assertEquals(AutomationBlocks.SECRET_REFUSED, e.message)
        }
    }

    /**
     * A template or a report fits records only when both entities are known and the same (SST-264): one without an
     * entity is refused; when the records aren't known nothing is compared, as the proposal warns of a block with no
     * records (SST-263).
     */
    @Test
    void templateOrReportFitsOnlyKnownSameRecords() {
        Assertions.assertTrue(ProposeAutomationTool.fitsRecords('Enrolment', 'enrolment'))
        Assertions.assertFalse(ProposeAutomationTool.fitsRecords('Enrolment', 'Contact'))
        Assertions.assertFalse(ProposeAutomationTool.fitsRecords('Enrolment', null))
        Assertions.assertFalse(ProposeAutomationTool.fitsRecords(null, 'Enrolment'))
        Assertions.assertFalse(ProposeAutomationTool.fitsRecords(' ', 'Enrolment'))
        Assertions.assertFalse(ProposeAutomationTool.fitsRecords('', ''))

        Assertions.assertNull(ProposeAutomationTool.recordsMismatch('email template', 'message', 'Enrolment', 'Enrolment'))
        Assertions.assertEquals('That email template isn\'t for any type of records. Choose one for Enrolment records, or ask the user.',
                ProposeAutomationTool.recordsMismatch('email template', 'message', null, 'Enrolment'))
        Assertions.assertEquals('That PDF report isn\'t for any type of records. Choose one for the records, or ask the user.',
                ProposeAutomationTool.recordsMismatch('PDF report', 'report block', ' ', null))
        Assertions.assertNull(ProposeAutomationTool.recordsMismatch('PDF report', 'report block', 'Enrolment', null))
        Assertions.assertEquals('That email template is for Enrolment records, but the message gets Contact records. ' +
                'Choose one for Contact records, or ask the user.',
                ProposeAutomationTool.recordsMismatch('email template', 'message', 'Enrolment', 'Contact'))
    }
}
