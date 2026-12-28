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

package ish.oncourse.server.timetable

import groovy.transform.CompileStatic
import groovy.transform.ToString

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * When the sessions of a class proposed by {@link SchedulePlanner} meet: every week on the given days from the first
 * date, at the same times, either a number of sessions or up to an end date. The times are local times of the site.
 */
@CompileStatic
@ToString(includeNames = true, ignoreNulls = true)
final class SchedulePattern {

    final LocalDate firstDate

    /**
     * The weekdays the class meets, at least one; the first date is one of them
     */
    final SortedSet<DayOfWeek> days

    /**
     * The number of sessions, or null when the class meets up to {@link #endDate}
     */
    final Integer sessions

    /**
     * The last day the class may meet, or null when it has a number of {@link #sessions}
     */
    final LocalDate endDate

    final LocalTime start
    final LocalTime end

    SchedulePattern(LocalDate firstDate, Collection<DayOfWeek> days, Integer sessions, LocalDate endDate, LocalTime start, LocalTime end) {
        if (firstDate == null || days == null || days.empty || !(firstDate.dayOfWeek in days)) {
            throw new IllegalArgumentException("The first date ${firstDate} isn't one of the days ${days}.")
        }
        if ((sessions == null) == (endDate == null) || (sessions != null && sessions < 1) || (endDate != null && endDate.isBefore(firstDate))) {
            throw new IllegalArgumentException("Give a number of sessions or an end date not before the first date: ${sessions}, ${endDate}.")
        }
        if (start == null || end == null || !start.isBefore(end)) {
            throw new IllegalArgumentException("Times ${start} - ${end} are not valid.")
        }
        this.firstDate = firstDate
        this.days = Collections.unmodifiableSortedSet(new TreeSet<DayOfWeek>(days))
        this.sessions = sessions
        this.endDate = endDate
        this.start = start
        this.end = end
    }

    /**
     * @return true if the class meets on the day of the week of the date
     */
    boolean meetsOn(LocalDate date) {
        return date.dayOfWeek in days
    }

    /**
     * @return the days of the pattern from the first date up to the last one, both included, in order
     */
    List<LocalDate> datesUpTo(LocalDate last) {
        List<LocalDate> result = []
        for (LocalDate day = firstDate; !day.isAfter(last); day = day.plusDays(1)) {
            if (meetsOn(day)) {
                result << day
            }
        }
        return result
    }
}
