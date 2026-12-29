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
 * The schedule of a new class on a schedule card of the onCourse Assistant ({@link AssistantCard#forSchedule}), which
 * {@link PlanScheduleTool} proposed: the course, the places, the sessions with their rooms and tutors, every change made
 * to the pattern asked for with its reason, and the clashes found before the changes. Nothing of it is saved: it holds
 * what a later "Create classes" needs, the course id and each session's date, times, room id and tutor's contact id.
 */
@CompileStatic
@EqualsAndHashCode
final class AssistantSchedule {

    final Long courseId
    /**
     * E.g. HLTAID011
     */
    final String courseCode
    final String courseName

    /**
     * The places asked for, or null if none were given
     */
    final Integer places

    /**
     * The site of the class's rooms, or null for a class without a room
     */
    final String siteName

    /**
     * The time zone of the sessions' times: the site's, or the college's for a class without a room
     */
    final String timeZone

    /**
     * By date
     */
    final List<Session> sessions

    /**
     * Each change made to the pattern asked for, and each clash left, with its reason, e.g. "Sat 26 Dec is a public
     * holiday (Boxing Day, NSW) → session 4 moved to Sat 2 Jan". They may name tutors, which only the user sees
     */
    final List<String> changes

    /**
     * How many sessions keep a clash that couldn't be resolved
     */
    final int unresolvedCount

    /**
     * The clashes found before the changes were made, by date
     */
    final List<AssistantConflict> conflicts

    /**
     * How many clashes were found, which may be more than {@link #conflicts} lists
     */
    final int conflictCount

    AssistantSchedule(Long courseId, String courseCode, String courseName, Integer places, String siteName, String timeZone,
                      List<Session> sessions, List<String> changes, int unresolvedCount, List<AssistantConflict> conflicts,
                      int conflictCount) {
        this.courseId = courseId
        this.courseCode = courseCode
        this.courseName = courseName
        this.places = places
        this.siteName = siteName
        this.timeZone = timeZone
        this.sessions = Collections.unmodifiableList(new ArrayList<Session>(sessions))
        this.changes = Collections.unmodifiableList(new ArrayList<String>(changes))
        this.unresolvedCount = unresolvedCount
        this.conflicts = Collections.unmodifiableList(new ArrayList<AssistantConflict>(conflicts))
        this.conflictCount = conflictCount
    }

    /**
     * A proposed session.
     */
    @EqualsAndHashCode
    static final class Session {

        /**
         * From 1, by date
         */
        final int number
        final LocalDate date

        /**
         * In {@link AssistantSchedule#timeZone}, 24-hour, e.g. 09:00
         */
        final String start
        final String end

        /**
         * Null for a session without a room
         */
        final Long roomId
        final String roomName

        /**
         * The tutor's contact, null for a session without a tutor
         */
        final Long tutorContactId
        final String tutorName

        /**
         * True if the session isn't as the pattern asked: moved to another day, room or tutor, or with a clash left
         */
        final boolean changed

        /**
         * True if the session keeps a clash that couldn't be resolved
         */
        final boolean unresolved

        Session(int number, LocalDate date, String start, String end, Long roomId, String roomName, Long tutorContactId,
                String tutorName, boolean changed, boolean unresolved) {
            this.number = number
            this.date = date
            this.start = start
            this.end = end
            this.roomId = roomId
            this.roomName = roomName
            this.tutorContactId = tutorContactId
            this.tutorName = tutorName
            this.changed = changed
            this.unresolved = unresolved
        }
    }
}
