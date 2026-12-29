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
import ish.oncourse.server.timetable.TimeSlotAvailabilityService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import java.time.LocalDateTime
import java.time.ZonedDateTime

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * "Suggest tutors for a First Aid class": suggest_tutors runs as the user, through the executor's permission and
 * student data checks. Records, users and roles: see assistantSuggestTutorsDataSet.xml. Now is 2026-12-29 10:00 in the
 * college's time zone.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantSuggestTutorsDataSet.xml')
class SuggestTutorsToolRunTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long ROSA_ID = 2L
    private static final Long VERA_ID = 3L
    private static final Long CODY_ID = 4L
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 29, 10, 0)

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private int maxTutors
    private List<AssistantCard> cards

    @BeforeEach
    void createPermissionService() {
        cards = []
        // one instance runs every test: a limit a test sets must not reach the next
        maxTutors = SuggestTutorsTool.MAX_TUTORS
        users = mock(ISystemUserService)
        preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantStudentDataAllowed(true)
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
    }

    @AfterEach
    void resetTimeZone() {
        preferences.setOncourseServerDefaultTimezone(null)
    }

    private ModelToolResult suggest(Map<String, Object> input) {
        int max = maxTutors
        SuggestTutorsTool tool = new SuggestTutorsTool(injector.getInstance(ICayenneService),
                injector.getInstance(TimeSlotAvailabilityService), permissionService, preferences) {
            @Override
            protected ZonedDateTime now() {
                return NOW.atZone(CollegeTimeZone.of(preferences))
            }

            @Override
            protected int maxTutors() {
                return max
            }
        }
        AssistantToolExecutor executor = new AssistantToolExecutor(permissionService, preferences,
                injector.getInstance(ICayenneService), new AssistantToolRegistry([tool as AssistantTool]))
        cards = []
        Map<String, Object> all = [course: '', courseClass: '', period: '', date: '', start: '', end: '', site: ''] as Map<String, Object>
        all.putAll(input)
        return executor.execute(new ModelToolCall('call-1', SuggestTutorsTool.NAME, all), false,
                new AssistantToolExecutor.RoleCache(), cards)
    }

    private static List<String> names(Map data) {
        return (data.tutors as List<Map>)*.name as List<String>
    }

    /**
     * No date or time needed. Most classes of the course first, then most classes of the course that shares a unit; a
     * tutor with two roles in a class taught it once. The tutor who finished, the cancelled class and the class that
     * hasn't started don't count.
     */
    @Test
    void tutorsRankedByTheClassesTheyTaught() {
        loginAs(ADMIN_ID)

        Map data = data(suggest([course: 'First Aid'] as Map<String, Object>))

        Assertions.assertEquals('HLTAID011', (data.course as Map).code)
        Assertions.assertEquals(['HLTAID009 Provide CPR'], data.coursesSharingUnit)
        Assertions.assertEquals(['Mai Nguyen', 'Tom Teacher', 'Una Early', 'Rita Related'], names(data))
        List<Map> tutors = data.tutors as List<Map>
        Assertions.assertEquals([2, 1, 1, 0], tutors*.classesOfCourse)
        Assertions.assertEquals([0, 1, 0, 2], tutors*.classesOfRelatedCourses)
        Assertions.assertEquals([11, 12, 16, 13], tutors*.contactId)
        Assertions.assertEquals('HLTAID011-2', (tutors[0].lastClass as Map).get('class'))
        Assertions.assertEquals('2026-11-03 09:00', (tutors[0].lastClass as Map).starts)
        Assertions.assertFalse(tutors[0].containsKey('available'))
        Map period = data.period as Map
        Assertions.assertEquals(['2025-12-29', '2026-12-29', true], [period.from, period.to, period.isDefault])
        Assertions.assertEquals(4, data.total)
        Assertions.assertEquals(SuggestTutorsTool.SOURCE, data.source)
        Assertions.assertTrue((data.asOf as String).startsWith('2026-12-29T10:00:00'), data.asOf as String)

        Assertions.assertEquals([AssistantCard.TABLE], cards*.type)
        Assertions.assertEquals(['Tutor', 'HLTAID011 classes', 'Related classes', 'Last class'], cards[0].columns)
        Assertions.assertEquals(['Mai Nguyen', '2', '0', 'HLTAID011-2, 3 Nov 2026'], cards[0].rows[0])
    }

    /**
     * With a slot it also tells who is free, and for a busy tutor only the kind of clash.
     */
    @Test
    void whoIsAvailableInASlot() {
        loginAs(ADMIN_ID)

        ModelToolResult result = suggest([course: 'HLTAID011', date: '2027-01-15', start: '09:00', end: '12:00'] as Map<String, Object>)

        Map data = data(result)
        List<Map> tutors = data.tutors as List<Map>
        Assertions.assertEquals(['Mai Nguyen', 'Tom Teacher', 'Una Early', 'Rita Related'], names(data))
        Assertions.assertEquals([false, false, true, true], tutors*.available)
        Assertions.assertEquals(['rostered on a session'], tutors[0].reasons)
        Assertions.assertEquals(['unavailable'], tutors[1].reasons)
        Assertions.assertEquals('Friday', (data.slot as Map).dayOfWeek)
        Assertions.assertEquals('Australia/Sydney', (data.slot as Map).timeZone)
        Assertions.assertEquals('No, unavailable', cards[0].rows[1].last())
        ['surgery', 'EXCEL'].each { String it -> Assertions.assertFalse(result.content.contains(it), result.content) }
    }

    @Test
    void tutorsForAClassInAPeriod() {
        loginAs(ADMIN_ID)

        Map data = data(suggest([courseClass: 'HLTAID011-4', period: '2024'] as Map<String, Object>))

        Assertions.assertEquals('id:4', (data.courseClass as Map).ref)
        Assertions.assertEquals('2027-01-20 09:00', (data.courseClass as Map).starts)
        Assertions.assertEquals(['Mai Nguyen'], names(data))
        Assertions.assertEquals(1, (data.tutors as List<Map>)[0].classesOfCourse)
    }

    /**
     * Years are the college's: the class at 1:00 of 1 January 2026 in Sydney started in 2025 in Perth.
     */
    @Test
    void periodIsInTheCollegeTimeZone() {
        loginAs(ADMIN_ID)

        Assertions.assertTrue(names(data(suggest([course: 'HLTAID011', period: 'this_year'] as Map<String, Object>))).contains('Una Early'))

        preferences.setOncourseServerDefaultTimezone('Australia/Perth')
        Assertions.assertFalse(names(data(suggest([course: 'HLTAID011', period: 'this_year'] as Map<String, Object>))).contains('Una Early'))
    }

    @Test
    void moreTutorsThanAreListed() {
        loginAs(ADMIN_ID)
        maxTutors = 1

        Map data = data(suggest([course: 'HLTAID011'] as Map<String, Object>))

        Assertions.assertEquals(['Mai Nguyen'], names(data))
        Assertions.assertEquals(4, data.total)
        Assertions.assertTrue((data.truncated as String).startsWith('Only the first 1 of 4 tutors are listed'), data.truncated as String)
    }

    @Test
    void nobodyTaughtTheCourse() {
        loginAs(ADMIN_ID)

        Map data = data(suggest([course: 'EXCEL', period: '2024'] as Map<String, Object>))

        Assertions.assertEquals([], data.tutors)
        Assertions.assertTrue((data.notes as List<String>).contains(SuggestTutorsTool.NO_TUTORS))
        Assertions.assertEquals([], cards)
    }

    @Test
    void severalOrNoCoursesMatch() {
        loginAs(ADMIN_ID)

        ModelToolResult several = suggest([course: 'provide'] as Map<String, Object>)
        Assertions.assertTrue(several.error)
        Assertions.assertTrue(several.content.contains('HLTAID009 Provide CPR, HLTAID011 Provide First Aid'), several.content)

        ModelToolResult none = suggest([course: 'Welding'] as Map<String, Object>)
        Assertions.assertTrue(none.error)
        Assertions.assertTrue(none.content.contains('There is no course Welding.'), none.content)
    }

    @Test
    void refusedWithoutStudentDataAllowed() {
        loginAs(ADMIN_ID)
        preferences.setAssistantStudentDataAllowed(false)

        ModelToolResult result = suggest([course: 'HLTAID011'] as Map<String, Object>)

        Assertions.assertTrue(result.error)
        Assertions.assertEquals(AssistantToolExecutor.STUDENT_DATA_REFUSED, result.content)
        Assertions.assertEquals([], cards)
    }

    @Test
    void needsThePermissionToViewContactsAndClasses() {
        loginAs(ROSA_ID)
        ModelToolResult contacts = suggest([course: 'HLTAID011'] as Map<String, Object>)
        Assertions.assertTrue(contacts.error)
        Assertions.assertTrue(contacts.content.startsWith("Refused: the user's role doesn't allow this."), contacts.content)

        loginAs(CODY_ID)
        ModelToolResult classes = suggest([course: 'HLTAID011'] as Map<String, Object>)
        Assertions.assertTrue(classes.error)
        Assertions.assertTrue(classes.content.contains("doesn't allow viewing CourseClass records"), classes.content)
    }

    /**
     * Vera's role can't view units, so only the course's own classes count, nor sites, so a site is refused.
     */
    @Test
    void unitsAndSitesNeedTheirViewPermission() {
        loginAs(VERA_ID)

        Map data = data(suggest([course: 'HLTAID011'] as Map<String, Object>))
        Assertions.assertEquals(['Mai Nguyen', 'Tom Teacher', 'Una Early'], names(data))
        Assertions.assertNull(data.coursesSharingUnit)
        Assertions.assertTrue((data.notes as List<String>).contains(SuggestTutorsTool.UNITS_HIDDEN))

        ModelToolResult site = suggest([course: 'HLTAID011', date: '2027-01-15', start: '09:00', end: '12:00', site: 'Main'] as Map<String, Object>)
        Assertions.assertTrue(site.error)
        Assertions.assertEquals("Refused: ${TimeSlotInput.SITE_VIEW_REFUSED}".toString(), site.content)
    }

    private void loginAs(Long id) {
        SystemUser user = getRecordWithId(cayenneContext, SystemUser, id)
        when(users.getCurrentUser()).thenReturn(user)
    }

    private static Map data(ModelToolResult result) {
        Assertions.assertFalse(result.error, result.content)
        String content = result.content
        int start = content.indexOf(AssistantToolExecutor.DATA_START) + AssistantToolExecutor.DATA_START.length()
        return new JsonSlurper().parseText(content.substring(start, content.lastIndexOf(AssistantToolExecutor.DATA_END)).trim()) as Map
    }
}
