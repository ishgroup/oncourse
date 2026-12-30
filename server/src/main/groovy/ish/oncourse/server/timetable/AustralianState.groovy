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

/**
 * An Australian state or territory, whose public holidays {@link AustralianPublicHolidays} works out.
 */
@CompileStatic
enum AustralianState {

    ACT, NSW, NT, QLD, SA, TAS, VIC, WA

    /**
     * The state of each Australian time zone id. Broken Hill and Lord Howe Island are in NSW, Eucla in WA.
     */
    static final Map<String, AustralianState> ZONES = [
            'Australia/ACT'        : ACT,
            'Australia/Canberra'   : ACT,
            'Australia/Sydney'     : NSW,
            'Australia/NSW'        : NSW,
            'Australia/Broken_Hill': NSW,
            'Australia/Yancowinna' : NSW,
            'Australia/Lord_Howe'  : NSW,
            'Australia/LHI'        : NSW,
            'Australia/Melbourne'  : VIC,
            'Australia/Victoria'   : VIC,
            'Australia/Brisbane'   : QLD,
            'Australia/Queensland' : QLD,
            'Australia/Lindeman'   : QLD,
            'Australia/Adelaide'   : SA,
            'Australia/South'      : SA,
            'Australia/Perth'      : WA,
            'Australia/West'       : WA,
            'Australia/Eucla'      : WA,
            'Australia/Hobart'     : TAS,
            'Australia/Tasmania'   : TAS,
            'Australia/Currie'     : TAS,
            'Australia/Darwin'     : NT,
            'Australia/North'      : NT,
    ].asImmutable()

    /**
     * @param timeZone a time zone id, e.g. Australia/Sydney
     * @return the state of the time zone, or null if it isn't an Australian one
     */
    static AustralianState of(String timeZone) {
        return timeZone == null ? null : ZONES[timeZone.trim()]
    }
}
