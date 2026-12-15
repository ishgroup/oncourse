/*
 * Copyright ish group pty ltd. All rights reserved. http://www.ish.com.au No copying or use of this code is allowed without permission in writing from ish.
 */

package ish.oncourse.server.cayenne

import ish.common.types.SessionRepetitionType
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import java.text.SimpleDateFormat
import java.time.Duration

import static ish.common.types.SessionRepetitionType.*
import static org.junit.jupiter.api.Assertions.*

class UnavailableRuleTraitTest {

    static class Rule implements UnavailableRuleTrait {
        Date startDateTime
        Date endDateTime
        Boolean allDay = false
        SessionRepetitionType recurrenceFrequency
        Date untilDateTime
        Integer repetitionCount
    }

    private static final int NEXT_YEAR = Calendar.getInstance().get(Calendar.YEAR) + 1

    private static Date date(String value) {
        new SimpleDateFormat('yyyy-MM-dd HH:mm').parse(value)
    }

    private static boolean clashes(Rule rule, String day, String from, String to) {
        rule.isClashed(date("$NEXT_YEAR-$day $from"), date("$NEXT_YEAR-$day $to"))
    }

    @Test
    void yearlyHolidayFromYearOne() {
        Rule christmas = new Rule(startDateTime: date('0001-12-25 00:00'), endDateTime: date('0001-12-25 00:00'), allDay: true, recurrenceFrequency: YEAR_CHOICE)

        assertTrue(clashes(christmas, '12-25', '10:00', '12:00'))
        assertFalse(clashes(christmas, '12-23', '10:00', '12:00'))
        assertFalse(clashes(christmas, '12-26', '10:00', '12:00'))
    }

    @Test
    void hourlyRuleSinceYearsAgo() {
        Rule rule = new Rule(startDateTime: date('2016-01-01 09:00'), endDateTime: date('2016-01-01 09:10'), recurrenceFrequency: HOUR_CHOICE)

        assertTrue(clashes(rule, '07-15', '10:05', '10:20'))
        assertFalse(clashes(rule, '07-15', '10:15', '10:45'))
    }

    @Test
    void dailyRuleKeepsWallClockTimeAcrossDaylightSaving() {
        Rule rule = new Rule(startDateTime: date('2016-01-01 09:00'), endDateTime: date('2016-01-01 10:00'), recurrenceFrequency: DAY_CHOICE)

        assertTrue(clashes(rule, '07-15', '09:30', '09:45'))
        assertFalse(clashes(rule, '07-15', '10:30', '11:00'))
        assertTrue(clashes(rule, '01-15', '09:30', '09:45'))
    }

    @Test
    void weeklyRuleOnlyClashesOnItsWeekday() {
        Rule mondays = new Rule(startDateTime: date('2016-01-04 09:00'), endDateTime: date('2016-01-04 10:00'), recurrenceFrequency: WEEK_CHOICE)
        Calendar monday = Calendar.getInstance()
        monday.setTime(date("$NEXT_YEAR-03-01 09:15"))
        while (monday.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
            monday.add(Calendar.DAY_OF_YEAR, 1)
        }
        Date start = monday.time
        Date end = new Date(start.time + 15 * 60 * 1000)

        assertTrue(mondays.isClashed(start, end))
        assertFalse(mondays.isClashed(new Date(start.time + 86_400_000L), new Date(end.time + 86_400_000L)))
    }

    @Test
    void monthlyRuleOnlyClashesOnItsDay() {
        Rule rule = new Rule(startDateTime: date('2016-01-15 09:00'), endDateTime: date('2016-01-15 10:00'), recurrenceFrequency: MONTH_CHOICE)

        assertTrue(clashes(rule, '03-15', '09:30', '09:45'))
        assertFalse(clashes(rule, '03-16', '09:30', '09:45'))
    }

    @Test
    void monthlyRuleFromMonthEndUsesEachMonthsLastDay() {
        Rule rule = new Rule(startDateTime: date('2016-01-31 09:00'), endDateTime: date('2016-01-31 10:00'), recurrenceFrequency: MONTH_CHOICE)

        assertTrue(clashes(rule, '03-31', '09:30', '09:45'))
        assertTrue(clashes(rule, '04-30', '09:30', '09:45'))
        assertFalse(clashes(rule, '03-28', '09:30', '09:45'))
        assertFalse(clashes(rule, '01-30', '09:30', '09:45'))
    }

    @Test
    void dailyRuleInDaylightSavingGapKeepsItsTime() {
        Rule rule = new Rule(startDateTime: date('2016-01-01 02:30'), endDateTime: date('2016-01-01 02:45'), recurrenceFrequency: DAY_CHOICE)

        assertTrue(clashes(rule, '07-15', '02:30', '02:40'))
        assertTrue(clashes(rule, '11-15', '02:30', '02:40'))
        assertFalse(clashes(rule, '07-15', '03:30', '03:40'))
    }

    @Test
    void yearlyRuleFromYearOneKeepsItsDateAcrossCalendarChange() {
        Rule rule = new Rule(startDateTime: date('0001-10-10 00:00'), endDateTime: date('0001-10-10 00:00'), allDay: true, recurrenceFrequency: YEAR_CHOICE)

        assertTrue(clashes(rule, '10-10', '10:00', '12:00'))
        assertFalse(clashes(rule, '10-20', '10:00', '12:00'))
    }

    @Test
    void missingSessionStartDoesNotThrow() {
        Rule rule = new Rule(startDateTime: date('2016-01-01 09:00'), endDateTime: date('2016-01-01 10:00'), recurrenceFrequency: DAY_CHOICE)

        assertDoesNotThrow({ rule.isClashed(null, date("$NEXT_YEAR-07-15 09:45")) } as Executable)
    }

    @Test
    void oldOpenEndedRulesAreCheckedQuickly() {
        Rule hourly = new Rule(startDateTime: date('2016-01-01 09:00'), endDateTime: date('2016-01-01 09:10'), recurrenceFrequency: HOUR_CHOICE)
        Rule yearly = new Rule(startDateTime: date('0001-01-26 00:00'), endDateTime: date('0001-01-26 00:00'), allDay: true, recurrenceFrequency: YEAR_CHOICE)

        assertTimeout(Duration.ofSeconds(5), {
            100.times {
                clashes(hourly, '07-15', '10:15', '10:45')
                clashes(yearly, '07-15', '10:15', '10:45')
            }
        } as Executable)
    }
}
