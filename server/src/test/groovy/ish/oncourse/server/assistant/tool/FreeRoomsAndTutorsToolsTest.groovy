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
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.server.timetable.PublicHolidays
import ish.oncourse.server.timetable.TimeSlotAvailabilityService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * "Which rooms are free on Thu 19 Dec, 9:00-4:30?" and "Which tutors can teach then?": find_free_rooms and
 * find_available_tutors run as the user, through the executor's permission and student data checks, and give their
 * source and as-of time. Records, users and roles: see TimeSlotAvailabilityServiceTest.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/timetable/TimeSlotAvailabilityServiceTest.xml')
class FreeRoomsAndTutorsToolsTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    // Rooms only: Room and Site view, no Contact view
    private static final Long ROSA_ID = 2L
    // No sites: Room view, no Site view
    private static final Long NINA_ID = 3L

    private static final String REPLY = 'Rooms S2 and S3 are free at the Sydney campus, as of now.'

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private FindFreeRoomsTool freeRooms
    private FindAvailableTutorsTool availableTutors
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
        TimeSlotAvailabilityService availability = injector.getInstance(TimeSlotAvailabilityService)
        freeRooms = new FindFreeRoomsTool(cayenneService, availability, permissionService)
        availableTutors = new FindAvailableTutorsTool(cayenneService, availability, permissionService)
        linkToRecord = new LinkToRecordTool(cayenneService)
    }

    private AssistantToolExecutor executor() {
        return new AssistantToolExecutor(permissionService, preferences, injector.getInstance(ICayenneService),
                new AssistantToolRegistry([freeRooms, availableTutors, linkToRecord] as List<AssistantTool>))
    }

    private ModelToolResult rooms(String date, String start, String end, String site) {
        return executor().execute(new ModelToolCall('call-1', FindFreeRoomsTool.NAME,
                [date: date, start: start, end: end, site: site] as Map<String, Object>), false)
    }

    private ModelToolResult tutors(String date, String start, String end, String site, String tutor) {
        return executor().execute(new ModelToolCall('call-1', FindAvailableTutorsTool.NAME,
                [date: date, start: start, end: end, site: site, tutor: tutor] as Map<String, Object>), false)
    }

    @Test
    void freeRoomsBySite() {
        loginAs(ADMIN_ID)

        ModelToolResult result = rooms('2120-12-19', '09:00', '16:30', '')

        Assertions.assertFalse(result.error, result.content)
        Map data = data(result)
        Assertions.assertEquals('2120-12-19', data.date)
        Assertions.assertEquals('Thursday', data.dayOfWeek)
        Assertions.assertEquals('09:00', data.start)
        Assertions.assertEquals('16:30', data.end)
        Assertions.assertEquals(3, data.freeRoomCount)
        Assertions.assertEquals(4, data.busyRoomCount)
        Assertions.assertEquals(FindFreeRoomsTool.SOURCE, data.source)
        Assertions.assertNotNull(data.asOf)
        Assertions.assertNull(data.truncated)

        List<Map> sites = data.sites as List<Map>
        Assertions.assertEquals(['Parramatta campus', 'Perth campus', 'Sydney campus'], sites*.name)
        Map parramatta = sites[0]
        Assertions.assertEquals([], parramatta.freeRooms)
        Assertions.assertEquals([[id: 7, name: 'Room M1', seats: 25, reasons: ['site unavailable']]], parramatta.busyRooms)
        Map perth = sites[1]
        Assertions.assertEquals('Australia/Perth', perth.timeZone)
        Assertions.assertEquals(['Staff meeting'], perth.holidays)
        Assertions.assertEquals([[id: 5, name: 'Room P1', seats: 10]], perth.freeRooms)
        Assertions.assertEquals([[id: 6, name: 'Room P2', seats: 10, reasons: ['booked for a session']]], perth.busyRooms)
        Map sydney = sites[2]
        Assertions.assertEquals('Australia/Sydney', sydney.timeZone)
        Assertions.assertNull(sydney.holidays)
        Assertions.assertEquals([2, 3], (sydney.freeRooms as List<Map>)*.id)
        Assertions.assertEquals([[id: 1, name: 'Room S1', seats: 15, reasons: ['booked for a session']],
                                 [id: 4, name: 'Room S4', seats: 30, reasons: ['room unavailable']]], sydney.busyRooms)

        // what the rooms are booked for or why they are unavailable isn't read out
        ['SLOT-1', 'Slot course', 'Maintenance', 'Campus closed'].each { String it ->
            Assertions.assertFalse(result.content.contains(it), "${it}: ${result.content}")
        }
    }

    @Test
    void freeRoomsOfSiteByName() {
        loginAs(ADMIN_ID)

        Map data = data(rooms('2120-12-19', '9:00', '16:30', 'perth'))

        Assertions.assertEquals([id: 2, name: 'Perth campus'], data.site)
        Assertions.assertEquals(['Perth campus'], (data.sites as List<Map>)*.name)
        Assertions.assertEquals(1, data.freeRoomCount)
    }

    @Test
    void unknownSiteListsTheSites() {
        loginAs(ADMIN_ID)

        ModelToolResult result = rooms('2120-12-19', '09:00', '16:30', 'Hobart')

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('There is no site Hobart. The sites are: Parramatta campus, Perth campus, Sydney campus.'),
                result.content)
    }

    @Test
    void invalidSlotIsExplainedWithoutQuotingIt() {
        loginAs(ADMIN_ID)

        ModelToolResult date = rooms('Sat 19 Dec', '09:00', '16:30', '')
        Assertions.assertTrue(date.error)
        Assertions.assertEquals('Give the date as year-month-day, e.g. 2026-12-19.', date.content)

        ModelToolResult times = tutors('2120-12-19', '16:30', '09:00', '', '')
        Assertions.assertTrue(times.error)
        Assertions.assertEquals('The end time must be after the start time, on the same day.', times.content)
    }

    @Test
    void availableTutors() {
        loginAs(ADMIN_ID)

        ModelToolResult result = tutors('2120-12-19', '09:00', '16:30', '', '')

        Assertions.assertFalse(result.error, result.content)
        Map data = data(result)
        Assertions.assertEquals('Australia/Sydney', data.timeZone)
        Assertions.assertEquals([[contactId: 3, name: 'Amy Adams'], [contactId: 4, name: 'Bob Brown']], data.availableTutors)
        Assertions.assertEquals(2, data.availableCount)
        Assertions.assertEquals([[contactId: 2, name: 'Jane Doe', reasons: ['unavailable']],
                                 [contactId: 6, name: 'Pat Perth', reasons: ['rostered on a session']],
                                 [contactId: 1, name: 'John Smith', reasons: ['rostered on a session']]], data.busyTutors)
        Assertions.assertEquals(3, data.busyCount)
        Assertions.assertNull(data.holidays)
        Assertions.assertEquals(FindAvailableTutorsTool.SOURCE, data.source)
        Assertions.assertNotNull(data.asOf)

        // only the contact id and name: no contact details, classes or leave explanations
        ['john.smith@example.edu', 'Annual leave', 'SLOT-1', 'Carl'].each { String it ->
            Assertions.assertFalse(result.content.contains(it), "${it}: ${result.content}")
        }
    }

    /**
     * Public holidays of the college's state, from the Default server time zone in Preferences > College, are given
     * with the holidays the college entered: Australia Day 2121 falls on a Sunday, so the NSW public holiday is on
     * Monday 27 January.
     */
    @Test
    void publicHolidaysOfTheCollegeState() {
        loginAs(ADMIN_ID)
        try {
            preferences.setOncourseServerDefaultTimezone('Australia/Sydney')

            Map roomsData = data(rooms('2121-01-27', '09:00', '10:00', ''))
            Assertions.assertEquals([['Australia Day (NSW public holiday)']] * 3, (roomsData.sites as List<Map>)*.holidays)
            Assertions.assertTrue((roomsData.publicHolidays as String).startsWith('Public holidays of NSW are checked too'),
                    roomsData.publicHolidays as String)
            Assertions.assertEquals(FindFreeRoomsTool.source(PublicHolidays.of('Australia/Sydney')), roomsData.source)
            Assertions.assertTrue((roomsData.source as String).contains('the NSW public holidays'), roomsData.source as String)

            Map tutorsData = data(tutors('2121-01-27', '09:00', '10:00', '', ''))
            Assertions.assertEquals(['Australia Day (NSW public holiday)'], tutorsData.holidays)
            Assertions.assertTrue((tutorsData.publicHolidays as String).contains('Australia/Sydney'), tutorsData.publicHolidays as String)
            Assertions.assertEquals(FindAvailableTutorsTool.source(PublicHolidays.of('Australia/Sydney')), tutorsData.source)

            // Christmas Day is a college holiday too: given once, as the college's
            Assertions.assertEquals(['Christmas Day'], data(tutors('2120-12-25', '09:00', '10:00', '', '')).holidays)
        } finally {
            preferences.setOncourseServerDefaultTimezone(null)
        }
    }

    @Test
    void noPublicHolidaysWithoutTheCollegeTimeZone() {
        loginAs(ADMIN_ID)

        Map roomsData = data(rooms('2121-01-27', '09:00', '10:00', ''))

        Assertions.assertEquals([null] * 3, (roomsData.sites as List<Map>)*.holidays)
        Assertions.assertTrue((roomsData.publicHolidays as String).contains('isn\'t set'), roomsData.publicHolidays as String)
        // the source doesn't claim public holidays that weren't checked
        Assertions.assertEquals(FindFreeRoomsTool.SOURCE, roomsData.source)
        Assertions.assertFalse((roomsData.source as String).contains('public holidays'), roomsData.source as String)
        Assertions.assertNull(data(tutors('2121-01-27', '09:00', '10:00', '', '')).holidays)
    }

    @Test
    void tutorByNameInSiteTimeZone() {
        loginAs(ADMIN_ID)

        Map data = data(tutors('2120-12-19', '09:00', '16:30', 'Perth campus', 'smith'))

        // 9:00 in Perth is 12:00 in Sydney, when John's session ends
        Assertions.assertEquals('Australia/Perth', data.timeZone)
        Assertions.assertEquals([id: 2, name: 'Perth campus'], data.site)
        Assertions.assertEquals([[contactId: 1, name: 'John Smith']], data.availableTutors)
        Assertions.assertEquals([], data.busyTutors)
        Assertions.assertEquals(['Staff meeting'], data.holidays)
    }

    @Test
    void tutorsRefusedWithoutStudentDataButRoomsAnswered() {
        loginAs(ADMIN_ID)
        preferences.setAssistantStudentDataAllowed(false)

        ModelToolResult tutorsResult = tutors('2120-12-19', '09:00', '16:30', '', '')
        Assertions.assertTrue(tutorsResult.error)
        Assertions.assertEquals(AssistantToolExecutor.STUDENT_DATA_REFUSED, tutorsResult.content)

        ModelToolResult roomsResult = rooms('2120-12-19', '09:00', '16:30', '')
        Assertions.assertFalse(roomsResult.error, roomsResult.content)
    }

    @Test
    void userWithoutContactViewGetsRoomsButNoTutors() {
        loginAs(ROSA_ID)

        Assertions.assertFalse(rooms('2120-12-19', '09:00', '16:30', '').error)

        ModelToolResult tutorsResult = tutors('2120-12-19', '09:00', '16:30', '', '')
        Assertions.assertTrue(tutorsResult.error)
        Assertions.assertTrue(tutorsResult.content.startsWith("Refused: the user's role doesn't allow this."), tutorsResult.content)
        Assertions.assertFalse(tutorsResult.content.contains('Amy'), tutorsResult.content)
    }

    @Test
    void userWithoutSiteViewGetsNoRooms() {
        loginAs(NINA_ID)

        ModelToolResult result = rooms('2120-12-19', '09:00', '16:30', '')

        Assertions.assertTrue(result.error)
        Assertions.assertEquals("Refused: ${TimeSlotInput.SITE_VIEW_REFUSED}".toString(), result.content)
    }

    /**
     * The whole loop: the model finds the free rooms, then links one of them, which shows as a card under its answer.
     */
    @Test
    void freeRoomsLinkedThroughTheLoop() {
        loginAs(ADMIN_ID)
        ScriptedModelProvider fake = new ScriptedModelProvider([
                'tool:find_free_rooms {"date": "2120-12-19", "start": "09:00", "end": "16:30", "site": "Sydney campus"}',
                'tool:link_to_record {"entity": "Room", "reference": "2"}',
                REPLY])
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(),
                new AssistantToolRegistry([freeRooms, availableTutors, linkToRecord] as List<AssistantTool>), executor())
        List<AssistantCard> cards = []

        ModelReply reply = loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT,
                [ModelMessage.user('Which rooms are free on Thu 19 Dec 2120, 9:00-4:30?')], false, cards)

        Assertions.assertEquals(REPLY, reply.text)
        Assertions.assertEquals(['/room/2'], cards*.route)
        ModelToolResult found = fake.requests[1].messages.last().toolResults[0]
        Assertions.assertFalse(found.error, found.content)
        Assertions.assertEquals([2, 3], ((data(found).sites as List<Map>)[0].freeRooms as List<Map>)*.id)
        Assertions.assertTrue([FindFreeRoomsTool.NAME, FindAvailableTutorsTool.NAME].every { String it -> it in fake.requests[0].tools*.name })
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
