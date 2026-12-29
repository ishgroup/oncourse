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
import ish.oncourse.server.assistant.tool.UnderEnrolledClassesTool.Places
import ish.oncourse.server.assistant.tool.UnderEnrolledClassesTool.UnderEnrolledInput
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import java.time.LocalDate

/**
 * The input of list_under_enrolled_classes, which isn't strict, so any JSON may come, and which classes are
 * under-enrolled. Today is Tuesday 29 December 2026.
 */
@CompileStatic
class UnderEnrolledClassesToolTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29)

    private static UnderEnrolledInput parse(Map input) {
        return UnderEnrolledInput.parse(input as Map<String, Object>, TODAY)
    }

    private static void assertPeriod(String from, String to, Object period) {
        UnderEnrolledInput input = parse([period: period])
        Assertions.assertNull(input.error, "${period}: ${input.error}".toString())
        Assertions.assertEquals([from, to], [input.period.start.toString(), input.period.lastDay.toString()], String.valueOf(period))
    }

    @Test
    void nothingGivenIsTheNextFourWeeksUnderMinimum() {
        for (Map input : [null, [:], [period: '', belowPercent: 0, site: ''], [period: ' ', belowPercent: '', site: null]] as List<Map>) {
            UnderEnrolledInput parsed = parse(input)
            Assertions.assertNull(parsed.error)
            Assertions.assertTrue(parsed.defaultPeriod)
            Assertions.assertEquals('2026-12-29', parsed.period.start.toString())
            Assertions.assertEquals('2027-01-25', parsed.period.lastDay.toString())
            Assertions.assertEquals(0, parsed.belowPercent)
            Assertions.assertNull(parsed.site)
        }
    }

    @Test
    void periods() {
        assertPeriod('2026-12-29', '2027-01-11', 'next_2_weeks')
        assertPeriod('2026-12-29', '2027-01-11', 'Next 2 weeks')
        assertPeriod('2026-12-29', '2026-12-29', 'next_1_day')
        assertPeriod('2026-12-29', '2027-03-28', 'next_3_months')
        assertPeriod('2027-01-01', '2027-01-31', 'January')
        assertPeriod('2026-12-01', '2026-12-31', 'december')
        assertPeriod('2027-01-04', '2027-01-10', 'next week')
        assertPeriod('2027-01-01', '2027-01-31', 'next_month')
        assertPeriod('2027-01-01', '2027-01-15', '2027-01-01..2027-01-15')
        assertPeriod('2027-01-01', '2027-01-15', '2027-01-01 to 2027-01-15')
    }

    @Test
    void invalidInputIsExplainedWithoutQuotingIt() {
        for (Object period : ['soon', 'next_0_weeks', '2027-02-30', 5, [], [a: 1]]) {
            Assertions.assertEquals(UnderEnrolledClassesTool.INVALID_PERIOD, parse([period: period]).error, String.valueOf(period))
        }
        Assertions.assertTrue(parse([period: 'next_24_months']).error.startsWith('The period is too long'))
        for (Object percent : [101, -5, 12.5, 'half', true, [50]]) {
            Assertions.assertTrue(parse([belowPercent: percent]).error.startsWith('Give belowPercent'), String.valueOf(percent))
        }
        Assertions.assertTrue(parse([site: [1]]).error.startsWith('Give the site'))
        Assertions.assertEquals('The site is too long.', parse([site: 'x' * 101]).error)
    }

    @Test
    void percentages() {
        for (Object percent : [50, 50L, 50.0, '50', '50%', ' 50 % ']) {
            Assertions.assertEquals(50, parse([belowPercent: percent]).belowPercent, String.valueOf(percent))
        }
        Assertions.assertEquals('2', parse([site: 2]).site)
    }

    private static Places places(long id, Integer minimum, Integer maximum, int enrolled, long start = 0) {
        return new Places(id, 1L, id.toString(), new Date(start), minimum, maximum, enrolled)
    }

    @Test
    void asManyAsTheMinimumOrThePercentageIsNotUnder() {
        Assertions.assertTrue(places(1, 5, 10, 4).under(0))
        Assertions.assertFalse(places(1, 5, 10, 5).under(0))
        Assertions.assertFalse(places(1, 5, 10, 5).under(50))
        Assertions.assertTrue(places(1, 5, 11, 5).under(50))
        Assertions.assertFalse(places(1, 0, 10, 0).under(0))
        Assertions.assertFalse(places(1, null, 10, 0).under(0))
        Assertions.assertFalse(places(1, 5, 0, 0).under(50))
        Assertions.assertFalse(places(1, 5, null, 0).under(50))
        Assertions.assertEquals('45.5', places(1, 5, 11, 5).percentFull().toPlainString())
        Assertions.assertNull(places(1, 5, 0, 5).percentFull())
    }

    @Test
    void mergeOptionsAreTheClosestClassesWithPlacesForEveryStudent() {
        Places merged = places(1, 5, 10, 3, 1000)
        List<Places> others = [merged, places(2, 1, 10, 8, 1100), places(3, 1, 10, 7, 5000), places(4, 1, 10, 0, 900),
                               places(5, 1, 10, 0, 3000), places(6, 1, 10, 0, 9000),
                               new Places(7L, 2L, '7', new Date(1000), 1, 10, 0)]

        Assertions.assertEquals([4L, 5L, 3L], UnderEnrolledClassesTool.mergeOptions(merged, others)*.id)
        Assertions.assertEquals([], UnderEnrolledClassesTool.mergeOptions(places(1, 5, 10, 0, 1000), others))
    }

    @Test
    void readsNoStudentDataAndIsNotStrict() {
        UnderEnrolledClassesTool tool = new UnderEnrolledClassesTool(null, null, null)

        Assertions.assertFalse(tool.returnsStudentData)
        Assertions.assertFalse(AssistantToolRegistry.strict(tool))
        Assertions.assertEquals(['CourseClass', 'Enrolment', 'Course'], tool.viewedEntities([:]))
        Assertions.assertNull(tool.invalidInput([period: '', belowPercent: 0, site: ''] as Map<String, Object>))
    }
}
