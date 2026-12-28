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
import ish.util.LocalDateUtils
import org.apache.commons.lang3.StringUtils

import java.time.LocalDate
import java.time.ZoneId

/**
 * The public holidays of the college's state or territory, which is worked out from the Default server time zone in
 * Preferences > College (e.g. Australia/Sydney: NSW). When that isn't set or isn't an Australian time zone, there are
 * none, and only the holidays the college entered in onCourse count. Every site of the college has its state's
 * public holidays, whatever the site's own time zone.
 */
@CompileStatic
final class PublicHolidays {

    /**
     * The Default server time zone preference, or null if it isn't set
     */
    final String timeZone

    /**
     * The college's state, or null if the time zone isn't an Australian one
     */
    final AustralianState state

    private final Map<Integer, Map<LocalDate, PublicHoliday>> years = new HashMap<>()

    private PublicHolidays(String timeZone) {
        this.timeZone = StringUtils.trimToNull(timeZone)
        this.state = AustralianState.of(this.timeZone)
    }

    /**
     * @param timeZone the Default server time zone preference
     */
    static PublicHolidays of(String timeZone) {
        return new PublicHolidays(timeZone)
    }

    /**
     * @return the public holiday on the day, or null if it isn't one
     */
    PublicHoliday on(LocalDate date) {
        if (state == null) {
            return null
        }
        return years.computeIfAbsent(date.year) { Integer year ->
            AustralianPublicHolidays.of(state, year).collectEntries { [(it.date): it] } as Map<LocalDate, PublicHoliday>
        }[date]
    }

    /**
     * The public holidays a session from start to end falls on. Like the all-day holidays the college enters, a public
     * holiday is a calendar day in the session's own time zone, from 0:00 to 23:59.
     *
     * @param timeZone the time zone of the session's site
     * @return the public holidays, in date order
     */
    List<PublicHoliday> clashing(Date start, Date end, TimeZone timeZone) {
        if (state == null || start == null || end == null) {
            return []
        }
        ZoneId zone = timeZone.toZoneId()
        LocalDate first = LocalDateUtils.dateToTimeValue(start, zone).toLocalDate()
        LocalDate last = LocalDateUtils.dateToTimeValue(end, zone).toLocalDate()
        List<PublicHoliday> result = []
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            PublicHoliday holiday = on(day)
            if (holiday != null) {
                result << holiday
            }
        }
        return result
    }

    /**
     * @return the holidays checked, for the source of an answer: the holidays entered in onCourse, with e.g. the NSW
     * public holidays when the state is known
     */
    String source() {
        return state == null ? 'the holidays entered in onCourse' : "the holidays entered in onCourse and the ${state} public holidays".toString()
    }

    /**
     * What the assistant tells the model about the public holidays it checked, so it can say which state they are of,
     * or why there are none.
     */
    String describe() {
        if (state != null) {
            return ("Public holidays of ${state} are checked too, as the Default server time zone in Preferences > College " +
                    "is ${timeZone}: state-wide full-day public holidays only, not part-day or regional ones such as show days.").toString()
        }
        String reason = timeZone == null ? 'isn\'t set' :
                (ZoneId.availableZoneIds.contains(timeZone) ? "is ${timeZone}, which isn't in an Australian state or territory" :
                        'isn\'t a time zone onCourse knows')
        return ("Only the holidays entered in onCourse are checked, not state public holidays: the Default server time " +
                "zone in Preferences > College ${reason}.").toString()
    }
}
