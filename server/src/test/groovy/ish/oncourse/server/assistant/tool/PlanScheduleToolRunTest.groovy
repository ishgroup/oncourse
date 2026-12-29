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
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.server.timetable.ScheduleProposalService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * "Schedule SLOT at the Sydney campus, Room S1, 9:00-4:30, 2 Thursdays from 19 Dec 2120, 12 places, with John Smith":
 * plan_schedule runs as the user, through the executor's permission and student data checks. The card names the
 * tutors; the model never gets their names. Records, users and roles: see TimeSlotAvailabilityServiceTest.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/timetable/TimeSlotAvailabilityServiceTest.xml')
class PlanScheduleToolRunTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    // Rooms only: Room and Site view, no Contact view
    private static final Long ROSA_ID = 2L
    // No sites: Room view, no Site view
    private static final Long NINA_ID = 3L

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private PlanScheduleTool planSchedule

    @BeforeEach
    void createTool() {
        users = mock(ISystemUserService)
        preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantStudentDataAllowed(true)
        // the public holidays of NSW are checked: Boxing Day is Thursday 26 Dec 2120
        preferences.setOncourseServerDefaultTimezone('Australia/Sydney')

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

        planSchedule = new PlanScheduleTool(injector.getInstance(ICayenneService), injector.getInstance(ScheduleProposalService),
                permissionService, preferences)
    }

    @AfterEach
    void resetTimeZone() {
        preferences.setOncourseServerDefaultTimezone(null)
    }

    private AssistantToolExecutor executor() {
        return new AssistantToolExecutor(permissionService, preferences, injector.getInstance(ICayenneService),
                new AssistantToolRegistry([planSchedule] as List<AssistantTool>))
    }

    private static ModelToolCall call(String site, String room, String tutor) {
        return new ModelToolCall('call-1', PlanScheduleTool.NAME, [
                course: 'SLOT', firstDate: '2120-12-19', days: 'Thursday', sessions: 2, endDate: '', start: '09:00',
                end   : '16:30', places: 12, site: site, room: room, tutor: tutor] as Map<String, Object>)
    }

    @Test
    void cardNamesTheTutorsAndTheModelDoesNot() {
        loginAs(ADMIN_ID)
        // tutors are named on the card only, so the proposal runs with student data off too
        preferences.setAssistantStudentDataAllowed(false)
        List<AssistantCard> cards = []

        ModelToolResult result = executor().execute(call('', 'Room S1', 'John Smith'), false, new AssistantToolExecutor.RoleCache(), cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals([AssistantCard.SCHEDULE], cards*.type)
        AssistantSchedule schedule = cards[0].schedule
        Assertions.assertTrue(cards[0].title.startsWith('Proposed schedule: SLOT'), cards[0].title)
        Assertions.assertEquals('Sydney campus', schedule.siteName)
        Assertions.assertEquals(['2120-12-19', '2121-01-02'], schedule.sessions*.date*.toString())
        Assertions.assertEquals(['Room S3', 'Room S1'], schedule.sessions*.roomName)
        Assertions.assertEquals(['Bob Brown', 'John Smith'], schedule.sessions*.tutorName)
        Assertions.assertEquals([4L, 1L], schedule.sessions*.tutorContactId)
        Assertions.assertEquals(3, schedule.changes.size())
        Assertions.assertTrue(schedule.changes.any { String it -> it.contains('John Smith') }, schedule.changes.toString())
        Assertions.assertEquals(['room', 'tutor', 'holiday'], schedule.conflicts*.type)

        Map data = data(result)
        Assertions.assertEquals(2, data.sessionCount)
        Assertions.assertEquals(['proposed', 'proposed'], (data.sessions as List<Map>)*.tutor)
        Assertions.assertEquals('Nothing was created or saved.', data.saved)
        Assertions.assertTrue((data.source as String).contains('public holidays'), data.source as String)
        ['John', 'Smith', 'Bob', 'Brown'].each { String name ->
            Assertions.assertFalse(result.content.contains(name), result.content)
        }
    }

    @Test
    void oneScheduleCardPerReply() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []
        AssistantToolExecutor.RoleCache roles = new AssistantToolExecutor.RoleCache()

        Assertions.assertFalse(executor().execute(call('Sydney campus', '', ''), false, roles, cards).error)
        AssistantCard first = cards[0]
        Assertions.assertFalse(executor().execute(call('', 'Room S1', ''), false, roles, cards).error)

        // the newer proposal replaces the card of the one before
        Assertions.assertEquals([AssistantCard.SCHEDULE], cards*.type)
        Assertions.assertNotSame(first, cards[0])
    }

    @Test
    void userWithoutContactViewGetsNoTutors() {
        loginAs(ROSA_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = executor().execute(call('', 'Room S1', 'John Smith'), false, new AssistantToolExecutor.RoleCache(), cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals([null, null], cards[0].schedule.sessions*.tutorName)
        Assertions.assertEquals([null, null], cards[0].schedule.sessions*.tutorContactId)
        Assertions.assertTrue((data(result).notes as List<String>).contains(PlanScheduleTool.TUTORS_NOT_CHECKED), result.content)
        Assertions.assertFalse(cards[0].schedule.changes.any { String it -> it.contains('Smith') || it.contains('Brown') })
    }

    @Test
    void userWithoutSiteViewIsRefusedASite() {
        loginAs(NINA_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = executor().execute(call('Sydney campus', '', ''), false, new AssistantToolExecutor.RoleCache(), cards)

        Assertions.assertTrue(result.error)
        Assertions.assertEquals("Refused: ${TimeSlotInput.SITE_VIEW_REFUSED}".toString(), result.content)
        Assertions.assertEquals([], cards)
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
