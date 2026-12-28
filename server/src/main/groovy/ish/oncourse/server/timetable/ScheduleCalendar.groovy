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

import java.time.LocalDate
import java.time.LocalTime

/**
 * What a proposed session would clash with, for {@link SchedulePlanner}: see {@link ScheduleProposalService}. The times
 * are local times of the class's site. A clash's {@link TimetableClash#session} is the proposed session, which isn't
 * saved: it has no id and no class.
 */
@CompileStatic
interface ScheduleCalendar {

    /**
     * @return what rules the whole day out for a session from start to end: holidays the college entered, public
     * holidays of its state, and unavailability of the course and of the class's site. Empty if nothing does
     */
    List<TimetableClash> dayClashes(LocalDate date, LocalTime start, LocalTime end)

    /**
     * Called once the days of the sessions are known, before the rooms and tutors are checked, so their bookings are
     * read at once for all of them.
     *
     * @param dates the days of the sessions, in order
     */
    void prepare(List<LocalDate> dates, LocalTime start, LocalTime end, Collection<ScheduleProposal.Room> rooms,
                 Collection<ScheduleProposal.Tutor> tutors)

    /**
     * @return the sessions booked in the room at that time, and its unavailability; empty if it is free
     */
    List<TimetableClash> roomClashes(ScheduleProposal.Room room, LocalDate date, LocalTime start, LocalTime end)

    /**
     * @return the sessions the tutor is rostered on at that time, and their unavailability; empty if they are free
     */
    List<TimetableClash> tutorClashes(ScheduleProposal.Tutor tutor, LocalDate date, LocalTime start, LocalTime end)
}
