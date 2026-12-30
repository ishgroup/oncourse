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
import ish.oncourse.aql.AqlService
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.cayenne.Qualification
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import javax.ws.rs.HttpMethod
import java.util.regex.Matcher

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * The tools that open a new-record screen prefilled with values the AI model drafts (items 3 and 6 of the SST-260
 * manual testing): the new course screen and the new email template screen. The values travel on the card, never in
 * the route; nothing is saved.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantPrefillDataSet.xml')
class AssistantPrefillToolsTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long TINA_ID = 2L

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private PrefillNewCourseTool course
    private PrefillNewEmailTemplateTool template
    private OfferChoicesTool choices

    @BeforeEach
    void createPermissionService() {
        users = mock(ISystemUserService)
        preferences = injector.getInstance(PreferenceController)
        // the prefill tools tell the model nothing personal, so they work without student data
        preferences.setAssistantStudentDataAllowed(false)
        course = new PrefillNewCourseTool(injector.getInstance(ICayenneService))
        template = new PrefillNewEmailTemplateTool(injector.getInstance(ICayenneService))
        AqlService aqlService = injector.getInstance(AqlService)
        choices = new OfferChoicesTool(injector.getInstance(ICayenneService), aqlService,
                new CountRecordsTool(injector.getInstance(ICayenneService), aqlService))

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

    private ModelToolResult call(String tool, Map<String, Object> input, List<AssistantCard> cards, boolean guidanceOnly = false,
                                 AssistantRequest request = new AssistantRequest(ADMIN_ID, null, 'Do it')) {
        AssistantToolExecutor executor = new AssistantToolExecutor(permissionService, preferences,
                injector.getInstance(ICayenneService), new AssistantToolRegistry([course, template, choices] as List<AssistantTool>))
        return executor.execute(new ModelToolCall('call-1', tool, input), guidanceOnly, new AssistantToolExecutor.RoleCache(),
                cards, request)
    }

    /**
     * A new course, as a user who wrote its code and qualification asks for it
     */
    private ModelToolResult newCourse(String name, String code, boolean traineeship, String qualification,
                                      List<AssistantCard> cards, boolean guidanceOnly = false) {
        return newCourse(name, code, traineeship, qualification, cards, guidanceOnly,
                request("Create the course ${code} with the ${qualification} qualification".toString()))
    }

    private ModelToolResult newCourse(String name, String code, boolean traineeship, String qualification,
                                      List<AssistantCard> cards, boolean guidanceOnly, AssistantRequest request) {
        return call(PrefillNewCourseTool.NAME, [name: name, code: code, traineeship: traineeship,
                                                qualification: qualification] as Map<String, Object>, cards, guidanceOnly, request)
    }

    private static AssistantRequest request(String text, List<String> earlierUserTexts = []) {
        return new AssistantRequest(ADMIN_ID, null, text, 'c1', earlierUserTexts)
    }

    private ModelToolResult newTemplate(String name, String entity, String subject, String body, List<AssistantCard> cards,
                                        boolean guidanceOnly = false) {
        return call(PrefillNewEmailTemplateTool.NAME, [name: name, entity: entity, subject: subject,
                                                       body: body] as Map<String, Object>, cards, guidanceOnly)
    }

    /**
     * Item 3: "create new traineeship course with Fashion Design qualification", once the user named the release.
     */
    @Test
    void newTraineeshipIsPrefilledWithTheQualificationLookedUp() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = newCourse('Fashion Design Traineeship', '', true, 'MST40519', cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertEquals(AssistantCard.LINK, card.type)
        // the route carries no name: the values travel on the card
        Assertions.assertEquals('/course/new', card.route)
        Assertions.assertEquals('new_course', card.screen)
        Assertions.assertEquals('Open a new traineeship: Fashion Design Traineeship', card.title)
        Assertions.assertEquals(['name', 'isTraineeship', 'qualificationId'], card.prefilledFields)
        Assertions.assertEquals([name            : 'Fashion Design Traineeship', isTraineeship: 'true', qualificationId: '1',
                                 qualNationalCode: 'MST40519', qualTitle: 'Fashion Design', qualLevel: 'Certificate IV in',
                                 fieldOfEducation: '0303'], card.prefillValues)

        Map data = data(result)
        Assertions.assertEquals('new_course', data.screen)
        Assertions.assertEquals('MST40519 Certificate IV in Fashion Design', data.qualification)
        Assertions.assertFalse(result.content.contains('/course'), result.content)
    }

    @Test
    void qualificationIsFoundByItsTitleOnlyWhenOneMatches() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        // with or without its level
        ['Diploma of Business', 'business', 'Applied Fashion'].eachWithIndex { String it, int i ->
            cards.clear()
            ModelToolResult result = newCourse('A course', '', false, it, cards)
            Assertions.assertFalse(result.error, "${it}: ${result.content}".toString())
            Assertions.assertEquals(i < 2 ? '4' : '2', cards[0].prefillValues.qualificationId, it)
        }
    }

    /**
     * Several qualifications match "Fashion Design": the model is told to offer them as choices, and no card is shown.
     */
    @Test
    void severalQualificationsAreNeverChosenFor() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ['Fashion Design', 'Certificate IV in Fashion Design'].each { String it ->
            ModelToolResult result = newCourse('Fashion Design Traineeship', '', true, it, cards)

            Assertions.assertTrue(result.error, it)
            Assertions.assertTrue(result.content.contains('2 qualifications match') && result.content.contains('id in (3, 1)'), result.content)
            // none is named, so the answer doesn't list them
            Assertions.assertFalse(result.content.contains('MST4'), result.content)
            Assertions.assertTrue(cards.isEmpty())
        }
    }

    @Test
    void unknownQualificationOrTakenCodeIsAnError() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult unknown = newCourse('Weaving', '', false, 'Underwater Basket Weaving', cards)
        Assertions.assertTrue(unknown.error)
        Assertions.assertTrue(unknown.content.contains('No qualification in onCourse matches'), unknown.content)

        ModelToolResult taken = newCourse('Computers', 'ATT1', false, '', cards)
        Assertions.assertTrue(taken.error)
        Assertions.assertTrue(taken.content.contains('already exists'), taken.content)

        ModelToolResult badCode = newCourse('Computers', 'ATT 2', false, '', cards)
        Assertions.assertTrue(badCode.error)
        Assertions.assertTrue(cards.isEmpty())
    }

    @Test
    void courseWithoutQualificationNeedsNoQualificationView() {
        Assertions.assertEquals([PrefillNewCourseTool.CREATE],
                course.operations([name: 'A', code: '', traineeship: false, qualification: ''] as Map<String, Object>))
        Assertions.assertEquals([PrefillNewCourseTool.CREATE, PrefillNewCourseTool.VIEW_QUALIFICATION],
                course.operations([name: 'A', code: '', traineeship: false, qualification: 'MST40519'] as Map<String, Object>))
    }

    /**
     * Item 6: "create an email template ..." opens the new template screen, prefilled.
     */
    @Test
    void newEmailTemplateIsPrefilled() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []
        String body = 'Hi ${to.firstName},\n\nYour class ${enrolment.courseClass.uniqueCode} starts soon.\nSee you there & "bring a pen".\n\n${preference.college.name}'

        ModelToolResult result = newTemplate('Class reminder', 'enrolment', 'Your class starts soon', body, cards)

        Assertions.assertFalse(result.error, result.content)
        AssistantCard card = cards[0]
        Assertions.assertEquals('/automation/email-template/new', card.route)
        Assertions.assertEquals('new_email_template', card.screen)
        Assertions.assertEquals('Open a new email template: Class reminder', card.title)
        Assertions.assertEquals(['name', 'keyCode', 'entity', 'subject', 'plainBody', 'body'], card.prefilledFields)
        Assertions.assertEquals('Class reminder', card.prefillValues.name)
        Assertions.assertEquals('custom.class-reminder', card.prefillValues.keyCode)
        Assertions.assertEquals('Enrolment', card.prefillValues.entity)
        Assertions.assertEquals('Email', card.prefillValues.type)
        Assertions.assertEquals('Your class starts soon', card.prefillValues.subject)
        Assertions.assertEquals(body, card.prefillValues.plainBody)
        Assertions.assertEquals('<p>Hi ${to.firstName},</p>\n<p>Your class ${enrolment.courseClass.uniqueCode} starts soon.<br>\n' +
                'See you there &amp; &quot;bring a pen&quot;.</p>\n<p>${preference.college.name}</p>', card.prefillValues.body)
        // the model isn't sent the body back
        Assertions.assertFalse(result.content.contains('bring a pen'), result.content)
    }

    @Test
    void templateKeyCodeAndNameAreUnique() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult taken = newTemplate('Enrolment reminder', 'Enrolment', 'Reminder', 'See you soon.', cards)
        Assertions.assertTrue(taken.error)
        Assertions.assertTrue(taken.content.contains('already exists'), taken.content)

        // the name is free, its key code isn't
        ModelToolResult result = newTemplate('Enrolment reminder!', 'Enrolment', 'Reminder', 'See you soon.', cards)
        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals('custom.enrolment-reminder-2', cards[0].prefillValues.keyCode)
    }

    /**
     * A template is rendered as Groovy: a drafted subject or body holding code, or a placeholder outside the fixed
     * list, is refused and no card is shown.
     */
    @Test
    void templateWithCodeIsRefused() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ['The fee is $50.', 'Hi $to', 'Hi ${to.firstName.class.classLoader}', 'Hi ${record.contact.password}',
         '<% System.exit(0) %>', '<%= 1 %>', 'Hi \\u0024{to.firstName}', 'Hi ${"x".execute()}', 'Hi ${invoice.invoiceNumber}',
         'Hi\u202Ethere'].each { String body ->
            ModelToolResult result = newTemplate('Class reminder', 'Enrolment', 'Reminder', body, cards)
            Assertions.assertTrue(result.error, body)
            ModelToolResult subject = newTemplate('Class reminder', 'Enrolment', body, 'Hello', cards)
            Assertions.assertTrue(subject.error, body)
        }
        Assertions.assertTrue(cards.isEmpty())
    }

    @Test
    void userWhoCantCreateGetsNoCard() {
        loginAs(TINA_ID)
        List<AssistantCard> cards = []

        ModelToolResult course = newCourse('A course', '', false, '', cards)
        ModelToolResult template = newTemplate('Class reminder', 'Enrolment', 'Reminder', 'See you soon.', cards)

        Assertions.assertTrue(course.error)
        Assertions.assertTrue(course.content.contains("doesn't allow"), course.content)
        Assertions.assertTrue(template.error)
        Assertions.assertTrue(template.content.contains("doesn't allow"), template.content)
        Assertions.assertTrue(cards.isEmpty())
    }

    /**
     * With Guidance only on the user wants to do it themselves: the prefill tools are refused, unlike prefill_screen.
     */
    @Test
    void refusedInGuidanceOnly() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult course = newCourse('A course', '', false, '', cards, true)
        ModelToolResult template = newTemplate('Class reminder', 'Enrolment', 'Reminder', 'See you soon.', cards, true)

        Assertions.assertEquals(AssistantToolExecutor.GUIDANCE_ONLY_REFUSED, course.content)
        Assertions.assertEquals(AssistantToolExecutor.GUIDANCE_ONLY_REFUSED, template.content)
        Assertions.assertTrue(cards.isEmpty())
    }

    /**
     * Both screens share a route: a later draft replaces the earlier card rather than being dropped as the same link.
     */
    @Test
    void laterDraftReplacesTheEarlierCard() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        newCourse('First name', '', false, '', cards)
        newCourse('Second name', '', false, '', cards)

        Assertions.assertEquals(1, cards.size())
        Assertions.assertEquals('Second name', cards[0].prefillValues.name)
    }

    /**
     * L-06: a course code the user never wrote is refused, so the model leaves it for the user; one from an earlier
     * message of the conversation is the user's.
     */
    @Test
    void courseCodeIsOnlyTheUsers() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult invented = newCourse('Fashion Design', 'FASH01', false, '', cards, false,
                request('Create a course called Fashion Design'))
        Assertions.assertTrue(invented.error)
        Assertions.assertEquals(PrefillNewCourseTool.CODE_NOT_GIVEN, invented.content)
        Assertions.assertTrue(cards.isEmpty())

        // without the conversation's texts, nothing counts as given
        ModelToolResult unknown = newCourse('Fashion Design', 'FASH01', false, '', cards, false, null)
        Assertions.assertEquals(PrefillNewCourseTool.CODE_NOT_GIVEN, unknown.content)

        ModelToolResult left = newCourse('Fashion Design', '', false, '', cards, false, request('Create a course called Fashion Design'))
        Assertions.assertFalse(left.error, left.content)
        Assertions.assertFalse(cards[0].prefillValues.containsKey('code'))
        Assertions.assertEquals('Left for the user to fill in.', data(left).code)

        // written earlier, in another case, at the end of a sentence
        cards.clear()
        ModelToolResult given = newCourse('Fashion Design', 'FASH01', false, '', cards, false,
                request('Yes, create it', ['Create a course called Fashion Design, code fash01.']))
        Assertions.assertFalse(given.error, given.content)
        Assertions.assertEquals('FASH01', cards[0].prefillValues.code)

        // part of a longer code isn't the code
        Assertions.assertFalse(PrefillNewCourseTool.writes('code FASH01X', 'FASH01'))
        Assertions.assertFalse(PrefillNewCourseTool.writes('code FASH01.2', 'FASH01'))
        Assertions.assertTrue(PrefillNewCourseTool.writes('(FASH01)', 'FASH01'))
    }

    /**
     * L-06: a qualification the user never named is refused, even one that exists; the level words the model adds
     * aren't counted, but a level alone must be the user's. The assistant's answer listing the matches doesn't count:
     * the user picks one by writing its national code.
     */
    @Test
    void qualificationIsOnlyOneTheUserNamed() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult chosen = newCourse('Fashion', '', false, 'MST40519', cards, false, request('Create a fashion course'))
        Assertions.assertTrue(chosen.error)
        Assertions.assertEquals(PrefillNewCourseTool.QUALIFICATION_NOT_GIVEN, chosen.content)

        ModelToolResult business = newCourse('Business', '', false, 'Diploma of Business', cards, false,
                request('Create a course with the business qualification'))
        Assertions.assertFalse(business.error, business.content)

        // a level alone names no qualification the user gave
        ModelToolResult level = newCourse('Diploma course', '', false, 'Diploma', cards, false,
                request('Create a course with a qualification'))
        Assertions.assertEquals(PrefillNewCourseTool.QUALIFICATION_NOT_GIVEN, level.content)
        ModelToolResult writtenLevel = newCourse('Certificate IV course', '', false, 'Certificate IV', cards, false,
                request('Create a Certificate IV course'))
        Assertions.assertNotEquals(PrefillNewCourseTool.QUALIFICATION_NOT_GIVEN, writtenLevel.content)

        // the assistant listed the matches, and the user answered without naming one: the model's choice is refused,
        // whatever the assistant wrote, as the tool never gets the assistant's answers
        cards.clear()
        ModelToolResult modelsChoice = newCourse('Fashion Design Traineeship', '', true, 'MST40519', cards, false,
                request('The 2019 one', ['create new traineeship course with Fashion Design qualification']))
        Assertions.assertEquals(PrefillNewCourseTool.QUALIFICATION_NOT_GIVEN, modelsChoice.content)
        Assertions.assertTrue(cards.isEmpty())

        // the user picks one by writing its national code
        ModelToolResult picked = newCourse('Fashion Design Traineeship', '', true, 'MST40519', cards, false,
                request('mst40519 please', ['create new traineeship course with Fashion Design qualification', 'The 2019 one']))
        Assertions.assertFalse(picked.error, picked.content)
        Assertions.assertEquals('1', cards[0].prefillValues.qualificationId)
    }

    /**
     * The search the model is told to offer finds the qualifications, and the choice the user clicks, sent as their
     * message, counts as given by them (L-06): by its reference, or by the national code its label starts with.
     */
    @Test
    void clickedChoiceIsPrefilled() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []
        String asked = 'create new traineeship course with Fashion Design qualification'
        String told = newCourse('Fashion Design Traineeship', '', true, 'Fashion Design', cards, false, request(asked)).content

        String aql = (told =~ /id in \([\d, ]+\)/).with { Matcher it -> it.find() ? it.group() : null }
        // through the executor, which checks what the search reads
        ModelToolResult offered = call(OfferChoicesTool.NAME, [entity: 'Qualification', aql: aql] as Map<String, Object>, cards)
        Assertions.assertFalse(offered.error, offered.content)

        List<String> messages = cards[0].choices*.message
        Assertions.assertEquals(['MST40516 Certificate IV in Fashion Design (qualification 3)',
                                 'MST40519 Certificate IV in Fashion Design (qualification 1)'], messages)
        [messages[1], '(qualification 1)', 'qualification 1', 'id:1', 'MST40519'].each { String it ->
            cards.clear()
            ModelToolResult picked = newCourse('Fashion Design Traineeship', '', true, it, cards, false, request(messages[1], [asked]))
            Assertions.assertFalse(picked.error, "${it}: ${picked.content}".toString())
            Assertions.assertEquals('1', cards[0].prefillValues.qualificationId, it)
        }
        // the one the user didn't click is refused, also by its reference
        ['(qualification 3)', 'id:3', 'MST40516'].each { String it ->
            Assertions.assertEquals(PrefillNewCourseTool.QUALIFICATION_NOT_GIVEN,
                    newCourse('Fashion Design Traineeship', '', true, it, cards, false, request(messages[1], [asked])).content, it)
        }
    }

    /**
     * More matches than a choices card shows: the model gets only how many, to ask the user for more detail.
     */
    @Test
    void tooManyQualificationsAreOnlyCounted() {
        loginAs(ADMIN_ID)
        (1..PrefillNewCourseTool.MAX_CHOICES + 1).each { int i ->
            Qualification qualification = cayenneContext.newObject(Qualification)
            qualification.nationalCode = "TST1000${i}".toString()
            qualification.title = 'Pottery'
            qualification.level = 'Certificate III in'
            qualification.type = getRecordWithId(cayenneContext, Qualification, 1L).type
            qualification.isCustom = true
            qualification.isOffered = true
        }
        cayenneContext.commitChanges()

        String told = newCourse('Pottery', '', false, 'Pottery', []).content

        Assertions.assertTrue(told.contains('9 qualifications match, too many to choose from'), told)
        Assertions.assertFalse(told.contains('TST1000') || told.contains(OfferChoicesTool.NAME), told)
    }

    /**
     * The model said it had opened the screen: every link tool tells it that only the user's click does.
     */
    @Test
    void resultSaysThatNothingIsOpenYet() {
        loginAs(ADMIN_ID)

        [newCourse('A course', '', false, '', []), newTemplate('A template', 'Contact', 'Hello', 'Hello', [])].each { ModelToolResult it ->
            Assertions.assertTrue((data(it).shown as String).endsWith(AssistantLinks.NOT_OPENED), it.content)
        }
    }

    @Test
    void screensAreNotDenyListed() {
        Assertions.assertNull(AssistantDenyList.deniedLink(PrefillNewCourseTool.CREATE.path, HttpMethod.POST))
        Assertions.assertNull(AssistantDenyList.deniedLink(PrefillNewEmailTemplateTool.CREATE.path, HttpMethod.POST))
        Assertions.assertNull(AssistantDenyList.deniedLink(PrefillNewCourseTool.VIEW_QUALIFICATION.path, HttpMethod.GET))
        Assertions.assertFalse(AssistantDenyList.LINKABLE_SCREENS.any { String it -> it.contains('course') || it.contains('emailTemplate') })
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
