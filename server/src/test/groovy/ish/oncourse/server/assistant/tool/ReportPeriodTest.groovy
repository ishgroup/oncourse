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
import java.time.LocalDateTime

/**
 * Periods of report_figures, resolved on the server as the AI model doesn't know today's date. Today is Tuesday
 * 15 December 2026.
 */
@CompileStatic
class ReportPeriodTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15)

    @Test
    void namedPeriods() {
        assertPeriod('2026-12-15', '2026-12-16', 'today')
        assertPeriod('2026-12-14', '2026-12-15', 'yesterday')
        assertPeriod('2026-12-14', '2026-12-21', 'this_week')
        assertPeriod('2026-12-07', '2026-12-14', 'last_week')
        assertPeriod('2026-12-01', '2027-01-01', 'this_month')
        assertPeriod('2026-11-01', '2026-12-01', 'last_month')
        assertPeriod('2026-10-01', '2027-01-01', 'this_quarter')
        assertPeriod('2026-07-01', '2026-10-01', 'last_quarter')
        assertPeriod('2026-01-01', '2027-01-01', 'this_year')
        assertPeriod('2025-01-01', '2026-01-01', 'last_year')
        assertPeriod('2026-07-01', '2027-07-01', 'this_financial_year')
        assertPeriod('2025-07-01', '2026-07-01', ' Last_Financial_Year ')
    }

    @Test
    void financialYearBeforeJuly() {
        ReportPeriod period = ReportPeriod.parse('this_financial_year', LocalDate.of(2026, 3, 10))

        Assertions.assertEquals(LocalDate.of(2025, 7, 1), period.start)
        Assertions.assertEquals('financial year 2025-26 (1 July 2025 to 30 June 2026)', period.label)
    }

    /**
     * A month name alone is the latest such month that has started: November is this year's, January too, and
     * December is this month.
     */
    @Test
    void monthNames() {
        assertPeriod('2026-11-01', '2026-12-01', 'November')
        assertPeriod('2026-11-01', '2026-12-01', 'nov')
        assertPeriod('2026-12-01', '2027-01-01', 'december')
        assertPeriod('2025-12-01', '2026-01-01', 'december', LocalDate.of(2026, 11, 30))
        Assertions.assertEquals('November 2026', ReportPeriod.parse('november', TODAY).label)
    }

    @Test
    void datesAndRanges() {
        assertPeriod('2025-01-01', '2026-01-01', '2025')
        assertPeriod('2026-02-01', '2026-03-01', '2026-02')
        assertPeriod('2026-11-03', '2026-11-04', '2026-11-03')
        assertPeriod('2026-11-01', '2026-12-01', '2026-11-01..2026-11-30')
        assertPeriod('2026-11-01', '2026-11-16', '2026-11-01 to 2026-11-15')
        Assertions.assertEquals('1 November 2026 to 15 November 2026', ReportPeriod.parse('2026-11-01..2026-11-15', TODAY).label)
    }

    @Test
    void notPeriods() {
        for (String period : [null, '', 'next blue moon', '2026-13', '2026-02-30', '2026-11-30..2026-11-01', 'fortnight']) {
            Assertions.assertNull(ReportPeriod.parse(period, TODAY), period)
        }
        Assertions.assertFalse(ReportPeriod.parse('2000-01-01..2026-11-30', TODAY).reasonable)
        Assertions.assertTrue(ReportPeriod.parse('this_financial_year', TODAY).reasonable)
    }

    @Test
    void comparisons() {
        ReportPeriod november = ReportPeriod.parse('november', TODAY)
        assertDays('2025-11-01', '2025-12-01', november.comparedWith(ReportPeriod.SAME_PERIOD_LAST_YEAR))
        assertDays('2026-10-01', '2026-11-01', november.comparedWith(ReportPeriod.PREVIOUS_PERIOD))
        Assertions.assertEquals('October 2026', november.comparedWith(ReportPeriod.PREVIOUS_PERIOD).label)

        ReportPeriod quarter = ReportPeriod.parse('this_quarter', TODAY)
        Assertions.assertEquals('Q4 2026 (October 2026 to December 2026)', quarter.label)
        assertDays('2026-07-01', '2026-10-01', quarter.comparedWith(ReportPeriod.PREVIOUS_PERIOD))

        ReportPeriod week = ReportPeriod.parse('this_week', TODAY)
        assertDays('2026-12-07', '2026-12-14', week.comparedWith(ReportPeriod.PREVIOUS_PERIOD))
        assertDays('2025-12-14', '2025-12-21', week.comparedWith(ReportPeriod.SAME_PERIOD_LAST_YEAR))

        // ten days before ten days
        ReportPeriod days = ReportPeriod.parse('2026-11-11..2026-11-20', TODAY)
        assertDays('2026-11-01', '2026-11-11', days.comparedWith(ReportPeriod.PREVIOUS_PERIOD))
    }

    /**
     * The same day last year is one day, also for 29 February and the day before it in a leap year.
     */
    @Test
    void sameDayLastYearAroundTheLeapDay() {
        assertDays('2027-02-28', '2027-03-01', ReportPeriod.parse('2028-02-29', TODAY).comparedWith(ReportPeriod.SAME_PERIOD_LAST_YEAR))
        assertDays('2027-02-28', '2027-03-01', ReportPeriod.parse('2028-02-28', TODAY).comparedWith(ReportPeriod.SAME_PERIOD_LAST_YEAR))
        assertDays('2027-02-28', '2027-03-01', ReportPeriod.parse('2028-02-28..2028-02-28', TODAY).comparedWith(ReportPeriod.SAME_PERIOD_LAST_YEAR))
        // a month keeps its length: February 2028 is compared with February 2027
        assertDays('2027-02-01', '2027-03-01', ReportPeriod.parse('2028-02', TODAY).comparedWith(ReportPeriod.SAME_PERIOD_LAST_YEAR))
        assertDays('2027-02-01', '2027-03-01', ReportPeriod.parse('2028-02-01..2028-02-29', TODAY).comparedWith(ReportPeriod.SAME_PERIOD_LAST_YEAR))
    }

    @Test
    void status() {
        ReportPeriod december = ReportPeriod.parse('this_month', TODAY)
        Assertions.assertEquals(ReportPeriod.IN_PROGRESS, december.status(LocalDateTime.of(2026, 12, 15, 10, 0)))
        Assertions.assertEquals(ReportPeriod.COMPLETE, december.status(LocalDateTime.of(2027, 1, 1, 0, 0)))
        Assertions.assertEquals(ReportPeriod.NOT_STARTED, december.status(LocalDateTime.of(2026, 11, 30, 23, 59)))
        Assertions.assertEquals(ReportPeriod.IN_PROGRESS, december.status(LocalDateTime.of(2026, 12, 1, 0, 0)))
    }

    private static void assertPeriod(String start, String end, String period, LocalDate today = TODAY) {
        ReportPeriod parsed = ReportPeriod.parse(period, today)
        Assertions.assertNotNull(parsed, period)
        assertDays(start, end, parsed)
    }

    private static void assertDays(String start, String end, ReportPeriod period) {
        Assertions.assertEquals(LocalDate.parse(start), period.start)
        Assertions.assertEquals(LocalDate.parse(end), period.end)
    }
}
