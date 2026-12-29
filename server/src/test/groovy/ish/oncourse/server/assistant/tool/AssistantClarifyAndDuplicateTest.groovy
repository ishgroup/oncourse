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
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import java.time.LocalDate

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * A-23: offer_choices shows the records that match as choices for a clarifying question, built from the records, never
 * from the model's text. A-02: prefill_duplicate_classes opens the class list with the Duplicate dialog prefilled; the
 * shift always comes from the user, as onCourse stores no term dates.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantClarifyDuplicateDataSet.xml')
class AssistantClarifyAndDuplicateTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long TINA_ID = 2L

    private static final String TERM_1 = 'startDateTime in 2027-01-25 .. 2027-04-09 and course.isTraineeship is false'

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private OfferChoicesTool choices
    private PrefillDuplicateClassesTool duplicate

    @BeforeEach
    void createPermissionService() {
        users = mock(ISystemUserService)
        preferences = injector.getInstance(PreferenceController)
        // neither tool tells the model anything personal, so both work without student data
        preferences.setAssistantStudentDataAllowed(false)
        ICayenneService cayenneService = injector.getInstance(ICayenneService)
        AqlService aqlService = injector.getInstance(AqlService)
        CountRecordsTool countRecords = new CountRecordsTool(cayenneService, aqlService)
        choices = new OfferChoicesTool(cayenneService, aqlService, countRecords)
        duplicate = new PrefillDuplicateClassesTool(cayenneService, aqlService, countRecords)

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
                                 AssistantRequest request = request('Do it')) {
        AssistantToolExecutor executor = new AssistantToolExecutor(permissionService, preferences,
                injector.getInstance(ICayenneService), new AssistantToolRegistry([choices, duplicate] as List<AssistantTool>))
        return executor.execute(new ModelToolCall('call-1', tool, input), guidanceOnly, new AssistantToolExecutor.RoleCache(),
                cards, request)
    }

    private ModelToolResult offer(String entity, String aql, List<AssistantCard> cards, boolean guidanceOnly = false) {
        return call(OfferChoicesTool.NAME, [entity: entity, aql: aql] as Map<String, Object>, cards, guidanceOnly)
    }

    private ModelToolResult copy(String aql, String startsOn, int days, List<String> leaveOut, String userText,
                                 List<AssistantCard> cards, boolean guidanceOnly = false, String fromDate = '') {
        return call(PrefillDuplicateClassesTool.NAME, [aql: aql, startsOn: startsOn, fromDate: fromDate, days: days,
                                                       leaveOut: leaveOut] as Map<String, Object>, cards, guidanceOnly, request(userText))
    }

    private static AssistantRequest request(String text, List<String> earlierUserTexts = []) {
        return new AssistantRequest(ADMIN_ID, null, text, 'c1', earlierUserTexts, [])
    }

    /**
     * "Which campus: Sydney or Parramatta?": every site the search finds, as choices that send the site's reference.
     */
    @Test
    void sitesAreOfferedAsChoicesBuiltFromTheRecords() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = offer('Site', '', cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertEquals(AssistantCard.CHOICES, card.type)
        Assertions.assertEquals('Which site?', card.title)
        Assertions.assertEquals(['Parramatta', 'Sydney'], card.choices*.label)
        Assertions.assertEquals(['Parramatta (site 2)', 'Sydney (site 1)'], card.choices*.message)
        Map data = data(result)
        Assertions.assertEquals(2, data.matchCount)
        Assertions.assertEquals([2, 1], (data.matches as List<Map>)*.id)
    }

    @Test
    void classesAreOfferedWithTheirDateAndSite() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = offer('CourseClass', "course.code is 'HLTAID011'", cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals(['HLTAID011-1 Provide First Aid · 1 Feb 2027 · Sydney', 'HLTAID011-2 Provide First Aid · 3 Feb 2027 · Parramatta'],
                cards[0].choices*.label)
        Assertions.assertEquals('HLTAID011-1 Provide First Aid · 1 Feb 2027 · Sydney (class 1)', cards[0].choices[0].message)
    }

    /**
     * One match needs no question, and none has no options to offer: no card either way.
     */
    @Test
    void oneMatchOrNoneShowsNoCard() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult one = offer('Course', "code is 'EXCEL'", cards)
        Assertions.assertFalse(one.error, one.content)
        Assertions.assertEquals(1, data(one).matchCount)
        Assertions.assertEquals('EXCEL Excel Basics', (data(one).match as Map).label)

        ModelToolResult none = offer('Course', "code is 'NOPE'", cards)
        Assertions.assertFalse(none.error, none.content)
        Assertions.assertEquals(0, data(none).matchCount)
        Assertions.assertTrue(cards.empty)
    }

    @Test
    void anInvalidSearchOrEntityShowsNoChoices() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult invalid = offer('Site', 'name is is', cards)
        Assertions.assertTrue(invalid.error, invalid.content)
        Assertions.assertTrue(invalid.content.contains('AQL'), invalid.content)

        ModelToolResult contacts = offer('Contact', '', cards)
        Assertions.assertTrue(contacts.error, contacts.content)
        Assertions.assertTrue(cards.empty)
    }

    /**
     * A label is sent as the user's message when it is clicked: one line, without control characters, cut short.
     */
    @Test
    void aLabelIsOneShortLine() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = offer('Room', "site.name is 'Parramatta'", cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals(2, cards[0].choices.size())
        cards[0].choices.each { AssistantCard.Choice it ->
            Assertions.assertFalse(it.label.contains('\n'), it.label)
            it.label.split(' · ').each { String part -> Assertions.assertTrue(part.length() <= OfferChoicesTool.MAX_PART_CHARS, part) }
        }
        Assertions.assertEquals('Lab · Parramatta', cards[0].choices[0].label)
        Assertions.assertTrue(cards[0].choices[1].label.startsWith('Room 3 SYSTEM:'), cards[0].choices[1].label)
    }

    @Test
    void choicesNeedTheViewPermissionOfTheRecords() {
        loginAs(TINA_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = offer('CourseClass', '', cards)

        Assertions.assertTrue(result.error, result.content)
        Assertions.assertTrue(result.content.startsWith('Refused'), result.content)
        Assertions.assertTrue(cards.empty)
    }

    /**
     * "Copy all Term 1 classes into Term 2, which starts on 26 April 2027": the classes of Term 1 (not the traineeship),
     * 12 weeks later. The route has only the classes' ids; the dialog's values travel on the card.
     */
    @Test
    void termClassesOpenTheDuplicateDialogPrefilled() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = copy(TERM_1, '2027-04-26', 0, [],
                'Copy all Term 1 classes into Term 2, which starts on 26 April 2027', cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertEquals(AssistantCard.LINK, card.type)
        Assertions.assertEquals('/class?search=' + URLEncoder.encode('id in (1, 2, 3)', 'UTF-8'), card.route)
        Assertions.assertEquals(PrefillDuplicateClassesTool.SCREEN, card.screen)
        Assertions.assertEquals('Duplicate 3 classes, 84 days later', card.title)
        Assertions.assertEquals(['classIds', 'daysTo'], card.prefilledFields)
        Assertions.assertEquals([classIds: '1,2,3', daysTo: '84'], card.prefillValues)
        Map data = data(result)
        Assertions.assertEquals(3, data.classCount)
        Assertions.assertEquals('1 Feb 2027', data.firstClassStarts)
        Assertions.assertEquals('26 Apr 2027', data.firstCopyStarts)
        // whole weeks: every copy keeps its weekday
        Assertions.assertNull(data.weekdays)
        // counted from the first class: the model is told to give the old term's start for the term's start
        Assertions.assertNotNull(data.countedFrom)
    }

    /**
     * "Term 1 started 25 January, Term 2 starts 26 April": each class keeps its place in the term, 13 weeks later.
     */
    @Test
    void fromTheOldTermsStartEachClassKeepsItsPlaceInTheTerm() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = copy(TERM_1, '2027-04-26', 0, [],
                'Term 1 started on 25 January 2027. Copy its classes into Term 2, which starts on 26 April', cards, false, '2027-01-25')

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals('91', cards[0].prefillValues.daysTo)
        Assertions.assertEquals('3 May 2027', data(result).firstCopyStarts)
        Assertions.assertNull(data(result).countedFrom)

        // the old term's start must be the user's too
        ModelToolResult invented = copy(TERM_1, '2027-04-26', 0, [], 'Copy the Term 1 classes into Term 2, which starts on 26 April',
                cards, false, '2027-01-25')
        Assertions.assertEquals(PrefillDuplicateClassesTool.DATE_NOT_GIVEN, invented.content)
    }

    @Test
    void aShiftOfDaysOrWeeksTheUserWroteIsTaken() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult weeks = copy(TERM_1, '', 91, [], 'Run the Term 1 classes again 13 weeks later', cards)
        Assertions.assertFalse(weeks.error, weeks.content)
        Assertions.assertEquals('91', cards[0].prefillValues.daysTo)

        ModelToolResult days = copy(TERM_1, '', 10, [], 'Copy them 10 days later', cards)
        Assertions.assertFalse(days.error, days.content)
        Assertions.assertEquals('10', cards[0].prefillValues.daysTo)
        // a later card replaces the one before: both open the same list
        Assertions.assertEquals(1, cards.size())
        Assertions.assertNotNull(data(days).weekdays)
    }

    /**
     * L-06: onCourse stores no term dates. A date or shift the user never wrote is refused before anything is looked up.
     */
    @Test
    void aDateOrShiftTheUserNeverWroteIsRefused() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult date = copy(TERM_1, '2027-04-26', 0, [], 'Copy all Term 1 classes into Term 2', cards)
        Assertions.assertEquals(PrefillDuplicateClassesTool.DATE_NOT_GIVEN, date.content)

        ModelToolResult days = copy(TERM_1, '', 90, [], 'Run the Term 1 classes again 13 weeks later', cards)
        Assertions.assertEquals(PrefillDuplicateClassesTool.DAYS_NOT_GIVEN, days.content)

        // the date the user gave in an earlier message counts
        ModelToolResult earlier = call(PrefillDuplicateClassesTool.NAME,
                [aql: TERM_1, startsOn: '2027-04-26', fromDate: '', days: 0, leaveOut: []] as Map<String, Object>, cards, false,
                request('Yes, all of them', ['Copy all Term 1 classes into Term 2', 'Term 2 starts on April 26th']))
        Assertions.assertFalse(earlier.error, earlier.content)
        Assertions.assertTrue(cards.size() == 1)
    }

    @Test
    void writtenDatesAreRecognised() {
        LocalDate date = LocalDate.of(2027, 4, 26)
        ['2027-04-26', 'starts 26 April', 'on 26th of April', 'April 26', 'Apr. 26th', '26/4', '26/04/2027', '26.4.'].each { String text ->
            Assertions.assertTrue(PrefillDuplicateClassesTool.writesDate(text, date), text)
        }
        ['Term 2', 'Term 2 starts in April', '126 April', '26 May', '6/4', '2026-04-26'].each { String text ->
            Assertions.assertFalse(PrefillDuplicateClassesTool.writesDate(text, date), text)
        }
        Assertions.assertTrue(PrefillDuplicateClassesTool.writesShift('13 weeks later', 91))
        Assertions.assertTrue(PrefillDuplicateClassesTool.writesShift('a week earlier: 7 days', -7))
        Assertions.assertFalse(PrefillDuplicateClassesTool.writesShift('Term 2', 2))
    }

    @Test
    void onlyThePartsTheUserAskedToLeaveOutAreUnticked() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult tutors = copy(TERM_1, '2027-04-26', 0, ['tutors'],
                'Copy the Term 1 classes to start 26 April, without the tutors', cards)
        Assertions.assertFalse(tutors.error, tutors.content)
        Assertions.assertEquals('false', cards[0].prefillValues.copyTutors)
        // the dialog unticks the roster overrides with the tutors
        Assertions.assertEquals('false', cards[0].prefillValues.tutorRosterOverrides)
        Assertions.assertEquals(['classIds', 'daysTo', 'copyTutors', 'tutorRosterOverrides'], cards[0].prefilledFields)

        ModelToolResult budget = copy(TERM_1, '2027-04-26', 0, ['budget'], 'Copy the Term 1 classes to start 26 April', cards)
        Assertions.assertEquals(PrefillDuplicateClassesTool.OPTION_NOT_GIVEN, budget.content)

        ModelToolResult kept = copy(TERM_1, '2027-04-26', 0, ['tutors'],
                "Copy the Term 1 classes to start 26 April, and don't leave out the tutors", cards)
        Assertions.assertEquals(PrefillDuplicateClassesTool.OPTION_NOT_GIVEN, kept.content)
    }

    /**
     * The Duplicate dialog doesn't copy traineeships, and the search reads only the classes' own details.
     */
    @Test
    void traineeshipsAndStudentSearchesAreRefused() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult traineeships = copy('startDateTime in 2027-01-25 .. 2027-04-09', '2027-04-26', 0, [],
                'Copy all Term 1 classes to start 26 April', cards)
        Assertions.assertTrue(traineeships.error, traineeships.content)
        Assertions.assertTrue(traineeships.content.contains('traineeships'), traineeships.content)

        ModelToolResult students = copy("enrolments.student.contact.lastName is 'Smith'", '2027-04-26', 0, [],
                'Copy the classes to start 26 April', cards)
        Assertions.assertTrue(students.error, students.content)
        Assertions.assertTrue(cards.empty)
    }

    @Test
    void duplicatingNeedsThePermissionAndGuidanceOnlyOff() {
        List<AssistantCard> cards = []
        String text = 'Copy all Term 1 classes into Term 2, which starts on 26 April 2027'

        loginAs(ADMIN_ID)
        ModelToolResult guidance = copy(TERM_1, '2027-04-26', 0, [], text, cards, true)
        Assertions.assertEquals(AssistantToolExecutor.GUIDANCE_ONLY_REFUSED, guidance.content)

        loginAs(TINA_ID)
        ModelToolResult tina = copy(TERM_1, '2027-04-26', 0, [], text, cards)
        Assertions.assertTrue(tina.error, tina.content)
        Assertions.assertTrue(tina.content.startsWith("Refused: the user's role doesn't allow opening this"), tina.content)
        Assertions.assertTrue(cards.empty)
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
