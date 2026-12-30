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

import java.time.LocalDate

/**
 * A clash found by {@link TimetableClashService}.
 */
@CompileStatic
@ToString(includeNames = true, ignoreNulls = true)
class TimetableClash {

    TimetableClashType type

    /**
     * Day of the clash: the start date of {@link #session} in its site time zone.
     */
    LocalDate date

    /**
     * The session that clashes. For a clash between two checked sessions it is the one that starts first
     * (then the one with the lower id).
     */
    TimetableClashSession session

    /**
     * The session it clashes with for SESSION, ROOM and TUTOR clashes; null otherwise.
     */
    TimetableClashSession otherSession

    /**
     * What clashes: the class (SESSION), room (ROOM, ROOM_UNAVAILABLE), tutor's contact (TUTOR, TUTOR_UNAVAILABLE),
     * site (SITE_UNAVAILABLE), course (COURSE_UNAVAILABLE) or holiday the college entered (HOLIDAY). Null for a public
     * holiday.
     */
    Long referenceId

    /**
     * Class code, room name, tutor name, site name, course name or holiday description, e.g. Boxing Day (NSW public
     * holiday) for a public holiday.
     */
    String referenceName

    /**
     * The holiday or unavailability rule the session falls on; null for SESSION, ROOM and TUTOR clashes, and for a public
     * holiday, which isn't a rule: then the description is the public holiday's.
     */
    Long ruleId
    String ruleDescription

    /**
     * The public holiday of the college's state the session falls on, for a HOLIDAY clash that isn't with a holiday the
     * college entered; null otherwise.
     */
    PublicHoliday publicHoliday
}
