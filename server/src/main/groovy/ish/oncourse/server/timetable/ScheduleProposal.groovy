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
import groovy.transform.ToString

import java.time.LocalDate
import java.time.LocalTime

/**
 * The sessions of a new class that {@link SchedulePlanner} proposes, with every change it made to the pattern asked
 * for and why, and the clashes it found before making them. Nothing of it is saved.
 */
@CompileStatic
final class ScheduleProposal {

    /**
     * The sessions, by date, numbered from 1
     */
    final List<Session> sessions

    /**
     * What the planner changed or couldn't, in the order of the sessions
     */
    final List<Change> changes

    /**
     * The clashes found before the changes were made: of the days the sessions were moved off, and of the room and the
     * tutor first chosen on the days of the sessions. By date
     */
    final List<TimetableClash> clashes

    ScheduleProposal(List<Session> sessions, List<Change> changes, List<TimetableClash> clashes) {
        this.sessions = Collections.unmodifiableList(new ArrayList<Session>(sessions))
        this.changes = Collections.unmodifiableList(new ArrayList<Change>(changes))
        this.clashes = Collections.unmodifiableList(new ArrayList<TimetableClash>(clashes))
    }

    /**
     * @return the number of sessions left with a clash the planner couldn't resolve
     */
    int getUnresolvedCount() {
        return sessions.count { Session it -> !it.unresolved.empty } as int
    }

    /**
     * A room the class may meet in.
     */
    @EqualsAndHashCode(includes = 'id')
    @ToString(includes = ['id', 'name'])
    static final class Room {
        final Long id
        final String name
        /**
         * Seated capacity, or null if it isn't known
         */
        final Integer capacity

        Room(Long id, String name, Integer capacity) {
            this.id = id
            this.name = name
            this.capacity = capacity
        }

        /**
         * @param places the class's places, or null if they aren't given
         * @return true unless the room is known to seat fewer than the places
         */
        boolean seats(Integer places) {
            return places == null || capacity == null || capacity >= places
        }
    }

    /**
     * A tutor who may teach the class: a contact.
     */
    @EqualsAndHashCode(includes = 'contactId')
    @ToString(includes = ['contactId'])
    static final class Tutor {
        final Long contactId
        /**
         * Personal data, for the user only
         */
        final String name

        Tutor(Long contactId, String name) {
            this.contactId = contactId
            this.name = name
        }
    }

    /**
     * A proposed session. Its times are local times of its room's site, or of the college for a session without a room.
     */
    @ToString(includeNames = true, ignoreNulls = true, excludes = ['tutor'])
    static final class Session {
        int number
        LocalDate date
        LocalTime start
        LocalTime end
        /**
         * Null when no room was asked for or found
         */
        Room room
        /**
         * Null when no tutor was asked for or found
         */
        Tutor tutor
        /**
         * True if the session is on a day added after the pattern's last session, for a day ruled out
         */
        boolean moved
        boolean roomChanged
        boolean tutorChanged
        /**
         * The clashes of its room and tutor that the planner couldn't resolve, empty if none
         */
        List<TimetableClash> unresolved = []

        boolean isChanged() {
            return moved || roomChanged || tutorChanged || !unresolved.empty
        }
    }

    enum ChangeType {
        /**
         * The day is a holiday, or the course or site is unavailable: its session is on {@link Change#movedTo} instead,
         * the next free day of the pattern after the last session
         */
        MOVED,
        /**
         * The day is a holiday, or the course or site is unavailable, and the class meets up to an end date: it has no
         * session that day
         */
        SKIPPED,
        /**
         * The day is a holiday, or the course or site is unavailable, and no later day of the pattern within a year
         * is free: the class has fewer sessions
         */
        NOT_PLACED,
        /**
         * The room is booked or unavailable: the session is in {@link Change#toRoom}
         */
        ROOM,
        /**
         * The room is booked or unavailable and no other room of the site that seats the places is free: kept
         */
        ROOM_UNRESOLVED,
        /**
         * The room asked for is known to seat fewer than the places: kept
         */
        CAPACITY,
        /**
         * No room was asked for and no room of the site seats the places: the sessions have no room
         */
        NO_ROOM,
        /**
         * The tutor is rostered on another session or unavailable: the session has {@link Change#toTutor}
         */
        TUTOR,
        /**
         * The tutor is rostered on another session or unavailable and no other tutor of the course is free: kept
         */
        TUTOR_UNRESOLVED
    }

    /**
     * A change the planner made to the pattern asked for, or one it couldn't make, with the clash that caused it.
     */
    @ToString(includeNames = true, ignoreNulls = true, excludes = ['fromTutor', 'toTutor'])
    static final class Change {
        ChangeType type
        /**
         * The day of the clash: the day moved off, or of the session
         */
        LocalDate date
        /**
         * Number of the session changed, or of the one moved, on the day moved to; null for a day skipped or not placed,
         * or a change of every session
         */
        Integer session
        LocalDate movedTo
        Room fromRoom
        Room toRoom
        Tutor fromTutor
        Tutor toTutor
        /**
         * What caused it; null for {@link ChangeType#CAPACITY} and {@link ChangeType#NO_ROOM}
         */
        TimetableClash clash
    }
}
