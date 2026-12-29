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
import ish.oncourse.server.PreferenceController
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import java.time.ZoneId

/**
 * The college's time zone, the Default server time zone in Preferences > College, which the periods and dates of the
 * tools are in.
 */
@CompileStatic
final class CollegeTimeZone {

    private static final Logger logger = LogManager.logger

    private CollegeTimeZone() {
    }

    /**
     * @return the college's time zone; the server's when it isn't set or isn't valid
     */
    static ZoneId of(PreferenceController preferenceController) {
        String timezone = preferenceController?.oncourseServerDefaultTimezone
        if (timezone) {
            try {
                return ZoneId.of(timezone)
            } catch (Exception ignored) {
                logger.warn("onCourse Assistant can't use the college's time zone {}, the server's is used", timezone)
            }
        }
        return ZoneId.systemDefault()
    }
}
