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

import com.google.inject.AbstractModule
import com.google.inject.Guice
import com.google.inject.Provider
import groovy.json.JsonSlurper
import groovy.transform.CompileStatic
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.assistant.AssistantConversationService
import ish.oncourse.server.assistant.AssistantToolLoop
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelRequest
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * "Show me Jane Smith's enrolments": look_up_student runs as the user, through the executor's permission and student
 * data checks. Two students are called Jane Smith, so the user chooses one first. Records, users and roles: see
 * assistantStudentDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantStudentDataSet.xml')
class StudentLookupToolTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    // Enrolments clerk: Contact and Enrolment view, no Invoice view, no Outcome view
    private static final Long CLEO_ID = 2L
    // Room booker: no Contact view
    private static final Long TINA_ID = 3L

    private static final String QUESTION = "Show me Jane Smith's enrolments"

    // what the tool reads of the students, beyond the name the user typed
    private static final List<String> STUDENT_FIELDS = ['Parramatta', '1992', '1978', 'Provide First Aid', 'Excel Basics',
                                                        'WHS Induction', 'owing', 'Paid', 'Competency', 'Jones', 'Ben']

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private StudentLookupTool studentLookup
    private LinkToRecordTool linkToRecord
    private ShowStepsTool showSteps

    @BeforeEach
    void createTools() {
        users = mock(ISystemUserService)
        preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantStudentDataAllowed(true)

        // permissions of the real REST API, as configured in application.yml
        PermissionServiceFactory factory = new PermissionServiceFactory()
        factory.setApiPackage('ish.oncourse.server.api.v1.service')
        IPermissionService[] created = new IPermissionService[1]
        ISystemUserService currentUsers = users
        permissionService = factory.createPermissionService(Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ISystemUserService).toInstance(currentUsers)
                bind(IPermissionService).toProvider(new Provider<IPermissionService>() {
                    @Override
                    IPermissionService get() {
                        return created[0]
                    }
                })
            }
        }))
        created[0] = permissionService

        ICayenneService cayenneService = injector.getInstance(ICayenneService)
        studentLookup = new StudentLookupTool(cayenneService, permissionService)
        linkToRecord = new LinkToRecordTool(cayenneService)
        showSteps = new ShowStepsTool(null)
    }

    private AssistantToolRegistry registry() {
        return new AssistantToolRegistry([studentLookup, linkToRecord, showSteps] as List<AssistantTool>)
    }

    private AssistantToolExecutor executor() {
        return new AssistantToolExecutor(permissionService, preferences, injector.getInstance(ICayenneService), registry())
    }

    private ModelToolResult lookUp(String name, String contactId, List<AssistantCard> cards = []) {
        return executor().execute(new ModelToolCall('call-1', StudentLookupTool.NAME,
                [name: name, contactId: contactId] as Map<String, Object>), false, new AssistantToolExecutor.RoleCache(), cards)
    }

    /**
     * Two students are called Jane Smith: they are shown as choices with their birth year and suburb, and a choice
     * sends the contact id with the user's next message. No enrolments are read out yet.
     */
    @Test
    void severalMatchesAreShownAsChoices() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = lookUp('Jane Smith', '', cards)

        Assertions.assertFalse(result.error, result.content)
        Map data = data(result)
        Assertions.assertEquals(2, data.matchCount)
        Assertions.assertEquals([[contactId: 2, name: 'Jane Smith', birthYear: 1978, suburb: 'Sydney'],
                                 [contactId: 1, name: 'Jane Smith', birthYear: 1992, suburb: 'Parramatta']], data.matches)
        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertEquals(AssistantCard.CHOICES, card.type)
        Assertions.assertEquals(['Jane Smith · b. 1978 · Sydney', 'Jane Smith · b. 1992 · Parramatta'], card.choices*.label)
        Assertions.assertEquals(['Jane Smith · b. 1978 · Sydney (contact 2)', 'Jane Smith · b. 1992 · Parramatta (contact 1)'],
                card.choices*.message)
        ['Excel', 'First Aid', 'owing'].each { String it ->
            Assertions.assertFalse(result.content.contains(it), "${it}: ${result.content}")
        }
    }

    /**
     * The chosen Jane Smith: her enrolments, newest first, whether each is paid and its results, with the source and
     * the as-of time. Nothing of the other Jane Smith or of Ben Jones, who is in the same class, and of the invoice of
     * the company that pays for one of her classes only that someone else was invoiced.
     */
    @Test
    void oneStudentsEnrolmentsAsATable() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = lookUp('', '1', cards)

        Assertions.assertFalse(result.error, result.content)
        Map data = data(result)
        Assertions.assertEquals(1, data.contactId)
        Assertions.assertEquals('Jane Smith', data.name)
        Assertions.assertEquals(1992, data.birthYear)
        Assertions.assertEquals('Jane Smith contact record', data.source)
        Assertions.assertNotNull(data.asOf)
        Assertions.assertNull(data.withheld)
        Assertions.assertEquals([
                [Class: 'Excel Basics (EXCEL-1)', Date: '20 Dec 2026', Status: 'Active', Paid: '$120.00 owing', Result: ''],
                [Class: 'Provide First Aid (HLTAID011-1)', Date: '19 Dec 2026', Status: 'Active', Paid: 'Paid', Result: ''],
                [Class: 'WHS Induction (WHS-1)', Date: '10 Aug 2026', Status: 'Active', Paid: StudentLookupTool.OTHER_PAYER,
                 Result: 'Competency achieved/pass'],
        ], data.enrolments)

        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertEquals(AssistantCard.TABLE, card.type)
        Assertions.assertEquals('Jane Smith · 1992', card.title)
        Assertions.assertEquals(['Class', 'Date', 'Status', 'Paid', 'Result'], card.columns)
        Assertions.assertEquals(['Excel Basics (EXCEL-1)', '20 Dec 2026', 'Active', '$120.00 owing', ''], card.rows[0])
        Assertions.assertEquals('Jane Smith contact record', card.source)
        Assertions.assertEquals(data.asOf, card.asOf)

        // one student's data never comes with another's
        ['Jones', '55.00', 'fail', 'Sydney', '1978', 'Acme', '300'].each { String it ->
            Assertions.assertFalse(result.content.contains(it), "${it}: ${result.content}")
            Assertions.assertFalse(card.rows.flatten().any { Object cell -> (cell as String).contains(it) }, it)
        }
    }

    @Test
    void oneMatchIsShownAtOnce() {
        loginAs(ADMIN_ID)

        ModelToolResult result = lookUp('ben', '', [])

        Assertions.assertFalse(result.error, result.content)
        Map data = data(result)
        Assertions.assertEquals(3, data.contactId)
        Assertions.assertEquals('Ben Jones', data.name)
    }

    /**
     * One invoice covers Ben's two enrolments: each row says it is part of the invoice and what is owing on the whole
     * invoice, rather than each owing it, so the rows don't add up to twice what is owed.
     */
    @Test
    void invoiceOfTwoEnrolmentsIsntOwedTwice() {
        loginAs(ADMIN_ID)

        Map data = data(lookUp('', '3', []))

        Assertions.assertEquals([
                [Class: 'Excel Basics (EXCEL-1)', Date: '20 Dec 2026', Status: 'Active',
                 Paid: 'Part of invoice 404, $55.00 owing on the invoice', Result: ''],
                [Class: 'Provide First Aid (HLTAID011-1)', Date: '19 Dec 2026', Status: 'Active',
                 Paid: 'Part of invoice 404, $55.00 owing on the invoice', Result: 'Competency not achieved/fail'],
        ], data.enrolments)
    }

    @Test
    void noMatchIsSaid() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = lookUp('Nobody Here', '', cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals(0, data(result).matchCount)
        Assertions.assertEquals([], cards)
    }

    @Test
    void contactThatIsntAStudentIsRefusedWithoutDetails() {
        loginAs(ADMIN_ID)

        // a company and a tutor
        ['4', '5'].each { String id ->
            List<AssistantCard> cards = []
            ModelToolResult result = lookUp('', id, cards)

            Assertions.assertTrue(result.error, result.content)
            Assertions.assertTrue(result.content.contains(StudentLookupTool.NOT_A_STUDENT), result.content)
            ['Acme', 'Tom', 'Teacher', 'Glebe', '1980', 'Sydney'].each { String it ->
                Assertions.assertFalse(result.content.contains(it), "${it}: ${result.content}")
            }
            Assertions.assertEquals([], cards)
        }
    }

    @Test
    void unknownContactOrInvalidInputIsExplained() {
        loginAs(ADMIN_ID)

        Assertions.assertTrue(lookUp('', '999', []).error)
        Assertions.assertTrue(lookUp('', '', []).error)
        Assertions.assertTrue(lookUp('%', '', []).error)
        Assertions.assertTrue(lookUp('', 'twelve', []).error)
    }

    /**
     * Without the Invoice and Outcome view permissions, whether enrolments are paid and their results are left out.
     */
    @Test
    void paidAndResultsNeedTheirViewPermissions() {
        loginAs(CLEO_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = lookUp('', '1', cards)

        Assertions.assertFalse(result.error, result.content)
        Map data = data(result)
        Assertions.assertEquals(['Class', 'Date', 'Status'], cards[0].columns)
        Assertions.assertEquals([Class: 'Excel Basics (EXCEL-1)', Date: '20 Dec 2026', Status: 'Active'], (data.enrolments as List)[0])
        Assertions.assertEquals(2, (data.withheld as List).size())
        ['owing', 'Competency'].each { String it ->
            Assertions.assertFalse(result.content.contains(it), "${it}: ${result.content}")
        }
    }

    @Test
    void userWithoutContactViewIsRefused() {
        loginAs(TINA_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = lookUp('Jane Smith', '', cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.startsWith("Refused: the user's role doesn't allow this."), result.content)
        Assertions.assertFalse(result.content.contains('Parramatta'), result.content)
        Assertions.assertEquals([], cards)
    }

    @Test
    void refusedWithoutStudentData() {
        loginAs(ADMIN_ID)
        preferences.setAssistantStudentDataAllowed(false)
        List<AssistantCard> cards = []

        ModelToolResult result = lookUp('', '1', cards)

        Assertions.assertTrue(result.error)
        Assertions.assertEquals(AssistantToolExecutor.STUDENT_DATA_REFUSED, result.content)
        Assertions.assertEquals([], cards)
    }

    /**
     * With student data not allowed, look_up_student isn't offered, and a call the model makes anyway is refused: no
     * field of a student reaches the model, in any request, and no card shows them. The model can still link the
     * contact of the page.
     */
    @Test
    void noStudentFieldReachesTheModelWithoutStudentData() {
        loginAs(ADMIN_ID)
        preferences.setAssistantStudentDataAllowed(false)
        ScriptedModelProvider fake = new ScriptedModelProvider([
                'tool:look_up_student {"name": "Jane Smith", "contactId": ""}',
                'tool:look_up_student {"name": "", "contactId": "1"}',
                'tool:link_to_record {"entity": "Contact", "reference": "1"}',
                "I can't read student data. Open the contact to see Jane Smith's enrolments."])
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(), registry(), executor())
        List<AssistantCard> cards = []

        loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT, [ModelMessage.user(QUESTION)], false, cards)

        Assertions.assertEquals(4, fake.requests.size())
        fake.requests.each { ModelRequest request ->
            Assertions.assertFalse(StudentLookupTool.NAME in request.tools*.name)
            String sent = sentToModel(request)
            STUDENT_FIELDS.each { String field ->
                Assertions.assertFalse(sent.contains(field), "${field} reached the model: ${sent}")
            }
        }
        List<ModelToolResult> refused = fake.requests[1].messages.last().toolResults + fake.requests[2].messages.last().toolResults
        refused.each { ModelToolResult it ->
            Assertions.assertTrue(it.error)
            Assertions.assertEquals(AssistantToolExecutor.STUDENT_DATA_REFUSED, it.content)
        }
        // only the in-link to the record, whose title only the user sees
        Assertions.assertEquals(['/contact/1'], cards*.route)
        Assertions.assertEquals([AssistantCard.LINK], cards*.type)
    }

    /**
     * The whole flow: the model asks which Jane Smith, the user's choice comes back with the contact id, and the
     * table of her enrolments shows under the answer. The next turn starts afresh, as the tool calls of a message
     * aren't kept.
     */
    @Test
    void choiceThenTableThroughTheLoop() {
        loginAs(ADMIN_ID)
        ScriptedModelProvider fake = new ScriptedModelProvider([
                'tool:look_up_student {"name": "Jane Smith", "contactId": ""}',
                'I found 2 students named Jane Smith. Which one?',
                'tool:look_up_student {"name": "", "contactId": "1"}',
                'tool:link_to_record {"entity": "Contact", "reference": "1"}',
                'Jane Smith has 3 enrolments; $120.00 is owing for Excel Basics.'])
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(), registry(), executor())

        List<AssistantCard> asked = []
        ModelReply question = loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT, [ModelMessage.user(QUESTION)], false, asked)

        Assertions.assertEquals('I found 2 students named Jane Smith. Which one?', question.text)
        Assertions.assertEquals([AssistantCard.CHOICES], asked*.type)
        Assertions.assertTrue(StudentLookupTool.NAME in fake.requests[0].tools*.name)

        String choice = asked[0].choices[1].message
        List<AssistantCard> answered = []
        ModelReply answer = loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT,
                [ModelMessage.user(QUESTION), ModelMessage.assistant(question.text), ModelMessage.user(choice)], false, answered)

        Assertions.assertEquals('Jane Smith has 3 enrolments; $120.00 is owing for Excel Basics.', answer.text)
        Assertions.assertEquals([AssistantCard.TABLE, AssistantCard.LINK], answered*.type)
        Assertions.assertEquals('Jane Smith contact record', answered[0].source)
        Assertions.assertEquals('/contact/1', answered[1].route)
    }

    /**
     * Everything the model reads in a request: the system prompt, the tools, the messages and the tool results.
     */
    private static String sentToModel(ModelRequest request) {
        List<String> parts = [request.systemPrompt]
        request.tools.each { parts.add(it.toString()) }
        request.messages.each { ModelMessage message ->
            // the user's own question names Jane Smith: the rest mustn't add anything about her
            if (message.text && message.text != QUESTION) {
                parts.add(message.text)
            }
            message.toolResults.each { ModelToolResult it -> parts.add(it.content) }
        }
        return parts.join('\n')
    }

    private void loginAs(Long id) {
        SystemUser user = getRecordWithId(cayenneContext, SystemUser, id)
        when(users.getCurrentUser()).thenReturn(user)
    }

    private static Map data(ModelToolResult result) {
        String content = result.content
        int start = content.indexOf(AssistantToolExecutor.DATA_START) + AssistantToolExecutor.DATA_START.length()
        return new JsonSlurper().parseText(content.substring(start, content.lastIndexOf(AssistantToolExecutor.DATA_END)).trim()) as Map
    }
}
