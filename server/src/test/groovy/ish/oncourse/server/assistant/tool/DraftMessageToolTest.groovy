/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.tool

import groovy.json.JsonSlurper
import groovy.transform.CompileStatic
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.assistant.AssistantConversationService
import ish.oncourse.server.assistant.AssistantToolLoop
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.permission.PermissionCheckingResult
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import java.lang.reflect.Constructor
import java.util.concurrent.TimeUnit

import static org.mockito.ArgumentMatchers.anyString
import static org.mockito.Mockito.mock
import static org.mockito.Mockito.verify
import static org.mockito.Mockito.verifyNoMoreInteractions
import static org.mockito.Mockito.when

/**
 * draft_message: a request to message students gets a draft card the user copies; nothing is sent and the send
 * message window never opens. Without Bedrock and without a database.
 */
@CompileStatic
class DraftMessageToolTest {

    static final String BODY = 'Hi [first name],\n\nYour HLTAID011-04 class on Sat 19 Dec now starts at 9:30am in Room 2.\n\nThanks'

    private final PreferenceController preferences = mock(PreferenceController)
    private final IPermissionService permissions = permissions()

    private static IPermissionService permissions() {
        IPermissionService permissions = mock(IPermissionService)
        when(permissions.hasAccess(anyString(), anyString())).thenReturn(new PermissionCheckingResult(true))
        return permissions
    }

    private DraftMessageTool tool(boolean studentDataAllowed = false) {
        when(preferences.assistantStudentDataAllowed).thenReturn(studentDataAllowed)
        return new DraftMessageTool(preferences)
    }

    private AssistantToolExecutor executor(AssistantTool... tools) {
        return new AssistantToolExecutor(permissions, preferences, null, new AssistantToolRegistry(tools.toList()))
    }

    static Map<String, Object> input(Object recipients, Object subject, Object body) {
        return [recipients: recipients, subject: subject, body: body] as Map<String, Object>
    }

    @Test
    void guidanceToolWithAStrictSchema() {
        DraftMessageTool tool = tool()

        Assertions.assertEquals('draft_message', tool.name)
        Assertions.assertEquals(AssistantToolKind.GUIDANCE, tool.kind)
        Assertions.assertTrue(tool.kind.allowedInGuidanceOnly)
        Assertions.assertTrue(tool.pilotAllowed)
        Assertions.assertFalse(tool.returnsStudentData)
        Assertions.assertEquals(ToolDataAccess.NONE, tool.dataAccess(input('Students', '', BODY)))
        Assertions.assertEquals(['recipients', 'subject', 'body'], AssistantToolRegistry.definition(tool).required)
        Assertions.assertTrue(tool.description.contains('It never sends anything and never opens the send message window'))
    }

    /**
     * The tool can't send: it uses the permission of messaging the assistant, and needs nothing but the student data
     * setting, no messaging service.
     */
    @Test
    void draftToolNeverTouchesMessaging() {
        DraftMessageTool tool = tool()
        Assertions.assertEquals('/v1/assistant/message', tool.apiPath)
        Assertions.assertEquals([:], tool.apiQuery(input('Students', '', BODY)))
        Constructor[] constructors = DraftMessageTool.declaredConstructors
        Assertions.assertEquals(1, constructors.length)
        Assertions.assertArrayEquals([PreferenceController] as Class[], constructors[0].parameterTypes)
        // the send message window and its operations are deny-listed for every tool and link
        Assertions.assertEquals(AssistantDenyList.MESSAGES, AssistantDenyList.denied('/v1/list/option/message', 'POST', [:]))
        Assertions.assertEquals(AssistantDenyList.MESSAGES, AssistantDenyList.deniedLink('/v1/list/option/message', 'POST'))

        List<AssistantCard> cards = []
        ModelToolResult result = executor(tool).execute(new ModelToolCall('toolu_1', DraftMessageTool.NAME,
                input('Students enrolled in HLTAID011-04', 'Class time change', BODY)), false, new AssistantToolExecutor.RoleCache(), cards)

        Assertions.assertFalse(result.error, result.content)
        // the only operation checked is messaging the assistant
        verify(permissions).hasAccess('/a/v1/assistant/message', 'POST')
        verifyNoMoreInteractions(permissions)
    }

    @Test
    void draftCardWithTheMessage() {
        List<AssistantCard> cards = []
        ModelToolResult result = executor(tool()).execute(new ModelToolCall('toolu_1', DraftMessageTool.NAME,
                input(' Students enrolled in HLTAID011-04 ', ' Class time change ', " ${BODY} ".toString())), false,
                new AssistantToolExecutor.RoleCache(), cards)

        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertTrue(card.draftCard)
        Assertions.assertEquals(AssistantCard.DRAFT, card.type)
        Assertions.assertEquals('Students enrolled in HLTAID011-04', card.recipients)
        Assertions.assertEquals('Class time change', card.subject)
        Assertions.assertEquals(BODY, card.body)
        Assertions.assertNull(card.route)
        Assertions.assertEquals([], card.steps)
        // the log never gets the draft
        Assertions.assertEquals('AssistantCard{draft}', card.toString())

        // the model is told what was shown and that nothing was sent, not the draft again
        String json = result.content.substring(result.content.indexOf(AssistantToolExecutor.DATA_START) + AssistantToolExecutor.DATA_START.length(),
                result.content.indexOf(AssistantToolExecutor.DATA_END))
        Map data = new JsonSlurper().parseText(json) as Map
        Assertions.assertEquals(false, data.sent)
        Assertions.assertTrue((data.shown as String).contains('Nothing was sent'))
        Assertions.assertFalse(json.contains('9:30am'), json)

        // an SMS has no subject
        AssistantCard sms = (tool().run(input('Students', '', 'Class starts at 9:30am.')) as AssistantLink).card
        Assertions.assertNull(sms.subject)
    }

    @Test
    void invalidInputIsExplainedWithoutQuotingIt() {
        DraftMessageTool tool = tool()

        Assertions.assertNull(tool.invalidInput(input('Students', '', BODY)))
        Assertions.assertTrue(tool.invalidInput(input(' ', '', BODY)).startsWith('Give the recipients'))
        Assertions.assertTrue(tool.invalidInput(input('x' * 201, '', BODY)).startsWith('The recipients are too long'))
        Assertions.assertTrue(tool.invalidInput(input('Students', 42, BODY)).startsWith('The subject must be text'))
        Assertions.assertTrue(tool.invalidInput(input('Students', 'x' * 201, BODY)).startsWith('The subject is too long'))
        Assertions.assertTrue(tool.invalidInput(input('Students', '', ' ')).startsWith('Give the body'))
        Assertions.assertTrue(tool.invalidInput(input('Students', '', 'x' * 3001)).startsWith('The body is too long'))
        Assertions.assertEquals('Write the draft as plain text, without markdown.',
                tool.invalidInput(input('Students', '', 'Your class is **cancelled**.')))
    }

    /**
     * Phone numbers as they are written, and email addresses, also inside longer runs of digits or right after a word.
     * +1 (555) 123-4567 counts although 555 isn't an area code in use: an international number of a possible length is
     * enough
     */
    static final List<String> CONTACT_DETAILS = [
            'Call 0412 345 678.', 'Call 0412345678 now', 'Call 0412-345-678', 'Call 0412.345.678', '+61 412 345 678',
            '04 1234 5678', '0412 345678', '+61 4 1234 5678', 'tel:0412345678', 'Mixed separators 0412 345-678',
            'Ring (02) 9999 0000', 'Ring 02 9999 0000, thanks', 'Ring 02-9999-0000', '02 9999-0000', 'Call +61 2 9999 0000',
            '(02) 9876 5432 ext 12', 'Call 1300 123 456', '1300 123-456', 'Call 1800 123 456', 'Call 13 14 50',
            '+44 20 7946 0958', '+1 (212) 555-0123', '0412345678 9', 'Write to ann@example.test',
            'Call 0412 345 678 2 days before', 'Call +44 20 7946 0958 2 days before', 'Ref 13 0412 345 678', '0412 345 6789',
            'Mob0412 345 678 2', 'ph-0412 345 678 2 days', '+1 (555) 123-4567', 'ann.lee@example.com.au',
    ].asImmutable()

    /**
     * Dates, times, codes, amounts, ABNs, scores and invoice numbers, which aren't contact details
     */
    static final List<String> NOT_CONTACT_DETAILS = [
            'Scores 0 1 2 3 4 5 6 7 8 9', '13 students in 2 classes', 'Sat 19 Dec 2026 at 9:30am', '$1,234.56',
            'ABN 51 824 753 556', 'HLTAID011-04', 'INV-0045123', 'Class on 2026-12-04', 'Class on 04/12/2026',
            'Class on 04.12.2026', 'It costs $0.50 a page', 'It costs $1,195.00', 'Invoice 304', 'Invoice 00012345',
            'HLTAID011-04 from 09:30-17:00', '+1 23 45', 'BSB30120 and CHC33015', 'Room A1 at 9',
            // not email addresses
            'a@b.-', 'a@b..c', 'a@b..cc', 'See you @ 9',
    ].asImmutable()

    /**
     * Flagged by design, with the valid number each contains: the check is privacy-first, so text that contains a
     * valid AU number counts as contact details, and the model rewrites it with a placeholder
     */
    static final Map<String, String> FLAGGED_BY_DESIGN = [
            'Class 13 2026'                : '13 2026, a 13 number',
            'Invoice 130456'               : '13 0456, a 13 number',
            'Class on 04.12.2026 10:00'    : '0412 202 610, a mobile number',
            '13 12 2026'                   : '13 1220, a 13 number',
            'Reference 2026 1204 0000 0001': '2026 1204 0, i.e. (02) 0261 2040, a landline number',
            'Enrolments 1234 5678 90'      : '2345 6789 0, i.e. (02) 3456 7890, a landline number',
    ].asImmutable() as Map<String, String>

    @Test
    void contactDetailsByFormat() {
        CONTACT_DETAILS.each { String text ->
            Assertions.assertTrue(DraftMessageTool.hasContactDetails(text), text)
        }
        NOT_CONTACT_DETAILS.each { String text ->
            Assertions.assertFalse(DraftMessageTool.hasContactDetails(text), text)
        }
        FLAGGED_BY_DESIGN.each { String text, String number ->
            Assertions.assertTrue(DraftMessageTool.hasContactDetails(text), "${text}: contains ${number}".toString())
        }
    }

    /**
     * Every run of digits is scanned in full, so padding a draft with dates doesn't hide a number after them, and the
     * longest body of digits is still checked quickly
     */
    @Test
    void numberAfterPaddingIsFound() {
        String dates = 'Class on 19/12/2026. ' * 40
        Assertions.assertFalse(DraftMessageTool.hasContactDetails(dates))
        Assertions.assertTrue(DraftMessageTool.hasContactDetails(dates + 'Call 0412 345 678 2 days before'))

        // the longest body of digits without a valid number, so that every window of it is checked
        Random random = new Random(42)
        String digits = (1..DraftMessageTool.MAX_BODY_CHARS).collect { random.nextBoolean() ? '6' : '9' }.join('')
        long started = System.nanoTime()
        Assertions.assertFalse(DraftMessageTool.hasContactDetails(digits))
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        // a loose bound for slow build machines: it takes well under a second on a laptop
        Assertions.assertTrue(millis < 5000, "${millis} ms".toString())
        // nor do long runs of other characters overflow the stack
        Assertions.assertFalse(DraftMessageTool.hasContactDetails('6 ' * 1500))
        Assertions.assertFalse(DraftMessageTool.hasContactDetails('a.' * 1500 + '@'))
    }

    /**
     * While the college doesn't allow student data, a draft with contact details is refused for the model to rewrite
     * with placeholders; with student data allowed it is shown.
     */
    @Test
    void personalDetailsOnlyWithStudentData() {
        Map<String, Object> email = input('Ann Lee', '', 'Hi Ann, reply to ann.lee@example.test to confirm.')
        Map<String, Object> phone = input('Students', '', 'Call Ann on 0412 345 678.')
        Map<String, Object> international = input('Students', '', 'Call +61 2 9999 0000.')

        DraftMessageTool withoutStudentData = tool(false)
        Assertions.assertEquals(DraftMessageTool.PERSONAL_DATA_REFUSED, withoutStudentData.invalidInput(email))
        Assertions.assertEquals(DraftMessageTool.PERSONAL_DATA_REFUSED, withoutStudentData.invalidInput(phone))
        Assertions.assertEquals(DraftMessageTool.PERSONAL_DATA_REFUSED, withoutStudentData.invalidInput(international))
        // dates, times, codes, amounts, ABNs and invoice numbers aren't contact details
        Assertions.assertNull(withoutStudentData.invalidInput(input('Students of HLTAID011-04', 'Class on 19/12/2026',
                'Your class on Sat 19 Dec 2026 starts at 9:30 and costs $1,195.00.')))
        NOT_CONTACT_DETAILS.each { String text ->
            Assertions.assertNull(withoutStudentData.invalidInput(input('Students', '', text)), text)
        }

        List<AssistantCard> cards = []
        ModelToolResult refused = executor(withoutStudentData).execute(new ModelToolCall('toolu_1', DraftMessageTool.NAME, email),
                false, new AssistantToolExecutor.RoleCache(), cards)
        Assertions.assertTrue(refused.error)
        Assertions.assertEquals(DraftMessageTool.PERSONAL_DATA_REFUSED, refused.content)
        Assertions.assertEquals([], cards)

        Assertions.assertNull(tool(true).invalidInput(email))
        Assertions.assertNull(tool(true).invalidInput(phone))
    }

    /**
     * "Email the students of HLTAID011-04 that the class moved", with Guidance only on too, answered by the scripted
     * fake model: the reply comes with the draft card, and only the draft tool ran.
     */
    @Test
    void requestToMessageStudentsIsAnsweredWithADraft() {
        [false, true].each { boolean guidanceOnly ->
            DraftMessageTool draft = tool()
            ScriptedModelProvider fake = new ScriptedModelProvider(["Here's a draft. Nothing was sent: copy it into a message."])
            fake.enqueueToolCall(DraftMessageTool.NAME, input('Students enrolled in HLTAID011-04', 'Class time change', BODY))
            AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(),
                    new AssistantToolRegistry([draft as AssistantTool]), executor(draft))
            List<AssistantCard> cards = []
            String request = 'Email the students of HLTAID011-04 that the class now starts at 9:30am'

            ModelReply reply = loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT, [ModelMessage.user(
                    guidanceOnly ? AssistantConversationService.GUIDANCE_ONLY_NOTE + request : request)], guidanceOnly, cards)

            Assertions.assertEquals("Here's a draft. Nothing was sent: copy it into a message.", reply.text)
            Assertions.assertFalse(fake.requests[1].messages.last().toolResults[0].error)
            Assertions.assertEquals([AssistantCard.DRAFT], cards*.type)
            Assertions.assertEquals(BODY, cards[0].body)
        }
    }
}
