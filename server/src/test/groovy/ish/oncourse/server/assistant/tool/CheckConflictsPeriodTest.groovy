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

import java.time.LocalDate

/**
 * The date ranges of check_conflicts: a month name is the next such month that isn't over, as the check covers only
 * sessions that haven't finished.
 */
@CompileStatic
class CheckConflictsPeriodTest {

    // a Friday
    private static final LocalDate TODAY = LocalDate.parse('2026-12-04')

    @Test
    void monthNameIsTheNextOneThatIsNotOver() {
        assertRange('2026-12-01', '2026-12-31', 'december')
        assertRange('2026-12-01', '2026-12-31', ' Dec ')
        assertRange('2027-01-01', '2027-01-31', 'january')
        assertRange('2027-11-01', '2027-11-30', 'november')
        // on the last day of a month it isn't over yet
        assertRange('2026-12-01', '2026-12-31', 'december', LocalDate.parse('2026-12-31'))
        assertRange('2027-12-01', '2027-12-31', 'december', LocalDate.parse('2027-01-01'))
    }

    @Test
    void labelHasTheYear() {
        Assertions.assertEquals('December 2026', CheckConflictsTool.period('december', TODAY).label)
        // a month of next year says so
        Assertions.assertEquals('January 2027', CheckConflictsTool.period('january', TODAY).label)
        Assertions.assertEquals('November 2027', CheckConflictsTool.period('november', TODAY).label)
    }

    @Test
    void namedRanges() {
        assertRange('2026-11-30', '2026-12-06', 'this_week')
        assertRange('2026-12-07', '2026-12-13', 'next_week')
        assertRange('2026-12-01', '2026-12-31', 'this_month')
        assertRange('2027-01-01', '2027-01-31', 'next_month')
        assertRange('2026-10-01', '2026-12-31', 'this_quarter')
        assertRange('2026-01-01', '2026-12-31', 'this_year')
    }

    @Test
    void datesAndMonths() {
        assertRange('2027-03-01', '2027-03-31', '2027-03')
        assertRange('2026-12-19', '2026-12-19', '2026-12-19')
        assertRange('2026-12-01', '2026-12-15', '2026-12-01..2026-12-15')
    }

    @Test
    void unknownRanges() {
        Assertions.assertNull(CheckConflictsTool.period('the holidays', TODAY))
        Assertions.assertNull(CheckConflictsTool.period('', TODAY))
        Assertions.assertNull(CheckConflictsTool.period(null, TODAY))
        Assertions.assertNull(CheckConflictsTool.period(12, TODAY))
        Assertions.assertNull(CheckConflictsTool.period('2026-12-15..2026-12-01', TODAY))
    }

    private static void assertRange(String first, String last, String period, LocalDate today = TODAY) {
        ReportPeriod range = CheckConflictsTool.period(period, today)
        Assertions.assertNotNull(range, period)
        Assertions.assertEquals(LocalDate.parse(first), range.start, period)
        Assertions.assertEquals(LocalDate.parse(last), range.lastDay, period)
    }
}
