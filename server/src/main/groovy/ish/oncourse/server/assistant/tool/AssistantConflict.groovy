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
import groovy.transform.EqualsAndHashCode

import java.time.LocalDate

/**
 * A timetable clash on a conflicts card of the onCourse Assistant ({@link AssistantCard#forConflicts}), with a link to
 * the class of each of its sessions.
 */
@CompileStatic
@EqualsAndHashCode
final class AssistantConflict {

    static final String ROOM = 'room'
    static final String TUTOR = 'tutor'
    static final String HOLIDAY = 'holiday'
    /**
     * Only on a schedule card: a room, a tutor, the site or the course is unavailable
     */
    static final String UNAVAILABLE = 'unavailable'

    /**
     * room, tutor, holiday or unavailable
     */
    final String type

    /**
     * Day of the clash, in the time zone of its first session's site
     */
    final LocalDate date

    /**
     * The room's name, the tutor's name or the holiday's description; for unavailable, what is unavailable
     */
    final String name

    /**
     * The sessions that clash, the one that starts first first: two for a room or tutor clash, one for a holiday. On a
     * schedule card, only the saved session a proposed one clashes with: none for a holiday or unavailability
     */
    final List<Session> sessions

    AssistantConflict(String type, LocalDate date, String name, List<Session> sessions) {
        this.type = type
        this.date = date
        this.name = name
        this.sessions = Collections.unmodifiableList(new ArrayList<Session>(sessions))
    }

    /**
     * A session of a clash, with the route that opens its class.
     */
    @EqualsAndHashCode
    static final class Session {

        final Long classId

        /**
         * Class code with the course code, e.g. HLTAID011-3
         */
        final String classCode

        /**
         * Route that opens the class, e.g. /class/12
         */
        final String route

        /**
         * Start and end times in the session's site time zone, e.g. 09:00
         */
        final String start
        final String end

        final String roomName

        Session(Long classId, String classCode, String route, String start, String end, String roomName) {
            this.classId = classId
            this.classCode = classCode
            this.route = route
            this.start = start
            this.end = end
            this.roomName = roomName
        }
    }
}
