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
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import java.time.LocalDateTime
import java.time.ZonedDateTime

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * "Under-enrolled classes" and "Which January classes are under 50% full?": list_under_enrolled_classes runs as the
 * user, through the executor's permission checks. Records, users and roles: see assistantUnderEnrolledDataSet.xml. Now
 * is 2026-12-29 10:00 in the college's time zone.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantUnderEnrolledDataSet.xml')
class UnderEnrolledClassesToolRunTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long CARL_ID = 2L
    private static final Long VERA_ID = 3L
    private static final Long ELI_ID = 4L
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 29, 10, 0)

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private int maxClasses
    private List<AssistantCard> cards

    @BeforeEach
    void createPermissionService() {
        cards = []
        // one instance runs every test: a limit a test sets must not reach the next
        maxClasses = UnderEnrolledClassesTool.MAX_CLASSES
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

    private ModelToolResult list(String period, int belowPercent, String site) {
        int max = maxClasses
        UnderEnrolledClassesTool tool = new UnderEnrolledClassesTool(injector.getInstance(ICayenneService), permissionService, preferences) {
            @Override
            protected ZonedDateTime now() {
                return NOW.atZone(CollegeTimeZone.of(preferences))
            }

            @Override
            protected int maxClasses() {
                return max
            }
        }
        AssistantToolExecutor executor = new AssistantToolExecutor(permissionService, preferences,
                injector.getInstance(ICayenneService), new AssistantToolRegistry([tool as AssistantTool]))
        cards = []
        return executor.execute(new ModelToolCall('call-1', UnderEnrolledClassesTool.NAME,
                [period: period, belowPercent: belowPercent, site: site] as Map<String, Object>), false,
                new AssistantToolExecutor.RoleCache(), cards)
    }

    private static List<String> codes(Map data) {
        return (data.classes as List<Map>).collect { Map it -> it.get('class') as String }
    }

    /**
     * The chip gives no period: the next 4 weeks. A class with as many enrolments as its minimum, a cancelled one, one
     * without a start date and one that starts the day after aren't listed.
     */
    @Test
    void classesUnderTheirMinimumInTheNextFourWeeks() {
        loginAs(ADMIN_ID)

        ModelToolResult result = list('', 0, '')

        Map data = data(result)
        Assertions.assertEquals(['ATT1-105', 'ATT1-101', 'FA-201'], codes(data))
        Assertions.assertEquals(3, data.total)
        Assertions.assertEquals(5, data.classesChecked)
        Assertions.assertNull(data.truncated)
        Map period = data.period as Map
        Assertions.assertEquals('2026-12-29', period.from)
        Assertions.assertEquals('2027-01-25', period.to)
        Assertions.assertEquals(true, period.isDefault)
        Assertions.assertEquals('Australia/Sydney', data.timeZone)
        Assertions.assertEquals(UnderEnrolledClassesTool.SOURCE, data.source)
        Assertions.assertTrue((data.asOf as String).startsWith('2026-12-29T10:00:00'), data.asOf as String)
        List<String> notes = data.notes as List<String>
        Assertions.assertTrue(notes.contains(UnderEnrolledClassesTool.LEFT_OUT), notes.toString())
        Assertions.assertTrue(notes.any { String it -> it.startsWith('1 of the classes checked have no minimum places set') }, notes.toString())

        Map first = (data.classes as List<Map>)[1]
        Assertions.assertEquals('id:1', first.ref)
        Assertions.assertEquals('Basic computer skills', first.course)
        Assertions.assertEquals('Fri 2027-01-08 09:00', first.starts)
        Assertions.assertEquals('Main campus', first.site)
        // the cancelled and failed enrolments don't count
        Assertions.assertEquals([2, 4, 10], [first.enrolled, first.minimum, first.maximum])
        Assertions.assertEquals(true, first.onWebsite)
        Assertions.assertEquals(false, (data.classes as List<Map>)[2].onWebsite)

        // the students are counted, never named
        ['Jane', 'Smith', 'John', 'Brown'].each { String it -> Assertions.assertFalse(result.content.contains(it), result.content) }

        Assertions.assertEquals([AssistantCard.TABLE], cards*.type)
        Assertions.assertEquals('3 classes under their minimum places, 29 December 2026 to 25 January 2027', cards[0].title)
        Assertions.assertEquals(['Class', 'Course', 'Starts', 'Site', 'Enrolled', 'Min', 'Max'], cards[0].columns)
        Assertions.assertEquals(['ATT1-101', 'Basic computer skills', 'Fri 8 Jan 2027', 'Main campus', '2', '4', '10'], cards[0].rows[1])
    }

    /**
     * Other upcoming classes of the course with places for both students, the closest first: not the cancelled one, the
     * one with a single free place or the one that has started. A class that has started is flagged instead.
     */
    @Test
    void otherClassesOfTheCourseToMergeWith() {
        loginAs(ADMIN_ID)

        List<Map> classes = data(list('', 0, '')).classes as List<Map>

        List<Map> mergeWith = classes[1].mergeWith as List<Map>
        Assertions.assertEquals(['ATT1-102', 'ATT1-107'], mergeWith.collect { Map it -> it.get('class') })
        Assertions.assertEquals([8, 9], mergeWith*.freePlaces)
        Assertions.assertEquals('id:2', mergeWith[0].ref)
        Assertions.assertEquals(true, classes[0].started)
        Assertions.assertNull(classes[0].mergeWith)
        // nobody is enrolled in it, so there is nobody to move
        Assertions.assertEquals([], classes[2].mergeWith)
    }

    /**
     * Less than a percentage of the maximum places: classes exactly 20% full aren't under 20%.
     */
    @Test
    void classesUnderAPercentageOfTheirMaximum() {
        loginAs(ADMIN_ID)

        Assertions.assertEquals(['FA-203', 'FA-201', 'FA-202'], codes(data(list('january', 20, ''))))
        Assertions.assertEquals(['ATT1-101', 'ATT1-102', 'FA-203', 'FA-201', 'FA-202'], codes(data(list('2027-01', 50, ''))))
    }

    /**
     * Days are the college's: the class at midnight of 26 January in Sydney starts on 25 January in Perth.
     */
    @Test
    void periodIsInTheCollegeTimeZone() {
        loginAs(ADMIN_ID)

        Assertions.assertEquals(['FA-201'], codes(data(list('2027-01-25', 0, ''))))

        preferences.setOncourseServerDefaultTimezone('Australia/Perth')
        Map perth = data(list('2027-01-25', 0, ''))
        Assertions.assertEquals('Australia/Perth', perth.timeZone)
        Assertions.assertEquals(['FA-201', 'FA-202'], codes(perth))
        Assertions.assertEquals('Mon 2027-01-25 21:00', (perth.classes as List<Map>)[1].starts)
    }

    @Test
    void classesOfASite() {
        loginAs(ADMIN_ID)

        Map data = data(list('', 0, 'newcastle'))

        Assertions.assertEquals(['FA-201'], codes(data))
        Assertions.assertEquals([id: 2, name: 'Newcastle campus'], data.site)
    }

    @Test
    void moreClassesThanAreListed() {
        loginAs(ADMIN_ID)
        maxClasses = 2

        Map data = data(list('', 0, ''))

        Assertions.assertEquals(['ATT1-105', 'ATT1-101'], codes(data))
        Assertions.assertEquals(3, data.total)
        Assertions.assertTrue((data.truncated as String).startsWith('Only the first 2 of 3 classes are listed'), data.truncated as String)
        Assertions.assertEquals(2, cards[0].rows.size())
    }

    @Test
    void noneFound() {
        loginAs(ADMIN_ID)

        Map data = data(list('2027-06', 0, ''))

        Assertions.assertEquals(0, data.total)
        Assertions.assertEquals([], data.classes)
        Assertions.assertEquals('June 2027', (data.period as Map).label)
        Assertions.assertEquals([], cards)
    }

    /**
     * Only counts of enrolments go to the model, so the chip works in a college that doesn't allow student data.
     */
    @Test
    void answersWithoutStudentDataAllowed() {
        loginAs(ADMIN_ID)
        preferences.setAssistantStudentDataAllowed(false)

        Assertions.assertEquals(3, data(list('', 0, '')).total)
    }

    @Test
    void needsThePermissionToViewClassesAndEnrolments() {
        loginAs(CARL_ID)
        ModelToolResult enrolments = list('', 0, '')
        Assertions.assertTrue(enrolments.error)
        Assertions.assertTrue(enrolments.content.contains("doesn't allow viewing Enrolment records"), enrolments.content)
        Assertions.assertEquals([], cards)

        loginAs(ELI_ID)
        ModelToolResult classes = list('', 0, '')
        Assertions.assertTrue(classes.error)
        Assertions.assertTrue(classes.content.startsWith("Refused: the user's role doesn't allow this."), classes.content)
    }

    @Test
    void sitesAreNamedOnlyToAUserWhoMayViewThem() {
        loginAs(VERA_ID)

        ModelToolResult result = list('', 0, '')
        Map data = data(result)
        Assertions.assertEquals(3, data.total)
        Assertions.assertFalse(result.content.contains('campus'), result.content)
        Assertions.assertTrue((data.notes as List<String>).contains(UnderEnrolledClassesTool.SITES_HIDDEN))
        Assertions.assertEquals(['Class', 'Course', 'Starts', 'Enrolled', 'Min', 'Max'], cards[0].columns)

        ModelToolResult refused = list('', 0, 'Newcastle')
        Assertions.assertTrue(refused.error)
        Assertions.assertEquals("Refused: ${TimeSlotInput.SITE_VIEW_REFUSED}".toString(), refused.content)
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
