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
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.Invoice
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import javax.ws.rs.HttpMethod

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Links of the onCourse Assistant: link_to_record and prefill_screen build cards only for records and screens the
 * user may open, checked by the REST API's permission service and the deny-list, and tell the model about them
 * without the records' personal data. Records, users and roles: see assistantLinkDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantLinkDataSet.xml')
class AssistantLinkToolsTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long TINA_ID = 2L
    private static final Long RITA_ID = 3L

    private static final String REFUND_REPLY = "I can't issue refunds, but I've prefilled the refund screen for you to review."

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private LinkToRecordTool linkToRecord
    private PrefillScreenTool prefillScreen

    @BeforeEach
    void createPermissionService() {
        users = mock(ISystemUserService)
        preferences = injector.getInstance(PreferenceController)
        // links tell the model nothing personal, so they work without student data
        preferences.setAssistantStudentDataAllowed(false)
        linkToRecord = new LinkToRecordTool(injector.getInstance(ICayenneService))
        prefillScreen = new PrefillScreenTool(injector.getInstance(ICayenneService))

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
    }

    private AssistantToolExecutor executor(AssistantTool... tools) {
        return new AssistantToolExecutor(permissionService, preferences, injector.getInstance(ICayenneService),
                new AssistantToolRegistry(tools.toList()))
    }

    private AssistantToolExecutor executor() {
        return executor(linkToRecord, prefillScreen)
    }

    private ModelToolResult prefill(String screen, String entity, String reference, List<AssistantCard> cards,
                                    boolean guidanceOnly = false) {
        return executor().execute(new ModelToolCall('call-1', PrefillScreenTool.NAME,
                [screen: screen, entity: entity, reference: reference] as Map<String, Object>), guidanceOnly,
                new AssistantToolExecutor.RoleCache(), cards)
    }

    private ModelToolResult link(String entity, String reference, List<AssistantCard> cards) {
        return executor().execute(new ModelToolCall('call-1', LinkToRecordTool.NAME,
                [entity: entity, reference: reference] as Map<String, Object>), false, new AssistantToolExecutor.RoleCache(), cards)
    }

    @Test
    void refundOpensPaymentOutForTheCreditNote() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = prefill('refund', 'Invoice', '304', cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertEquals(AssistantCard.LINK, card.type)
        Assertions.assertEquals('Open refund for Invoice 304', card.title)
        Assertions.assertEquals('/paymentOut/new?invoiceId=11', card.route)
        Assertions.assertEquals('refund', card.screen)
        Assertions.assertEquals('Invoice', card.entity)
        Assertions.assertEquals(11L, card.entityId)
        // the payment type is left for the user
        Assertions.assertEquals(['payeeName', 'invoices', 'amount'], card.prefilledFields)

        Map data = data(result)
        Assertions.assertEquals('refund', data.screen)
        Assertions.assertEquals(['payeeName', 'invoices', 'amount'], data.prefilledFields)
        // the model isn't told the contact or the amount, and gets no URL to repeat
        ['Jane', 'Smith', '185', '/paymentOut'].each { String it ->
            Assertions.assertFalse(result.content.contains(it), "${it}: ${result.content}")
        }
    }

    /**
     * "Refund Invoice 304" through the whole loop: the model calls prefill_screen, the card comes with its answer.
     */
    @Test
    void refundInvoice304ThroughTheLoop() {
        loginAs(ADMIN_ID)
        ScriptedModelProvider fake = new ScriptedModelProvider([
                'tool:prefill_screen {"screen": "refund", "entity": "Invoice", "reference": "304"}',
                REFUND_REPLY])
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(),
                new AssistantToolRegistry([linkToRecord, prefillScreen] as List<AssistantTool>), executor())
        List<AssistantCard> cards = []

        ModelReply reply = loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT,
                [ModelMessage.user('Refund Invoice 304')], false, cards)

        Assertions.assertEquals(REFUND_REPLY, reply.text)
        Assertions.assertEquals(['/paymentOut/new?invoiceId=11'], cards*.route)
        ModelToolResult result = fake.requests[1].messages.last().toolResults[0]
        Assertions.assertFalse(result.error, result.content)
        Assertions.assertTrue([PrefillScreenTool.NAME, LinkToRecordTool.NAME].every { String it -> it in fake.requests[0].tools*.name })
    }

    /**
     * No link is offered for a screen the user can't open: the tool refuses, names the roles, and no card is sent.
     */
    @Test
    void restrictedUserGetsNoRefundLink() {
        loginAs(TINA_ID)
        // the REST API refuses it too
        Assertions.assertFalse(permissionService.hasAccess('/a/v1/list/entity/paymentOut', HttpMethod.POST).successful)
        List<AssistantCard> cards = []

        ModelToolResult result = prefill('refund', 'Invoice', '304', cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.startsWith("Refused: the user's role doesn't allow opening this, so no link is shown."), result.content)
        Assertions.assertTrue(result.content.contains('Roles that allow it: Refunds officer.'), result.content)
        Assertions.assertTrue(cards.isEmpty())
        // refused before the invoice is looked up: nothing about it in the refusal
        Assertions.assertFalse(result.content.contains('Invoice 304'), result.content)
    }

    @Test
    void restrictedUserGetsNoCardThroughTheLoop() {
        loginAs(TINA_ID)
        ScriptedModelProvider fake = new ScriptedModelProvider([
                'tool:prefill_screen {"screen": "refund", "entity": "Invoice", "reference": "304"}',
                "I can't open the refund screen for you: your role doesn't allow it."])
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(),
                new AssistantToolRegistry([linkToRecord, prefillScreen] as List<AssistantTool>), executor())
        List<AssistantCard> cards = []

        loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT, [ModelMessage.user('Refund Invoice 304')], false, cards)

        Assertions.assertTrue(cards.isEmpty())
        Assertions.assertTrue(fake.requests[1].messages.last().toolResults[0].error)
    }

    @Test
    void userWhoseRoleAllowsRefundsGetsTheLink() {
        loginAs(RITA_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = prefill('refund', 'Invoice', '304', cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals(['/paymentOut/new?invoiceId=11'], cards*.route)
    }

    @Test
    void onlyCreditNotesAreRefunded() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult paid = prefill('refund', 'Invoice', '305', cards)
        Assertions.assertTrue(paid.error)
        Assertions.assertTrue(paid.content.contains('Invoice 305 has no credit to refund'), paid.content)

        ModelToolResult owing = prefill('refund', 'Invoice', '306', cards)
        Assertions.assertTrue(owing.error)

        ModelToolResult unknown = prefill('refund', 'Invoice', '999', cards)
        Assertions.assertTrue(unknown.error)
        Assertions.assertTrue(unknown.content.contains('There is no Invoice record 999'), unknown.content)

        Assertions.assertTrue(cards.isEmpty())
    }

    @Test
    void otherScreensArePrefilled() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        [
                ['checkout', 'Contact', '1', '/checkout?contactId=1', ['contact'], 'Open checkout for Jane Smith'],
                ['checkout', 'CourseClass', 'ATT1-123', '/checkout?courseClassId=1', ['class'], 'Open checkout for class ATT1-123'],
                ['checkout', 'Invoice', '306', '/checkout?invoiceId=13', ['contact', 'invoice'], 'Open checkout to pay Invoice 306'],
                ['new_class', 'Course', 'ATT1', '/class/new?courseId=1', ['courseId', 'code'], 'Open a new class of ATT1 Basic computer skills'],
                // the name stays out of the URL: the lead screen looks it up
                ['new_lead', 'Contact', '1', '/lead/new?contactId=1', ['contactId'], 'Open a new lead for Jane Smith'],
                ['new_prior_learning', 'Contact', '1', '/priorLearning/new?contactId=1', ['contactId'], 'Open new prior learning for Jane Smith'],
                ['new_invoice', 'Contact', '1', '/invoice/new?contactId=1', ['contactId'], 'Open a new invoice to Jane Smith'],
        ].each { List it ->
            cards.clear()
            ModelToolResult result = prefill(it[0] as String, it[1] as String, it[2] as String, cards)
            Assertions.assertFalse(result.error, "${it[0]}: ${result.content}")
            Assertions.assertEquals(it[3], cards[0].route, it[0] as String)
            Assertions.assertEquals(it[4], cards[0].prefilledFields, it[0] as String)
            Assertions.assertEquals(it[5], cards[0].title, it[0] as String)
            Assertions.assertFalse(result.content.contains('Jane'), result.content)
        }

        // checkout pays invoices with an amount owing
        ModelToolResult credit = prefill('checkout', 'Invoice', '304', cards)
        Assertions.assertTrue(credit.error)
        Assertions.assertTrue(credit.content.contains('nothing owing'), credit.content)
    }

    @Test
    void linksToRecords() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        Assertions.assertFalse(link('Contact', '1', cards).error)
        Assertions.assertFalse(link('invoice', '304', cards).error)
        Assertions.assertFalse(link('CourseClass', 'ATT1-123', cards).error)
        Assertions.assertFalse(link('Course', 'ATT1', cards).error)

        Assertions.assertEquals(['/contact/1', '/invoice/11', '/class/1', '/course/1'], cards*.route)
        Assertions.assertEquals(['Open Jane Smith', 'Open Invoice 304', 'Open class ATT1-123', 'Open ATT1 Basic computer skills'], cards*.title)
        Assertions.assertEquals(['Contact', 'Invoice', 'CourseClass', 'Course'], cards*.entity)
        cards.each { AssistantCard it ->
            Assertions.assertNull(it.screen)
            Assertions.assertTrue(it.prefilledFields.isEmpty())
        }
    }

    /**
     * The model is told there is no such record, and the user gets no card: every prefilled screen and record link.
     */
    @Test
    void recordsThatDontExistGetNoLink() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        [
                ['refund', 'Invoice', '99999999'],
                ['checkout', 'Contact', '99999999'],
                ['checkout', 'CourseClass', 'ATT1-NOSUCH'],
                ['checkout', 'CourseClass', 'id:99999999'],
                ['checkout', 'Invoice', '99999999'],
                ['new_class', 'Course', 'NOSUCH'],
                ['new_class', 'Course', 'id:99999999'],
                ['new_lead', 'Contact', '99999999'],
                ['new_prior_learning', 'Contact', '99999999'],
                ['new_invoice', 'Contact', '99999999'],
        ].each { List<String> it ->
            ModelToolResult result = prefill(it[0], it[1], it[2], cards)
            Assertions.assertTrue(result.error, it.toString())
            Assertions.assertTrue(result.content.contains("There is no ${it[1]} record ${it[2]}"), "$it: ${result.content}")
        }

        [
                ['Contact', '99999999'],
                ['Course', 'NOSUCH'],
                ['CourseClass', 'ATT1-NOSUCH'],
                ['Invoice', '99999999'],
                ['Enrolment', '99999999'],
                ['Lead', '99999999'],
                ['Room', '99999999'],
                ['Site', '99999999'],
        ].each { List<String> it ->
            ModelToolResult result = link(it[0], it[1], cards)
            Assertions.assertTrue(result.error, it.toString())
            Assertions.assertTrue(result.content.contains("There is no ${it[0]} record ${it[1]}"), "$it: ${result.content}")
        }

        Assertions.assertTrue(cards.isEmpty())
    }

    /**
     * A page note gives the model a class or course by its id, as id:1: the links and the new class screen take it.
     */
    @Test
    void coursesAndClassesAreFoundByTheIdOfAPageNote() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        Assertions.assertFalse(link('CourseClass', 'id:1', cards).error)
        Assertions.assertFalse(link('Course', 'id:1', cards).error)
        Assertions.assertEquals(['/class/1', '/course/1'], cards*.route)
        Assertions.assertEquals(['Open class ATT1-123', 'Open ATT1 Basic computer skills'], cards*.title)

        cards.clear()
        ModelToolResult newClass = prefill('new_class', 'Course', 'id:1', cards)
        Assertions.assertFalse(newClass.error, newClass.content)
        Assertions.assertEquals(['/class/new?courseId=1'], cards*.route)

        ModelToolResult unknown = link('CourseClass', 'id:999', cards)
        Assertions.assertTrue(unknown.error)
        Assertions.assertTrue(unknown.content.contains('There is no CourseClass record id:999'), unknown.content)
    }

    @Test
    void noLinkToRecordsTheUserCantView() {
        loginAs(TINA_ID)
        List<AssistantCard> cards = []

        ModelToolResult invoice = link('Invoice', '304', cards)
        Assertions.assertTrue(invoice.error)
        Assertions.assertTrue(invoice.content.startsWith("Refused: the user's role doesn't allow opening this"), invoice.content)
        Assertions.assertTrue(invoice.content.contains('Refunds officer'), invoice.content)
        Assertions.assertTrue(cards.isEmpty())

        // the Contact key of a role always allows viewing contacts, also with none of its rights given
        ModelToolResult contact = link('Contact', '1', cards)
        Assertions.assertFalse(contact.error, contact.content)
        Assertions.assertEquals(['/contact/1'], cards*.route)
    }

    @Test
    void recordsWithoutANameAreCalledByTheirId() {
        Contact contact = getRecordWithId(cayenneContext, Contact, 1L)
        Assertions.assertEquals('Jane Smith', AssistantLinks.name(contact))

        // not saved: only what the card would be called changes
        contact.firstName = null
        contact.lastName = ' '
        Assertions.assertEquals('contact 1', AssistantLinks.name(contact))

        Invoice invoice = getRecordWithId(cayenneContext, Invoice, 11L)
        invoice.invoiceNumber = null
        Assertions.assertEquals('invoice 11', AssistantLinks.name(invoice))
        cayenneContext.rollbackChanges()
    }

    @Test
    void invalidInputIsAnError() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        Assertions.assertTrue(prefill('enrol', 'Contact', '1', cards).content.startsWith('Unknown screen.'))
        Assertions.assertTrue(prefill('refund', 'Contact', '1', cards).content.contains('prefilled from Invoice records'))
        Assertions.assertTrue(prefill('refund', 'Invoice', 'abc', cards).content.startsWith('Give the invoice number'))
        Assertions.assertTrue(prefill('new_class', 'CourseClass', 'ATT1', cards).content.contains('prefilled from Course records'))
        Assertions.assertTrue(link('PaymentOut', '1', cards).content.startsWith('Unknown entity.'))
        Assertions.assertTrue(link('Certificate', '1', cards).content.startsWith('Unknown entity.'))
        Assertions.assertTrue(link('CourseClass', 'ATT1', cards).content.contains('joined by a dash'))
        Assertions.assertTrue(link('Contact', '', cards).content.startsWith('Give the reference'))
        Assertions.assertTrue(cards.isEmpty())
    }

    /**
     * Links never open deny-listed areas, admins included, except the new-record screens of
     * {@link AssistantDenyList#LINKABLE_SCREENS}.
     */
    @Test
    void linksIntoDenyListedAreasAreRefusedToAdmins() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []
        FakeLinkTool payment = new FakeLinkTool(operations: [new LinkOperation('/v1/list/entity/paymentIn/0', HttpMethod.GET)])
        // the REST API lets the admin view it
        Assertions.assertTrue(permissionService.hasAccess('/a/v1/list/entity/paymentIn/0', HttpMethod.GET).successful)

        ModelToolResult refused = executor(payment).execute(new ModelToolCall('1', payment.name, [:]), false,
                new AssistantToolExecutor.RoleCache(), cards)

        Assertions.assertTrue(refused.error)
        Assertions.assertTrue(refused.content.contains('never links to payments and refunds, for any user, admins included'), refused.content)
        Assertions.assertEquals(0, payment.links)

        FakeLinkTool certificate = new FakeLinkTool(name: 'certificate_link',
                operations: [new LinkOperation('/v1/list/entity/certificate', HttpMethod.POST)])
        Assertions.assertTrue(executor(certificate).execute(new ModelToolCall('2', certificate.name, [:]), false,
                new AssistantToolExecutor.RoleCache(), cards).content.contains('certificates and outcomes'))
        Assertions.assertTrue(cards.isEmpty())
    }

    @Test
    void linksAreAllowedInGuidanceOnly() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = prefill('refund', 'Invoice', '304', cards, true)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals(1, cards.size())
    }

    @Test
    void oneReplyHasAtMostFiveLinks() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []
        FakeLinkTool room = new FakeLinkTool()
        AssistantToolExecutor executor = executor(room)

        List<ModelToolResult> results = (1..6).collect { int i ->
            room.card = new AssistantCard("Open room ${i}".toString(), "/room/${i}".toString(), null, 'Room', i as Long, [])
            executor.execute(new ModelToolCall("call-${i}".toString(), room.name, [:]), false, new AssistantToolExecutor.RoleCache(), cards)
        }

        Assertions.assertEquals(AssistantToolExecutor.MAX_CARDS, cards.size())
        Assertions.assertEquals((1..5).collect { int i -> "/room/${i}".toString() }, cards*.route)
        Assertions.assertTrue(results.take(5).every { ModelToolResult it -> !it.error })
        Assertions.assertTrue(results[5].error)
        Assertions.assertEquals(AssistantToolExecutor.TOO_MANY_LINKS, results[5].content)
    }

    @Test
    void theSameLinkIsShownOnce() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []
        FakeLinkTool room = new FakeLinkTool()
        AssistantToolExecutor executor = executor(room)

        // more calls than a reply has links: the same link again uses none of them
        List<ModelToolResult> results = (1..AssistantToolExecutor.MAX_CARDS + 2).collect { int i ->
            executor.execute(new ModelToolCall("call-${i}".toString(), room.name, [:]), false, new AssistantToolExecutor.RoleCache(), cards)
        }

        Assertions.assertTrue(results.every { ModelToolResult it -> !it.error })
        Assertions.assertEquals(['/room/1'], cards*.route)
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
