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
import ish.oncourse.server.cayenne.Session
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.server.timetable.TimetableClashService
import org.apache.cayenne.query.ObjectSelect
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import java.time.LocalDate

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * "Check conflicts for all December classes": check_conflicts runs as the user, through the executor's permission
 * checks, and shows a conflicts card with the room, tutor and holiday clashes of the #05 clash check, each with links
 * to its classes. Classes, sessions and holidays: see TimetableClashServiceTest.xml; users and roles:
 * assistantConflictsDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = ['ish/oncourse/server/timetable/TimetableClashServiceTest.xml',
        'ish/oncourse/server/assistant/assistantConflictsDataSet.xml'])
class CheckConflictsToolTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    // Classes only: Class view, no Site or Contact view
    private static final Long CLARA_ID = 2L
    // Sites only: Site view, no Class view
    private static final Long NORA_ID = 3L

    private static final String REPLY = 'There are 11 conflicts in December 2120, listed below.'

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private CheckConflictsTool checkConflicts
    private LinkToRecordTool linkToRecord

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
        checkConflicts = new CheckConflictsTool(cayenneService, injector.getInstance(TimetableClashService), permissionService, preferences)
        linkToRecord = new LinkToRecordTool(cayenneService)
    }

    private AssistantToolExecutor executor() {
        return new AssistantToolExecutor(permissionService, preferences, injector.getInstance(ICayenneService),
                new AssistantToolRegistry([checkConflicts, linkToRecord] as List<AssistantTool>))
    }

    private ModelToolResult check(String period, String site, List<AssistantCard> cards = []) {
        return executor().execute(new ModelToolCall('call-1', CheckConflictsTool.NAME,
                [period: period, site: site] as Map<String, Object>), false, new AssistantToolExecutor.RoleCache(), cards)
    }

    @Test
    void decemberConflictsOfEveryKind() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = check('2120-12', '', cards)

        Assertions.assertFalse(result.error, result.content)
        Map data = data(result)
        Assertions.assertEquals([label: 'December 2120', from: '2120-12-01', to: '2120-12-31'], data.period)
        Assertions.assertEquals(11, data.conflictCount)
        Assertions.assertEquals([roomDoubleBookings: 6, tutorsRosteredTwice: 1, sessionsOnHolidays: 4], data.byKind)
        Assertions.assertEquals(CheckConflictsTool.SOURCE, data.source)
        Assertions.assertNotNull(data.asOf)
        Assertions.assertNull(data.site)
        Assertions.assertNull(data.note)
        Assertions.assertEquals([kind: 'room', date: '2120-12-02', classes: ['CLASH-1 10:00-12:00', 'CLASH-2 11:00-13:00'], room: 'Room S1'],
                (data.conflicts as List<Map>)[0])
        Assertions.assertEquals([kind: 'tutor', date: '2120-12-02', classes: ['CLASH-1 10:00-12:00', 'CLASH-2 11:00-13:00']],
                (data.conflicts as List<Map>)[1])
        // the model never gets the tutor's name, only the card shows it to the user
        Assertions.assertFalse(result.content.contains('John Smith'), result.content)

        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertEquals(AssistantCard.CONFLICTS, card.type)
        Assertions.assertEquals('Conflicts in December 2120', card.title)
        Assertions.assertEquals(11, card.conflictCount)
        Assertions.assertEquals(LocalDate.parse('2120-12-01'), card.fromDate)
        Assertions.assertEquals(LocalDate.parse('2120-12-31'), card.toDate)
        Assertions.assertNull(card.siteName)
        Assertions.assertNull(card.route)
        // the other clashes of the timetable check (sessions of a class, unavailability) aren't listed
        Assertions.assertEquals([
                '2120-12-02 room Room S1: CLASH-1 /class/1 10:00-12:00 Room S1, CLASH-2 /class/2 11:00-13:00 Room S1',
                '2120-12-02 tutor John Smith: CLASH-1 /class/1 10:00-12:00 Room S1, CLASH-2 /class/2 11:00-13:00 Room S1',
                '2120-12-10 room Room S2: CLASH-1 /class/1 09:00-17:00 Room S2, CLASH-2 /class/2 09:00-10:00 Room S2',
                '2120-12-10 room Room S2: CLASH-1 /class/1 09:00-17:00 Room S2, CLASH-2 /class/2 10:00-11:00 Room S2',
                '2120-12-10 room Room S2: CLASH-1 /class/1 09:00-17:00 Room S2, CLASH-2 /class/2 11:00-12:00 Room S2',
                '2120-12-10 room Room S2: CLASH-1 /class/1 09:00-17:00 Room S2, CLASH-2 /class/2 12:00-13:00 Room S2',
                '2120-12-12 holiday Staff meeting: CLASH-2 /class/2 14:30-15:30 Room S2',
                '2120-12-16 holiday College closure: CLASH-1 /class/1 09:00-10:00 Room S1',
                '2120-12-25 holiday Christmas Day: CLASH-1 /class/1 10:00-12:00 Room S1',
                '2120-12-25 holiday Christmas Day: CLASH-4 /class/4 22:00-23:00 Room P1',
                '2120-12-31 room Room P1: CLASH-2 /class/2 22:00-23:00 Room P1, CLASH-4 /class/4 22:00-23:00 Room P1',
        ], card.conflicts.collect { AssistantConflict it -> describe(it) })
    }

    @Test
    void siteFilterByName() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        Map data = data(check('2120-12', 'perth', cards))

        Assertions.assertEquals([id: 2, name: 'Perth campus'], data.site)
        Assertions.assertEquals(2, data.conflictCount)
        Assertions.assertEquals([roomDoubleBookings: 1, tutorsRosteredTwice: 0, sessionsOnHolidays: 1], data.byKind)
        Assertions.assertEquals('Conflicts in December 2120 at Perth campus', cards[0].title)
        Assertions.assertEquals('Perth campus', cards[0].siteName)
        Assertions.assertEquals(['holiday', 'room'], cards[0].conflicts*.type)
    }

    @Test
    void emptyRangeSaysNoConflictsWereFound() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        Map data = data(check('2120-12-20..2120-12-24', '', cards))

        Assertions.assertEquals(0, data.conflictCount)
        Assertions.assertEquals([], data.conflicts)
        Assertions.assertEquals('conflicts card saying no conflicts were found', data.shown)
        Assertions.assertEquals(1, cards.size())
        Assertions.assertEquals(0, cards[0].conflictCount)
        Assertions.assertEquals([], cards[0].conflicts)
        Assertions.assertEquals(LocalDate.parse('2120-12-20'), cards[0].fromDate)
        Assertions.assertEquals(LocalDate.parse('2120-12-24'), cards[0].toDate)
    }

    /**
     * Without the Default server time zone in Preferences > College, the college's state isn't known: only the holidays
     * the college entered count, and the model is told why.
     */
    @Test
    void noPublicHolidaysWithoutTheCollegeTimeZone() {
        loginAs(ADMIN_ID)

        Map data = data(check('2121-01-26..2121-01-27', '', []))

        Assertions.assertEquals(0, data.conflictCount)
        Assertions.assertTrue((data.publicHolidays as String).contains('Default server time zone in Preferences > College isn\'t set'),
                data.publicHolidays as String)
        // the source doesn't claim public holidays that weren't checked
        Assertions.assertEquals(CheckConflictsTool.SOURCE, data.source)
        Assertions.assertFalse((data.source as String).contains('public holidays'), data.source as String)
    }

    /**
     * Public holidays of the college's state, from the Default server time zone: Australia Day 2121 falls on a Sunday,
     * so the NSW public holiday is on Monday 27 January. Sunday's session (130) doesn't clash, Monday's (140) does.
     */
    @Test
    void publicHolidaysOfTheCollegeState() {
        loginAs(ADMIN_ID)
        try {
            preferences.setOncourseServerDefaultTimezone('Australia/Sydney')
            List<AssistantCard> cards = []

            Map january = data(check('2121-01-26..2121-01-27', '', cards))

            Assertions.assertEquals(1, january.conflictCount)
            Assertions.assertEquals([roomDoubleBookings: 0, tutorsRosteredTwice: 0, sessionsOnHolidays: 1], january.byKind)
            Assertions.assertEquals([[kind: 'holiday', date: '2121-01-27', classes: ['CLASH-1 10:00-12:00'],
                                      holiday: 'Australia Day (NSW public holiday)']], january.conflicts)
            Assertions.assertTrue((january.publicHolidays as String).startsWith('Public holidays of NSW are checked too'),
                    january.publicHolidays as String)
            Assertions.assertTrue((january.publicHolidays as String).contains('Australia/Sydney'), january.publicHolidays as String)
            Assertions.assertEquals('onCourse timetable: sessions of classes that aren\'t cancelled and haven\'t finished, and ' +
                    'the holidays entered in onCourse and the NSW public holidays, checked with the rules of the timetable clash check',
                    january.source)
            // the card links the class only: a public holiday has no record to open
            Assertions.assertEquals(['2121-01-27 holiday Australia Day (NSW public holiday): CLASH-1 /class/1 10:00-12:00 Room S2'],
                    cards[0].conflicts.collect { AssistantConflict it -> describe(it) })

            // Christmas Day is a college holiday too: still listed once, as the college's
            Map december = data(check('2120-12', '', []))
            Assertions.assertEquals(11, december.conflictCount)
            Assertions.assertEquals(4, (december.byKind as Map).sessionsOnHolidays)
        } finally {
            preferences.setOncourseServerDefaultTimezone(null)
        }
    }

    @Test
    void noPublicHolidaysOutsideAustralia() {
        loginAs(ADMIN_ID)
        try {
            preferences.setOncourseServerDefaultTimezone('Europe/London')

            Map data = data(check('2121-01-26..2121-01-27', '', []))

            Assertions.assertEquals(0, data.conflictCount)
            Assertions.assertTrue((data.publicHolidays as String).contains('Europe/London, which isn\'t in an Australian state or territory'),
                    data.publicHolidays as String)
        } finally {
            preferences.setOncourseServerDefaultTimezone(null)
        }
    }

    @Test
    void userWithoutClassViewIsRefused() {
        loginAs(NORA_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = check('2120-12', '', cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.startsWith("Refused: the user's role doesn't allow this."), result.content)
        Assertions.assertTrue(result.content.contains('Classes only'), result.content)
        Assertions.assertFalse(result.content.contains('CLASH'), result.content)
        Assertions.assertEquals([], cards)
    }

    @Test
    void userWithClassViewChecksEverySiteButNotOneSite() {
        loginAs(CLARA_ID)

        ModelToolResult everySite = check('2120-12', '', [])
        Assertions.assertFalse(everySite.error, everySite.content)
        Assertions.assertEquals(11, data(everySite).conflictCount)

        // a site is looked up by name, which needs the Site view permission
        ModelToolResult oneSite = check('2120-12', 'Perth campus', [])
        Assertions.assertTrue(oneSite.error)
        Assertions.assertEquals("Refused: ${TimeSlotInput.SITE_VIEW_REFUSED}".toString(), oneSite.content)
    }

    /**
     * Tutors' names need the Contact view permission: without it, a tutor clash shows without the tutor's name, and
     * the model never gets it either.
     */
    @Test
    void userWithoutContactViewSeesTutorClashesWithoutNames() {
        loginAs(CLARA_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = check('2120-12', '', cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals([roomDoubleBookings: 6, tutorsRosteredTwice: 1, sessionsOnHolidays: 4], data(result).byKind)
        Assertions.assertFalse(result.content.contains('John Smith'), result.content)
        AssistantConflict tutor = cards[0].conflicts.find { AssistantConflict it -> it.type == AssistantConflict.TUTOR }
        Assertions.assertNull(tutor.name)
        Assertions.assertEquals(['CLASH-1', 'CLASH-2'], tutor.sessions*.classCode)
        Assertions.assertEquals(['10:00', '11:00'], tutor.sessions*.start)
        Assertions.assertFalse(cards[0].conflicts.any { AssistantConflict it -> it.name?.contains('John') || it.name?.contains('Smith') })
        // rooms and holidays still show
        Assertions.assertEquals('Room S1', cards[0].conflicts[0].name)
    }

    @Test
    void invalidRangesAreExplainedWithoutQuotingThem() {
        loginAs(ADMIN_ID)

        ModelToolResult unknown = check('the holidays', '', [])
        Assertions.assertTrue(unknown.error)
        Assertions.assertEquals(CheckConflictsTool.INVALID_PERIOD, unknown.content)

        ModelToolResult over = check('2019-04', '', [])
        Assertions.assertTrue(over.error)
        Assertions.assertEquals(CheckConflictsTool.PERIOD_OVER, over.content)

        ModelToolResult tooLong = check('2120-01-01..2121-12-31', '', [])
        Assertions.assertTrue(tooLong.error)
        Assertions.assertEquals('The date range is too long: check at most a year at a time.', tooLong.content)
    }

    @Test
    void checkChangesNoRecords() {
        loginAs(ADMIN_ID)
        List<Date> modifiedBefore = sessionsModifiedOn()

        Assertions.assertFalse(check('2120-12', '', []).error)

        Assertions.assertEquals(AssistantToolKind.READ, checkConflicts.kind)
        Assertions.assertEquals(modifiedBefore, sessionsModifiedOn())
    }

    private List<Date> sessionsModifiedOn() {
        return ObjectSelect.columnQuery(Session, Session.MODIFIED_ON)
                .orderBy(Session.ID.asc())
                .select(injector.getInstance(ICayenneService).newContext)
    }

    /**
     * The whole loop: the model checks December, and the conflicts card shows under its answer.
     */
    @Test
    void conflictsCardThroughTheLoop() {
        loginAs(ADMIN_ID)
        ScriptedModelProvider fake = new ScriptedModelProvider([
                'tool:check_conflicts {"period": "2120-12", "site": ""}',
                REPLY])
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(),
                new AssistantToolRegistry([checkConflicts, linkToRecord] as List<AssistantTool>), executor())
        List<AssistantCard> cards = []

        ModelReply reply = loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT,
                [ModelMessage.user('Check conflicts for all December 2120 classes')], false, cards)

        Assertions.assertEquals(REPLY, reply.text)
        Assertions.assertEquals([AssistantCard.CONFLICTS], cards*.type)
        Assertions.assertEquals(11, cards[0].conflictCount)
        ModelToolResult found = fake.requests[1].messages.last().toolResults[0]
        Assertions.assertFalse(found.error, found.content)
        Assertions.assertTrue(CheckConflictsTool.NAME in fake.requests[0].tools*.name)
    }

    private void loginAs(Long id) {
        SystemUser user = getRecordWithId(cayenneContext, SystemUser, id)
        when(users.getCurrentUser()).thenReturn(user)
    }

    private static String describe(AssistantConflict conflict) {
        String sessions = conflict.sessions.collect { AssistantConflict.Session it ->
            "${it.classCode} ${it.route} ${it.start}-${it.end} ${it.roomName}".toString()
        }.join(', ')
        return "${conflict.date} ${conflict.type} ${conflict.name}: ${sessions}".toString()
    }

    private static Map data(ModelToolResult result) {
        String content = result.content
        int start = content.indexOf(AssistantToolExecutor.DATA_START) + AssistantToolExecutor.DATA_START.length()
        return new JsonSlurper().parseText(content.substring(start, content.lastIndexOf(AssistantToolExecutor.DATA_END)).trim()) as Map
    }
}
