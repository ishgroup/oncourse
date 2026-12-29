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
import groovy.transform.EqualsAndHashCode

import java.time.LocalDate

/**
 * A state-wide, full-day public holiday of an Australian state or territory: see {@link AustralianPublicHolidays}.
 */
@CompileStatic
@EqualsAndHashCode
final class PublicHoliday {

    final LocalDate date

    /**
     * E.g. Boxing Day, or Additional day for Boxing Day for the weekday added when Boxing Day falls on a weekend
     */
    final String name

    final AustralianState state

    PublicHoliday(LocalDate date, String name, AustralianState state) {
        this.date = date
        this.name = name
        this.state = state
    }

    /**
     * @return e.g. Boxing Day (NSW public holiday)
     */
    String getDescription() {
        return "${name} (${state} public holiday)".toString()
    }

    @Override
    String toString() {
        return "${date} ${description}".toString()
    }
}
