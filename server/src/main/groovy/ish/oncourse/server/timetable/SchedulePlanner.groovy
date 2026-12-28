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
import ish.oncourse.server.timetable.ScheduleProposal.Change
import ish.oncourse.server.timetable.ScheduleProposal.ChangeType
import ish.oncourse.server.timetable.ScheduleProposal.Room
import ish.oncourse.server.timetable.ScheduleProposal.Session
import ish.oncourse.server.timetable.ScheduleProposal.Tutor

import java.time.LocalDate

/**
 * Proposes the sessions of a new class from a pattern, a room and a tutor, and resolves what they would clash with,
 * by the rules of the timetable clash check ({@link TimetableClashService}):
 * <ol>
 *     <li>A day of the pattern that a holiday of the college, a public holiday of its state, or unavailability of the
 *     course or the site rules out has no session. With a number of sessions, its session moves to the next free day
 *     of the pattern after the last session, so the class keeps its number of sessions and the other sessions their
 *     days; with an end date, the class has one session fewer.</li>
 *     <li>A session whose room is booked or unavailable moves to another room of the site that seats the places and is
 *     free: one already used for another session first, then in the order of the rooms given. With no room asked for,
 *     the room of the site that seats the places and is free on the most days is chosen first.</li>
 *     <li>A session whose tutor is rostered on another session or unavailable gets another tutor given, who is free, the
 *     same way. With no tutor asked for, the tutor given who is free on the most days is chosen first.</li>
 *     <li>What can't be resolved is kept, and the session is marked with its clashes.</li>
 * </ol>
 * The proposed sessions are of one class on different days, so they can't clash with each other: two sessions of a
 * class on the same day would need two days of the week the same. Every change is listed with the clash that caused
 * it, and the clashes found before resolving are kept, so the user can see both.
 */
@CompileStatic
class SchedulePlanner {

    /**
     * Most sessions a schedule is proposed for (N-07: up to 20 classes within 10 seconds)
     */
    static final int MAX_SESSIONS = 20

    /**
     * Days after the first date searched for the days of a number of sessions, so many holidays in a row can't make
     * the search go on and on
     */
    static final int MAX_DAYS = 366

    /**
     * @param room the room asked for, or null to choose one of {@code rooms}
     * @param rooms the rooms of the site in the order they are preferred, for a session whose room is busy, or to
     * choose from when no room is asked for; empty for a class without a room
     * @param places the class's places, or null if they aren't given
     * @param tutor the tutor asked for, or null to choose one of {@code tutors}
     * @param tutors the tutors who may teach the class in the order they are preferred, for a session whose tutor is
     * busy, or to choose from when no tutor is asked for; empty for none
     */
    static ScheduleProposal plan(SchedulePattern pattern, Room room, List<Room> rooms, Integer places, Tutor tutor,
                                 List<Tutor> tutors, ScheduleCalendar calendar) {
        List<Change> changes = []
        List<TimetableClash> clashes = []
        List<LocalDate> dates = dates(pattern, calendar, changes, clashes)

        List<Room> fitting = rooms.findAll { Room it -> it != room && it.seats(places) }
        List<Tutor> otherTutors = tutors.findAll { Tutor it -> it != tutor }
        Set<Room> checkedRooms = new LinkedHashSet<Room>(fitting)
        if (room != null) {
            checkedRooms.add(room)
        }
        Set<Tutor> checkedTutors = new LinkedHashSet<Tutor>(otherTutors)
        if (tutor != null) {
            checkedTutors.add(tutor)
        }
        calendar.prepare(dates, pattern.start, pattern.end, checkedRooms, checkedTutors)

        Set<LocalDate> movedTo = changes.findAll { Change it -> it.type == ChangeType.MOVED }*.movedTo.toSet()
        List<Session> sessions = []
        dates.eachWithIndex { LocalDate date, int index ->
            sessions << new Session(number: index + 1, date: date, start: pattern.start, end: pattern.end,
                    moved: date in movedTo)
        }

        Room firstRoom = room
        if (room == null && !rooms.empty) {
            firstRoom = mostFree(fitting, dates) { Room it, LocalDate date -> calendar.roomClashes(it, date, pattern.start, pattern.end).empty }
            if (firstRoom == null) {
                changes << new Change(type: ChangeType.NO_ROOM)
            }
        } else if (room != null && !room.seats(places)) {
            changes << new Change(type: ChangeType.CAPACITY, fromRoom: room)
        }
        Tutor firstTutor = tutor
        if (tutor == null && !tutors.empty) {
            firstTutor = mostFree(otherTutors, dates) { Tutor it, LocalDate date -> calendar.tutorClashes(it, date, pattern.start, pattern.end).empty }
        }

        List<Room> usedRooms = []
        List<Tutor> usedTutors = []
        sessions.each { Session session ->
            if (firstRoom != null) {
                List<TimetableClash> found = calendar.roomClashes(firstRoom, session.date, pattern.start, pattern.end)
                session.room = firstRoom
                if (!found.empty) {
                    clashes.addAll(found)
                    Room other = pick(fitting.findAll { Room it -> it != firstRoom }, usedRooms) { Room it ->
                        calendar.roomClashes(it, session.date, pattern.start, pattern.end).empty
                    }
                    if (other != null) {
                        session.room = other
                        session.roomChanged = true
                        usedRooms << other
                    } else {
                        session.unresolved.addAll(found)
                    }
                    changes << new Change(type: other != null ? ChangeType.ROOM : ChangeType.ROOM_UNRESOLVED, date: session.date,
                            session: session.number, fromRoom: firstRoom, toRoom: other, clash: found[0])
                }
            }
            if (firstTutor != null) {
                List<TimetableClash> found = calendar.tutorClashes(firstTutor, session.date, pattern.start, pattern.end)
                session.tutor = firstTutor
                if (!found.empty) {
                    clashes.addAll(found)
                    Tutor other = pick(otherTutors.findAll { Tutor it -> it != firstTutor }, usedTutors) { Tutor it ->
                        calendar.tutorClashes(it, session.date, pattern.start, pattern.end).empty
                    }
                    if (other != null) {
                        session.tutor = other
                        session.tutorChanged = true
                        usedTutors << other
                    } else {
                        session.unresolved.addAll(found)
                    }
                    changes << new Change(type: other != null ? ChangeType.TUTOR : ChangeType.TUTOR_UNRESOLVED, date: session.date,
                            session: session.number, fromTutor: firstTutor, toTutor: other, clash: found[0])
                }
            }
        }

        // by date, the changes of every session first; a sort that keeps the order of changes on the same day
        List<Change> sortedChanges = changes.sort(false, { Change a, Change b -> compareNullsFirst(a.date, b.date) } as Comparator<Change>)
        List<TimetableClash> sortedClashes = clashes.sort(false, { TimetableClash a, TimetableClash b ->
            int result = a.date <=> b.date
            return result != 0 ? result : a.type <=> b.type
        } as Comparator<TimetableClash>)
        return new ScheduleProposal(sessions, sortedChanges, sortedClashes)
    }

    /**
     * The days of the sessions: the days of the pattern that nothing rules out. A day ruled out is a change. With a
     * number of sessions, its session moves to the next free day of the pattern after the last session, so the other
     * sessions stay on the days asked for; with an end date, the day is skipped. A day passed over while looking for a
     * free one is listed with the clashes, not as a change.
     */
    static List<LocalDate> dates(SchedulePattern pattern, ScheduleCalendar calendar, List<Change> changes,
                                 List<TimetableClash> clashes) {
        List<LocalDate> asked = []
        if (pattern.sessions == null) {
            asked.addAll(pattern.datesUpTo(pattern.endDate))
        } else {
            for (LocalDate day = pattern.firstDate; asked.size() < pattern.sessions; day = day.plusDays(1)) {
                if (pattern.meetsOn(day)) {
                    asked << day
                }
            }
        }

        List<LocalDate> dates = []
        List<Change> moved = []
        asked.each { LocalDate day ->
            List<TimetableClash> found = calendar.dayClashes(day, pattern.start, pattern.end)
            if (found.empty) {
                dates << day
                return
            }
            clashes.addAll(found)
            Change change = new Change(type: pattern.sessions == null ? ChangeType.SKIPPED : ChangeType.MOVED, date: day, clash: found[0])
            changes << change
            if (change.type == ChangeType.MOVED) {
                moved << change
            }
        }

        LocalDate last = pattern.firstDate.plusDays(MAX_DAYS)
        LocalDate after = asked.empty ? pattern.firstDate : asked.last()
        moved.each { Change change ->
            LocalDate free = null
            for (LocalDate day = after.plusDays(1); free == null && !day.isAfter(last); day = day.plusDays(1)) {
                if (!pattern.meetsOn(day)) {
                    continue
                }
                List<TimetableClash> found = calendar.dayClashes(day, pattern.start, pattern.end)
                if (found.empty) {
                    free = day
                } else {
                    clashes.addAll(found)
                }
                after = day
            }
            if (free != null) {
                change.movedTo = free
                dates << free
            } else {
                change.type = ChangeType.NOT_PLACED
            }
        }
        dates.sort()
        // the number of the session on the day moved to
        moved.findAll { Change it -> it.movedTo != null }.each { Change it -> it.session = dates.indexOf(it.movedTo) + 1 }
        return dates
    }

    /**
     * @return the candidate free on the most days, the first of them in the order given; null if there are none
     */
    private static <T> T mostFree(List<T> candidates, List<LocalDate> dates, Closure<Boolean> free) {
        T best = null
        int bestCount = -1
        candidates.each { T candidate ->
            int count = dates.count { LocalDate date -> free.call(candidate, date) } as int
            if (count > bestCount) {
                best = candidate
                bestCount = count
            }
        }
        return best
    }

    /**
     * @return a free candidate, one already used first, then the first in the order given; null if none is free
     */
    private static <T> T pick(List<T> candidates, List<T> used, Closure<Boolean> free) {
        T found = used.find { T it -> it in candidates && free.call(it) }
        return found != null ? found : candidates.find { T it -> free.call(it) }
    }

    private static int compareNullsFirst(LocalDate a, LocalDate b) {
        if (a == null || b == null) {
            return a == null ? (b == null ? 0 : -1) : 1
        }
        return a <=> b
    }
}
