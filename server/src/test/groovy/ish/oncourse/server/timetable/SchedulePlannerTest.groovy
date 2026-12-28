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

import ish.oncourse.server.timetable.ScheduleProposal.ChangeType
import ish.oncourse.server.timetable.ScheduleProposal.Room
import ish.oncourse.server.timetable.ScheduleProposal.Tutor
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * The days, rooms and tutors {@link SchedulePlanner} proposes, against a fake timetable with the real NSW public
 * holidays.
 */
class SchedulePlannerTest {

    private static final LocalTime NINE = LocalTime.parse('09:00')
    private static final LocalTime HALF_FOUR = LocalTime.parse('16:30')

    private static final Room ROOM_2 = new Room(2L, 'Room 2', 20)
    private static final Room ROOM_3 = new Room(3L, 'Room 3', 16)
    private static final Room SMALL = new Room(4L, 'Small room', 6)
    private static final Tutor PATEL = new Tutor(10L, 'Jaya Patel')
    private static final Tutor NGUYEN = new Tutor(11L, 'Minh Nguyen')

    /**
     * The timetable of the test: rooms and tutors busy on some days, days blocked, and the NSW public holidays.
     */
    private static class FakeCalendar implements ScheduleCalendar {
        PublicHolidays publicHolidays = PublicHolidays.of('Australia/Sydney')
        Set<LocalDate> collegeHolidays = []
        Map<Long, Set<LocalDate>> roomBookings = [:]
        Map<Long, Set<LocalDate>> tutorRosters = [:]
        List<LocalDate> prepared
        Set<Long> preparedRooms = []
        Set<Long> preparedTutors = []

        @Override
        List<TimetableClash> dayClashes(LocalDate date, LocalTime start, LocalTime end) {
            if (date in collegeHolidays) {
                return [new TimetableClash(type: TimetableClashType.HOLIDAY, date: date, ruleDescription: 'Staff day')]
            }
            PublicHoliday holiday = publicHolidays.on(date)
            return holiday == null ? [] : [new TimetableClash(type: TimetableClashType.HOLIDAY, date: date,
                    referenceName: holiday.description, ruleDescription: holiday.description, publicHoliday: holiday)]
        }

        @Override
        void prepare(List<LocalDate> dates, LocalTime start, LocalTime end, Collection<Room> rooms, Collection<Tutor> tutors) {
            prepared = dates
            preparedRooms.addAll(rooms*.id)
            preparedTutors.addAll(tutors*.contactId)
        }

        @Override
        List<TimetableClash> roomClashes(Room room, LocalDate date, LocalTime start, LocalTime end) {
            Assertions.assertTrue(room.id in preparedRooms, "room ${room.id} prepared")
            return date in (roomBookings[room.id] ?: []) ? [new TimetableClash(type: TimetableClashType.ROOM, date: date,
                    referenceId: room.id, referenceName: room.name,
                    otherSession: new TimetableClashSession(classId: 7L, classCode: 'HLTAID011-3'))] : []
        }

        @Override
        List<TimetableClash> tutorClashes(Tutor tutor, LocalDate date, LocalTime start, LocalTime end) {
            Assertions.assertTrue(tutor.contactId in preparedTutors, "tutor ${tutor.contactId} prepared")
            return date in (tutorRosters[tutor.contactId] ?: []) ? [new TimetableClash(type: TimetableClashType.TUTOR, date: date,
                    referenceId: tutor.contactId, referenceName: tutor.name,
                    otherSession: new TimetableClashSession(classId: 8L, classCode: 'CPR-1'))] : []
        }
    }

    private static SchedulePattern saturdays(String first, int sessions) {
        return new SchedulePattern(LocalDate.parse(first), [DayOfWeek.SATURDAY], sessions, null, NINE, HALF_FOUR)
    }

    private static List<String> dates(ScheduleProposal proposal) {
        return proposal.sessions*.date*.toString()
    }

    /**
     * M-09: "26 Dec is a public holiday → the session moves", keeping 4 sessions.
     */
    @Test
    void testSessionOnAPublicHolidayMovesToTheNextFreeDay() {
        FakeCalendar calendar = new FakeCalendar()

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2026-12-12', 4), ROOM_2, [ROOM_2, ROOM_3], 12, PATEL, [], calendar)

        // Boxing Day 2026 is a Saturday: it is still the NSW public holiday (with the additional day on Monday 28 Dec)
        // the other sessions keep their days, and the one off moves after the last of them
        Assertions.assertEquals(['2026-12-12', '2026-12-19', '2027-01-02', '2027-01-09'], dates(proposal))
        Assertions.assertEquals([1, 2, 3, 4], proposal.sessions*.number)
        Assertions.assertEquals([false, false, false, true], proposal.sessions*.moved)
        Assertions.assertEquals(1, proposal.changes.size())
        ScheduleProposal.Change change = proposal.changes[0]
        Assertions.assertEquals(ChangeType.MOVED, change.type)
        Assertions.assertEquals(LocalDate.parse('2026-12-26'), change.date)
        Assertions.assertEquals(4, change.session)
        Assertions.assertEquals(LocalDate.parse('2027-01-09'), change.movedTo)
        Assertions.assertEquals('Boxing Day', change.clash.publicHoliday.name)
        Assertions.assertEquals(['2026-12-26'], proposal.clashes*.date*.toString())
        // the rooms and tutors are read once, for the days of the sessions
        Assertions.assertEquals(proposal.sessions*.date, calendar.prepared)
        Assertions.assertEquals([ROOM_2] * 4, proposal.sessions*.room)
        Assertions.assertEquals([PATEL] * 4, proposal.sessions*.tutor)
        Assertions.assertEquals(0, proposal.unresolvedCount)
    }

    @Test
    void testDaysOffAfterTheLastSessionArePassedOver() {
        FakeCalendar calendar = new FakeCalendar(collegeHolidays: [LocalDate.parse('2027-01-02')] as Set)

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2026-12-19', 2), null, [], null, null, [], calendar)

        Assertions.assertEquals(['2026-12-19', '2027-01-09'], dates(proposal))
        // one change for the session: the day passed over is a clash, not another change
        Assertions.assertEquals([ChangeType.MOVED], proposal.changes*.type)
        Assertions.assertEquals([2], proposal.changes*.session)
        Assertions.assertEquals([LocalDate.parse('2027-01-09')], proposal.changes*.movedTo)
        Assertions.assertEquals(['2026-12-26', '2027-01-02'], proposal.clashes*.date*.toString())
        Assertions.assertNull(proposal.sessions[0].room)
        Assertions.assertNull(proposal.sessions[0].tutor)
    }

    @Test
    void testDaysOffMoveAfterTheLastSessionInOrder() {
        FakeCalendar calendar = new FakeCalendar(collegeHolidays: [LocalDate.parse('2027-01-02')] as Set)

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2026-12-19', 4), null, [], null, null, [], calendar)

        Assertions.assertEquals(['2026-12-19', '2027-01-09', '2027-01-16', '2027-01-23'], dates(proposal))
        Assertions.assertEquals([false, false, true, true], proposal.sessions*.moved)
        Assertions.assertEquals([ChangeType.MOVED, ChangeType.MOVED], proposal.changes*.type)
        Assertions.assertEquals(['2026-12-26', '2027-01-02'], proposal.changes*.date*.toString())
        Assertions.assertEquals([3, 4], proposal.changes*.session)
        Assertions.assertEquals(['2027-01-16', '2027-01-23'], proposal.changes*.movedTo*.toString())
    }

    @Test
    void testWithAnEndDateADayOffIsSkipped() {
        SchedulePattern pattern = new SchedulePattern(LocalDate.parse('2026-12-19'), [DayOfWeek.SATURDAY], null,
                LocalDate.parse('2027-01-09'), NINE, HALF_FOUR)

        ScheduleProposal proposal = SchedulePlanner.plan(pattern, null, [], null, null, [], new FakeCalendar())

        Assertions.assertEquals(['2026-12-19', '2027-01-02', '2027-01-09'], dates(proposal))
        Assertions.assertEquals([ChangeType.SKIPPED], proposal.changes*.type)
        Assertions.assertNull(proposal.changes[0].session)
    }

    @Test
    void testTwoDaysAWeek() {
        SchedulePattern pattern = new SchedulePattern(LocalDate.parse('2027-01-25'), [DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY], 4,
                null, NINE, HALF_FOUR)

        ScheduleProposal proposal = SchedulePlanner.plan(pattern, null, [], null, null, [], new FakeCalendar())

        // Australia Day 2027 is on Tuesday 26 January: neither day is off
        Assertions.assertEquals(['2027-01-25', '2027-01-27', '2027-02-01', '2027-02-03'], dates(proposal))
    }

    @Test
    void testNotPlacedWhenNoDayIsFreeWithinAYear() {
        FakeCalendar calendar = new FakeCalendar()
        calendar.collegeHolidays = (0..400).collect { LocalDate.parse('2027-02-01').plusDays(it) } as Set

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2027-01-23', 3), null, [], null, null, [], calendar)

        Assertions.assertEquals(['2027-01-23', '2027-01-30'], dates(proposal))
        Assertions.assertEquals([ChangeType.NOT_PLACED], proposal.changes*.type)
        Assertions.assertEquals(LocalDate.parse('2027-02-06'), proposal.changes[0].date)
        Assertions.assertNull(proposal.changes[0].session)
        Assertions.assertNull(proposal.changes[0].movedTo)
    }

    /**
     * M-08: "Room 2 booked on Sat 19 Dec → Room 3".
     */
    @Test
    void testBookedRoomMovesToAnotherRoomThatSeatsThePlaces() {
        FakeCalendar calendar = new FakeCalendar(roomBookings: [(2L): [LocalDate.parse('2026-12-19')] as Set])

        // the small room is free but seats 6, fewer than the 12 places
        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2026-12-12', 2), ROOM_2, [SMALL, ROOM_3, ROOM_2], 12,
                null, [], calendar)

        Assertions.assertEquals([ROOM_2, ROOM_3], proposal.sessions*.room)
        Assertions.assertEquals([false, true], proposal.sessions*.roomChanged)
        Assertions.assertEquals([ChangeType.ROOM], proposal.changes*.type)
        Assertions.assertEquals(ROOM_2, proposal.changes[0].fromRoom)
        Assertions.assertEquals(ROOM_3, proposal.changes[0].toRoom)
        Assertions.assertEquals('HLTAID011-3', proposal.changes[0].clash.otherSession.classCode)
        // the clash found before resolving is kept for Show conflicts
        Assertions.assertEquals([TimetableClashType.ROOM], proposal.clashes*.type)
        Assertions.assertEquals(0, proposal.unresolvedCount)
    }

    @Test
    void testRoomAlreadyUsedIsPreferred() {
        Room room5 = new Room(5L, 'Room 5', 30)
        FakeCalendar calendar = new FakeCalendar(roomBookings: [
                (2L): [LocalDate.parse('2027-01-09'), LocalDate.parse('2027-01-16')] as Set,
                (3L): [LocalDate.parse('2027-01-09')] as Set])

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2027-01-09', 2), ROOM_2, [ROOM_3, room5], null, null, [], calendar)

        // Room 3 is booked on the 9th, so Room 5; on the 16th Room 3 is free, but Room 5 is used already
        Assertions.assertEquals([room5, room5], proposal.sessions*.room)
    }

    @Test
    void testRoomKeptWhenNoOtherIsFree() {
        FakeCalendar calendar = new FakeCalendar(roomBookings: [(2L): [LocalDate.parse('2027-01-09')] as Set,
                                                                (3L): [LocalDate.parse('2027-01-09')] as Set])

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2027-01-09', 1), ROOM_2, [ROOM_2, ROOM_3], 12, null, [], calendar)

        Assertions.assertEquals(ROOM_2, proposal.sessions[0].room)
        Assertions.assertEquals([ChangeType.ROOM_UNRESOLVED], proposal.changes*.type)
        Assertions.assertEquals(1, proposal.unresolvedCount)
        Assertions.assertEquals([TimetableClashType.ROOM], proposal.sessions[0].unresolved*.type)
        Assertions.assertTrue(proposal.sessions[0].changed)
    }

    @Test
    void testWithoutARoomTheOneFreeMostIsChosen() {
        FakeCalendar calendar = new FakeCalendar(roomBookings: [(3L): [LocalDate.parse('2027-01-16')] as Set])

        // Room 3 is first, the smallest that seats 12, but booked one day; Room 2 is free on both
        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2027-01-09', 2), null, [SMALL, ROOM_3, ROOM_2], 12, null, [], calendar)

        Assertions.assertEquals([ROOM_2, ROOM_2], proposal.sessions*.room)
        Assertions.assertTrue(proposal.changes.empty)
        Assertions.assertTrue(proposal.clashes.empty)
    }

    @Test
    void testRoomTooSmallIsAWarning() {
        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2027-01-09', 1), SMALL, [SMALL, ROOM_2], 12, null, [], new FakeCalendar())

        Assertions.assertEquals(SMALL, proposal.sessions[0].room)
        Assertions.assertEquals([ChangeType.CAPACITY], proposal.changes*.type)
        Assertions.assertNull(proposal.changes[0].date)
    }

    @Test
    void testNoRoomSeatsThePlaces() {
        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2027-01-09', 1), null, [SMALL], 12, null, [], new FakeCalendar())

        Assertions.assertNull(proposal.sessions[0].room)
        Assertions.assertEquals([ChangeType.NO_ROOM], proposal.changes*.type)
    }

    /**
     * M-08: "J. Patel booked on Sat 19 Dec → M. Nguyen".
     */
    @Test
    void testBusyTutorIsReplacedByAnotherOfTheCourse() {
        FakeCalendar calendar = new FakeCalendar(tutorRosters: [(10L): [LocalDate.parse('2026-12-19')] as Set])

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2026-12-12', 2), ROOM_2, [ROOM_2], null, PATEL, [PATEL, NGUYEN], calendar)

        Assertions.assertEquals([PATEL, NGUYEN], proposal.sessions*.tutor)
        Assertions.assertEquals([ChangeType.TUTOR], proposal.changes*.type)
        Assertions.assertEquals(PATEL, proposal.changes[0].fromTutor)
        Assertions.assertEquals(NGUYEN, proposal.changes[0].toTutor)
        Assertions.assertEquals([false, true], proposal.sessions*.tutorChanged)
    }

    @Test
    void testBusyTutorKeptWhenNoOtherIsFree() {
        FakeCalendar calendar = new FakeCalendar(tutorRosters: [(10L): [LocalDate.parse('2026-12-19')] as Set,
                                                                (11L): [LocalDate.parse('2026-12-19')] as Set])

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2026-12-19', 1), null, [], null, PATEL, [NGUYEN], calendar)

        Assertions.assertEquals(PATEL, proposal.sessions[0].tutor)
        Assertions.assertEquals([ChangeType.TUTOR_UNRESOLVED], proposal.changes*.type)
        Assertions.assertEquals(1, proposal.unresolvedCount)
    }

    @Test
    void testWithoutATutorTheOneFreeMostIsChosen() {
        FakeCalendar calendar = new FakeCalendar(tutorRosters: [(10L): [LocalDate.parse('2027-01-16')] as Set])

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2027-01-09', 2), null, [], null, null, [PATEL, NGUYEN], calendar)

        Assertions.assertEquals([NGUYEN, NGUYEN], proposal.sessions*.tutor)
        Assertions.assertTrue(proposal.changes.empty)
    }

    @Test
    void testChangesAndClashesAreByDate() {
        FakeCalendar calendar = new FakeCalendar(roomBookings: [(2L): [LocalDate.parse('2027-01-02')] as Set],
                tutorRosters: [(10L): [LocalDate.parse('2026-12-19')] as Set])

        ScheduleProposal proposal = SchedulePlanner.plan(saturdays('2026-12-19', 3), ROOM_2, [ROOM_2, ROOM_3], null, PATEL,
                [PATEL, NGUYEN], calendar)

        Assertions.assertEquals(['2026-12-19', '2027-01-02', '2027-01-09'], dates(proposal))
        Assertions.assertEquals([ChangeType.TUTOR, ChangeType.MOVED, ChangeType.ROOM], proposal.changes*.type)
        Assertions.assertEquals(['2026-12-19', '2026-12-26', '2027-01-02'], proposal.clashes*.date*.toString())
    }

    @Test
    void testPatternChecksItsInput() {
        LocalDate saturday = LocalDate.parse('2027-01-09')
        Assertions.assertThrows(IllegalArgumentException, { new SchedulePattern(saturday, [DayOfWeek.MONDAY], 2, null, NINE, HALF_FOUR) })
        Assertions.assertThrows(IllegalArgumentException, { new SchedulePattern(saturday, [DayOfWeek.SATURDAY], 2, saturday, NINE, HALF_FOUR) })
        Assertions.assertThrows(IllegalArgumentException, { new SchedulePattern(saturday, [DayOfWeek.SATURDAY], null, null, NINE, HALF_FOUR) })
        Assertions.assertThrows(IllegalArgumentException, { new SchedulePattern(saturday, [DayOfWeek.SATURDAY], 2, null, HALF_FOUR, NINE) })
        Assertions.assertEquals(3, new SchedulePattern(saturday, [DayOfWeek.SATURDAY], null, saturday.plusDays(14), NINE, HALF_FOUR)
                .datesUpTo(saturday.plusDays(14)).size())
    }
}
