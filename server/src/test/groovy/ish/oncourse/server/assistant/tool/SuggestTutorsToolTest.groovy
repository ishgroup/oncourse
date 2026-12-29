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

import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The input of suggest_tutors, which isn't strict, so any JSON may come.
 */
@CompileStatic
class SuggestTutorsToolTest {

    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 12, 29, 10, 0, 0, 0, ZoneId.of('Australia/Sydney'))

    private static String invalid(Map input) {
        return SuggestTutorsTool.invalid(input as Map<String, Object>, NOW)
    }

    @Test
    void aCourseOrAClassIsEnough() {
        Assertions.assertNull(invalid([course: 'First Aid', courseClass: '', period: '', date: '', start: '', end: '', site: '']))
        Assertions.assertNull(invalid([course: 'id:12']))
        Assertions.assertNull(invalid([courseClass: 'HLTAID011-3', period: 'this_year']))
        Assertions.assertNull(invalid([course: 'HLTAID011', period: '2026', date: '2027-01-15', start: '9:00', end: '16:30', site: 'Sydney']))
    }

    @Test
    void invalidInputIsExplainedWithoutQuotingIt() {
        for (Map input : [null, [:], [course: ' '], [course: 'A', courseClass: 'A-1']] as List<Map>) {
            Assertions.assertTrue(invalid(input).startsWith('Give either the course or the class'), String.valueOf(input))
        }
        Assertions.assertEquals('Give course as text, or an empty string.', invalid([course: ['A']]))
        Assertions.assertEquals('The course is too long.', invalid([course: 'x' * 101]))
        Assertions.assertTrue(invalid([courseClass: 'HLTAID011']).startsWith('Give the class code'))
        Assertions.assertEquals(SuggestTutorsTool.INVALID_PERIOD, invalid([course: 'A', period: 'lately']))
        Assertions.assertTrue(invalid([course: 'A', period: '2027']).startsWith("The period hasn't started"))
        // a slot is a day with both times
        Assertions.assertTrue(invalid([course: 'A', date: '2027-01-15']).startsWith('Give the start and end times'))
        Assertions.assertTrue(invalid([course: 'A', start: '09:00', end: '10:00']).startsWith('Give the date'))
    }

    /**
     * As find_available_tutors: tutors are contacts, and their names go to the model only with student data allowed.
     */
    @Test
    void followsThePermissionsOfFindAvailableTutors() {
        SuggestTutorsTool tool = new SuggestTutorsTool(null, null, null, null)
        FindAvailableTutorsTool available = new FindAvailableTutorsTool(null, null, null)

        Assertions.assertEquals(available.apiQuery([:]), tool.apiQuery([:]))
        Assertions.assertEquals(available.returnsStudentData, tool.returnsStudentData)
        Assertions.assertEquals(['CourseClass', 'Course'], tool.viewedEntities([:]))
        Assertions.assertFalse(AssistantToolRegistry.strict(tool))
        Assertions.assertTrue(AssistantToolRegistry.strict(available))
    }
}
