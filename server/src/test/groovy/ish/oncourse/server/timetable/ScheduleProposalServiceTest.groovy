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

import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.Room
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.timetable.ScheduleProposal.ChangeType
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.SelectById
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * A new class's sessions checked against the saved timetable of TimeSlotAvailabilityServiceTest.xml: Thursdays from
 * 19 Dec 2120, 9:00-16:30, with the NSW public holidays (Boxing Day, Thursday 26 Dec 2120).
 */
@DatabaseSetup(value = "ish/oncourse/server/timetable/TimeSlotAvailabilityServiceTest.xml")
class ScheduleProposalServiceTest extends TestWithDatabase {

    private static final LocalDate THURSDAY = LocalDate.parse('2120-12-19')
    private static final LocalTime NINE = LocalTime.parse('09:00')
    private static final LocalTime HALF_FOUR = LocalTime.parse('16:30')
    private static final TimeZone SYDNEY = TimeZone.getTimeZone('Australia/Sydney')
    private static final PublicHolidays NSW = PublicHolidays.of('Australia/Sydney')

    private ScheduleProposalService service
    private ObjectContext context

    @BeforeEach
    void setupService() {
        service = injector.getInstance(ScheduleProposalService)
        context = cayenneService.newContext
    }

    private <T> T byId(Class<T> type, long id) {
        return SelectById.query(type, id).selectOne(context)
    }

    private static SchedulePattern thursdays(int sessions) {
        return new SchedulePattern(THURSDAY, [DayOfWeek.THURSDAY], sessions, null, NINE, HALF_FOUR)
    }

    @Test
    void testRoomsAndTutorsOfTheCourse() {
        Site sydney = byId(Site, 1L)
        Assertions.assertEquals(['Room S3', 'Room S1', 'Room S2', 'Room S4'], ScheduleProposalService.rooms(context, sydney)*.name)

        // tutors of classes of the course that aren't cancelled: not Amy Adams, of the cancelled class only, nor Carl
        // Gone, who has no class; by classes taught, then by name
        Assertions.assertEquals(['Bob Brown', 'Pat Perth', 'John Smith'],
                ScheduleProposalService.courseTutors(context, byId(Course, 1L), THURSDAY)*.fullName)
    }

    /**
     * M-07, M-08, M-09: Room S1 and John Smith are busy on 19 Dec, and 26 Dec is Boxing Day.
     */
    @Test
    void testClashesAreResolved() {
        Course course = byId(Course, 1L)
        Site sydney = byId(Site, 1L)
        Room s1 = byId(Room, 1L)
        Contact john = byId(Contact, 1L)

        ScheduleProposal proposal = service.propose(context, thursdays(2), course, sydney, SYDNEY, s1,
                ScheduleProposalService.rooms(context, sydney), 12, john,
                ScheduleProposalService.courseTutors(context, course, THURSDAY), NSW)

        Assertions.assertEquals(['2120-12-19', '2121-01-02'], proposal.sessions*.date*.toString())
        // S1 is booked 10:00-12:00 by class SLOT-1: S3 seats 12 and is free (only a cancelled class booked it)
        Assertions.assertEquals(['Room S3', 'Room S1'], proposal.sessions*.room*.name)
        // John Smith is rostered on SLOT-1: Bob Brown's roster ends at 9:00, when the session starts
        Assertions.assertEquals(['Bob Brown', 'John Smith'], proposal.sessions*.tutor*.name)
        Assertions.assertEquals([ChangeType.ROOM, ChangeType.TUTOR, ChangeType.MOVED], proposal.changes*.type)
        Assertions.assertEquals('SLOT-1', proposal.changes[0].clash.otherSession.classCode)
        Assertions.assertEquals('Boxing Day (NSW public holiday)', proposal.changes[2].clash.publicHoliday.description)
        Assertions.assertEquals(2, proposal.changes[2].session)
        Assertions.assertEquals([TimetableClashType.ROOM, TimetableClashType.TUTOR, TimetableClashType.HOLIDAY], proposal.clashes*.type)
        Assertions.assertEquals(0, proposal.unresolvedCount)
    }

    @Test
    void testSiteUnavailableMovesTheSession() {
        Site parramatta = byId(Site, 3L)

        ScheduleProposal proposal = service.propose(context, thursdays(1), byId(Course, 1L), parramatta, SYDNEY, byId(Room, 7L),
                ScheduleProposalService.rooms(context, parramatta), null, null, [], NSW)

        // closed on 19 Dec, Boxing Day on 26 Dec
        Assertions.assertEquals(['2121-01-02'], proposal.sessions*.date*.toString())
        Assertions.assertEquals([ChangeType.MOVED], proposal.changes*.type)
        Assertions.assertEquals([TimetableClashType.SITE_UNAVAILABLE], proposal.changes*.clash*.type)
        // the day passed over is a clash, not another change
        Assertions.assertEquals([TimetableClashType.SITE_UNAVAILABLE, TimetableClashType.HOLIDAY], proposal.clashes*.type)
    }

    @Test
    void testTutorUnavailable() {
        Course course = byId(Course, 1L)

        ScheduleProposal proposal = service.propose(context, thursdays(1), course, null, SYDNEY, null, [], null,
                byId(Contact, 2L), [], NSW)

        Assertions.assertNull(proposal.sessions[0].room)
        Assertions.assertEquals('Jane Doe', proposal.sessions[0].tutor.name)
        Assertions.assertEquals([ChangeType.TUTOR_UNRESOLVED], proposal.changes*.type)
        Assertions.assertEquals(TimetableClashType.TUTOR_UNAVAILABLE, proposal.changes[0].clash.type)
        Assertions.assertEquals(1, proposal.unresolvedCount)
    }
}
