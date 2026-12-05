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

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.regex.Matcher

/**
 * A period of whole days of a report figure, in the college's time zone: from its first day to the day after its last.
 * The AI model doesn't know today's date, so a period is resolved on the server from a name such as last_month or
 * november, or from dates.
 */
@CompileStatic
class ReportPeriod {

    static final String COMPLETE = 'complete'
    static final String IN_PROGRESS = 'in progress'
    static final String NOT_STARTED = 'not started'

    static final String NO_COMPARISON = 'none'
    static final String PREVIOUS_PERIOD = 'previous_period'
    static final String SAME_PERIOD_LAST_YEAR = 'same_period_last_year'
    static final List<String> COMPARISONS = [NO_COMPARISON, PREVIOUS_PERIOD, SAME_PERIOD_LAST_YEAR].asImmutable()

    static final List<String> NAMED = ['today', 'yesterday', 'this_week', 'last_week', 'this_month', 'last_month',
                                       'this_quarter', 'last_quarter', 'this_year', 'last_year',
                                       'this_financial_year', 'last_financial_year'].asImmutable()

    // the longest period of a figure, so a figure never reads the whole history of a college by mistake
    static final int MAX_YEARS = 10

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern('d MMMM uuuu', Locale.ENGLISH)
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern('MMMM uuuu', Locale.ENGLISH)

    enum Unit {
        DAY, WEEK, MONTH, QUARTER, YEAR, FINANCIAL_YEAR, RANGE
    }

    /**
     * First day of the period
     */
    final LocalDate start

    /**
     * The day after the last day of the period
     */
    final LocalDate end

    final Unit unit

    ReportPeriod(LocalDate start, LocalDate end, Unit unit) {
        this.start = start
        this.end = end
        this.unit = unit
    }

    LocalDate getLastDay() {
        return end.minusDays(1)
    }

    LocalDateTime getStartTime() {
        return start.atStartOfDay()
    }

    LocalDateTime getEndTime() {
        return end.atStartOfDay()
    }

    /**
     * @return complete, in progress or not started, at this time of the college's time zone
     */
    String status(LocalDateTime now) {
        if (now.isBefore(startTime)) {
            return NOT_STARTED
        }
        return now.isBefore(endTime) ? IN_PROGRESS : COMPLETE
    }

    /**
     * @return the period, e.g. November 2026, for the model to name in its answer
     */
    String getLabel() {
        switch (unit) {
            case Unit.DAY:
                return start.format(DAY)
            case Unit.WEEK:
                return "week starting ${start.format(DAY)}".toString()
            case Unit.MONTH:
                return start.format(MONTH)
            case Unit.QUARTER:
                return "Q${(start.monthValue - 1).intdiv(3) + 1} ${start.year} (${start.format(MONTH)} to ${lastDay.format(MONTH)})".toString()
            case Unit.YEAR:
                return String.valueOf(start.year)
            case Unit.FINANCIAL_YEAR:
                return "financial year ${start.year}-${String.valueOf(end.year).substring(2)} (1 July ${start.year} to 30 June ${end.year})".toString()
            default:
                return "${start.format(DAY)} to ${lastDay.format(DAY)}".toString()
        }
    }

    /**
     * @param comparison previous_period or same_period_last_year
     * @return the period to compare this one with
     */
    ReportPeriod comparedWith(String comparison) {
        if (comparison == SAME_PERIOD_LAST_YEAR) {
            LocalDate lastYear = start.minusYears(1)
            // a day is one day a year ago, also 28 February after a 29 February; a period ending on 29 February a year
            // ago ends on 28 February
            LocalDate lastYearEnd = unit == Unit.DAY ? lastYear.plusDays(1) : end.minusYears(1)
            if (!lastYearEnd.isAfter(lastYear)) {
                lastYearEnd = lastYear.plusDays(1)
            }
            // a week a year ago doesn't start on a Monday: it is the same dates
            return new ReportPeriod(lastYear, lastYearEnd, unit == Unit.WEEK ? Unit.RANGE : unit)
        }
        switch (unit) {
            case Unit.DAY:
                return new ReportPeriod(start.minusDays(1), start, unit)
            case Unit.WEEK:
                return new ReportPeriod(start.minusWeeks(1), start, unit)
            case Unit.MONTH:
                return new ReportPeriod(start.minusMonths(1), start, unit)
            case Unit.QUARTER:
                return new ReportPeriod(start.minusMonths(3), start, unit)
            case Unit.YEAR:
            case Unit.FINANCIAL_YEAR:
                return new ReportPeriod(start.minusYears(1), start, unit)
            default:
                return new ReportPeriod(start.minusDays(ChronoUnit.DAYS.between(start, end)), start, unit)
        }
    }

    /**
     * Resolves a period the model names.
     *
     * @param period a name from {@link #NAMED}, a month name (the latest such month that has started), a year
     * (2026), a month (2026-11), a day (2026-11-03) or days (2026-11-01..2026-11-30, both included)
     * @param today today in the college's time zone
     * @return the period, or null if it isn't one
     */
    static ReportPeriod parse(String period, LocalDate today) {
        String value = period?.trim()?.toLowerCase(Locale.ENGLISH)
        if (!value) {
            return null
        }
        ReportPeriod named = named(value, today)
        if (named) {
            return named
        }
        Month month = month(value)
        if (month) {
            LocalDate start = today.withMonth(month.value).withDayOfMonth(1)
            if (start.isAfter(today)) {
                start = start.minusYears(1)
            }
            return new ReportPeriod(start, start.plusMonths(1), Unit.MONTH)
        }
        try {
            if (value ==~ /\d{4}/) {
                LocalDate start = LocalDate.of(Integer.parseInt(value), 1, 1)
                return new ReportPeriod(start, start.plusYears(1), Unit.YEAR)
            }
            if (value ==~ /\d{4}-\d{2}/) {
                LocalDate start = LocalDate.parse(value + '-01')
                return new ReportPeriod(start, start.plusMonths(1), Unit.MONTH)
            }
            if (value ==~ /\d{4}-\d{2}-\d{2}/) {
                LocalDate day = LocalDate.parse(value)
                return new ReportPeriod(day, day.plusDays(1), Unit.DAY)
            }
            Matcher range = value =~ /^(\d{4}-\d{2}-\d{2})\s*(?:\.\.|to)\s*(\d{4}-\d{2}-\d{2})$/
            if (range.matches()) {
                LocalDate first = LocalDate.parse(range.group(1))
                LocalDate last = LocalDate.parse(range.group(2))
                return last.isBefore(first) ? null : new ReportPeriod(first, last.plusDays(1), Unit.RANGE)
            }
        } catch (DateTimeParseException ignored) {
            return null
        }
        return null
    }

    /**
     * @return true if the period isn't longer than {@link #MAX_YEARS} years and lies in years onCourse can store
     */
    boolean isReasonable() {
        return start.year >= 1900 && end.year <= 2200 && !end.isAfter(start.plusYears(MAX_YEARS))
    }

    private static ReportPeriod named(String name, LocalDate today) {
        LocalDate week = today.with(DayOfWeek.MONDAY)
        LocalDate month = today.withDayOfMonth(1)
        LocalDate quarter = month.withMonth(((today.monthValue - 1).intdiv(3) as int) * 3 + 1)
        LocalDate year = today.withDayOfYear(1)
        // Australian financial years start on 1 July
        LocalDate financialYear = today.monthValue >= 7 ? year.withMonth(7) : year.minusYears(1).withMonth(7)
        switch (name) {
            case 'today':
                return new ReportPeriod(today, today.plusDays(1), Unit.DAY)
            case 'yesterday':
                return new ReportPeriod(today.minusDays(1), today, Unit.DAY)
            case 'this_week':
                return new ReportPeriod(week, week.plusWeeks(1), Unit.WEEK)
            case 'last_week':
                return new ReportPeriod(week.minusWeeks(1), week, Unit.WEEK)
            case 'this_month':
                return new ReportPeriod(month, month.plusMonths(1), Unit.MONTH)
            case 'last_month':
                return new ReportPeriod(month.minusMonths(1), month, Unit.MONTH)
            case 'this_quarter':
                return new ReportPeriod(quarter, quarter.plusMonths(3), Unit.QUARTER)
            case 'last_quarter':
                return new ReportPeriod(quarter.minusMonths(3), quarter, Unit.QUARTER)
            case 'this_year':
                return new ReportPeriod(year, year.plusYears(1), Unit.YEAR)
            case 'last_year':
                return new ReportPeriod(year.minusYears(1), year, Unit.YEAR)
            case 'this_financial_year':
                return new ReportPeriod(financialYear, financialYear.plusYears(1), Unit.FINANCIAL_YEAR)
            case 'last_financial_year':
                return new ReportPeriod(financialYear.minusYears(1), financialYear, Unit.FINANCIAL_YEAR)
            default:
                return null
        }
    }

    /**
     * @param name a month's full or short English name, in lower case, e.g. december or dec
     * @return the month, or null if it isn't one
     */
    static Month month(String name) {
        for (Month month : Month.values()) {
            if (name == month.getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ENGLISH)
                    || name == month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).toLowerCase(Locale.ENGLISH)) {
                return month
            }
        }
        return null
    }
}
