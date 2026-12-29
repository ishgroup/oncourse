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
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.Room
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import java.time.LocalDate
import java.time.LocalTime

import static ish.oncourse.server.timetable.TimetableClashType.*

/**
 * Free rooms and available tutors in a time slot, with clashing sessions, rules and holidays: see
 * TimeSlotAvailabilityServiceTest.xml.
 */
@CompileStatic
@DatabaseSetup(value = "ish/oncourse/server/timetable/TimeSlotAvailabilityServiceTest.xml")
class TimeSlotAvailabilityServiceTest extends TestWithDatabase {

    private static final LocalDate DAY = LocalDate.parse('2120-12-19')
    private static final LocalTime NINE = LocalTime.parse('09:00')
    private static final LocalTime HALF_FOUR = LocalTime.parse('16:30')

    private static final TimeZone SYDNEY = TimeZone.getTimeZone('Australia/Sydney')
    private static final TimeZone PERTH = TimeZone.getTimeZone('Australia/Perth')

    private TimeSlotAvailabilityService service

    @BeforeEach
    void setupService() {
        service = injector.getInstance(TimeSlotAvailabilityService)
    }

    @Test
    void testFreeRoomsBySite() {
        List<TimeSlotAvailabilityService.SiteRooms> sites = service.rooms(DAY, NINE, HALF_FOUR, null)

        Assertions.assertEquals(['Parramatta campus', 'Perth campus', 'Sydney campus'], sites.collect { it.site.name })
        Assertions.assertEquals([
                'Parramatta campus: free [], busy [Room M1 [SITE_UNAVAILABLE]], holidays []',
                // P1 is booked 7:00-9:00 Perth time, P2 13:00-14:00; the staff meeting is 14:00-15:00 Perth time
                'Perth campus: free [Room P1], busy [Room P2 [ROOM]], holidays [Staff meeting]',
                // S2 is booked until 9:00 and from 16:30; S3 only by a cancelled class
                'Sydney campus: free [Room S2, Room S3], busy [Room S1 [ROOM], Room S4 [ROOM_UNAVAILABLE]], holidays []',
        ], sites.collect { describe(it) })
    }

    @Test
    void testSlotIsInEachSiteTimeZone() {
        List<TimeSlotAvailabilityService.SiteRooms> sites = service.rooms(DAY, NINE, HALF_FOUR, null)
        TimeSlotAvailabilityService.SiteRooms perth = sites.find { it.site.id == 2L }
        TimeSlotAvailabilityService.SiteRooms sydney = sites.find { it.site.id == 1L }

        Assertions.assertEquals(PERTH, perth.timeZone)
        Assertions.assertEquals(SYDNEY, sydney.timeZone)
        // 9:00 in Perth is 12:00 in Sydney
        Assertions.assertEquals(java.sql.Timestamp.valueOf('2120-12-19 12:00:00').time, perth.start.time)
        Assertions.assertEquals(java.sql.Timestamp.valueOf('2120-12-19 19:30:00').time, perth.end.time)
        Assertions.assertEquals(java.sql.Timestamp.valueOf('2120-12-19 09:00:00').time, sydney.start.time)
        Assertions.assertEquals(java.sql.Timestamp.valueOf('2120-12-19 16:30:00').time, sydney.end.time)

        // 7:30-13:30 in Perth: P1's session, 7:00-9:00 Perth time, now clashes
        Assertions.assertEquals('Perth campus: free [], busy [Room P1 [ROOM], Room P2 [ROOM]], holidays []',
                describe(service.rooms(DAY, LocalTime.parse('07:30'), LocalTime.parse('13:30'), 2L)[0]))
    }

    @Test
    void testRoomsOfOneSite() {
        List<TimeSlotAvailabilityService.SiteRooms> sites = service.rooms(DAY, NINE, HALF_FOUR, 1L)

        Assertions.assertEquals(['Sydney campus'], sites.collect { it.site.name })
        Assertions.assertEquals(['Room S2', 'Room S3'], sites[0].freeRooms*.name)
    }

    @Test
    void testRoomsFreeOutsideTheBookings() {
        List<TimeSlotAvailabilityService.SiteRooms> sites = service.rooms(DAY, LocalTime.parse('12:00'), LocalTime.parse('16:00'), 1L)

        // S1 is booked until 12:00; S4 is under maintenance all day
        Assertions.assertEquals('Sydney campus: free [Room S1, Room S2, Room S3], busy [Room S4 [ROOM_UNAVAILABLE]], holidays []',
                describe(sites[0]))
    }

    @Test
    void testHolidayAtEverySite() {
        List<TimeSlotAvailabilityService.SiteRooms> sites = service.rooms(LocalDate.parse('2120-12-25'), NINE, LocalTime.parse('10:00'), null)

        Assertions.assertEquals([['Christmas Day'], ['Christmas Day'], ['Christmas Day']], sites.collect { it.holidays*.explanation })
        // holidays are given beside the rooms: they don't make them busy
        Assertions.assertEquals(7, sites.sum { it.freeRooms.size() })
    }

    @Test
    void testPublicHolidayAtEverySite() {
        PublicHolidays nsw = PublicHolidays.of('Australia/Sydney')

        // Australia Day 2121 falls on a Sunday, so the NSW public holiday is on Monday 27 January
        List<TimeSlotAvailabilityService.SiteRooms> sites = service.rooms(LocalDate.parse('2121-01-27'), NINE, LocalTime.parse('10:00'), null, nsw)

        Assertions.assertEquals([['Australia Day (NSW public holiday)']] * 3, sites.collect { it.publicHolidays*.description })
        Assertions.assertEquals([[]] * 3, sites.collect { it.holidays })
        // holidays are given beside the rooms: they don't make them busy
        Assertions.assertEquals(7, sites.sum { it.freeRooms.size() })

        TimeSlotAvailabilityService.Tutors tutors = service.tutors(LocalDate.parse('2121-01-27'), NINE, HALF_FOUR, SYDNEY, nsw)
        Assertions.assertEquals(['Australia Day (NSW public holiday)'], tutors.publicHolidays*.description)

        // no state: only the holidays the college entered
        PublicHolidays none = PublicHolidays.of('Europe/London')
        Assertions.assertEquals([[]] * 3, service.rooms(LocalDate.parse('2121-01-27'), NINE, LocalTime.parse('10:00'), null, none)
                .collect { it.publicHolidays })
        Assertions.assertEquals([], service.tutors(LocalDate.parse('2121-01-27'), NINE, HALF_FOUR, SYDNEY, none).publicHolidays)
    }

    @Test
    void testPublicHolidayTheCollegeEnteredIsGivenOnce() {
        List<TimeSlotAvailabilityService.SiteRooms> sites = service.rooms(LocalDate.parse('2120-12-25'), NINE, LocalTime.parse('10:00'), null,
                PublicHolidays.of('Australia/Sydney'))

        // Christmas Day is an all-day college holiday too
        Assertions.assertEquals([['Christmas Day']] * 3, sites.collect { it.holidays*.explanation })
        Assertions.assertEquals([[]] * 3, sites.collect { it.publicHolidays })
    }

    @Test
    void testAvailableTutorsInCollegeTimeZone() {
        TimeSlotAvailabilityService.Tutors tutors = service.tutors(DAY, NINE, HALF_FOUR, SYDNEY)

        // Amy is rostered only in a cancelled class, Bob until 9:00; Carl finished in January
        Assertions.assertEquals(['Amy Adams', 'Bob Brown'], tutors.available*.fullName)
        Assertions.assertEquals(['Jane Doe [TUTOR_UNAVAILABLE]', 'Pat Perth [TUTOR]', 'John Smith [TUTOR]'],
                tutors.busy.collect { Contact tutor, Set<TimetableClashType> reasons -> "${tutor.fullName} ${reasons}".toString() })
        Assertions.assertEquals([], tutors.holidays)
    }

    @Test
    void testAvailableTutorsInSiteTimeZone() {
        TimeSlotAvailabilityService.Tutors tutors = service.tutors(DAY, NINE, HALF_FOUR, PERTH)

        // 9:00-16:30 in Perth is 12:00-19:30 in Sydney: John and Pat teach until 12:00 Sydney time
        Assertions.assertEquals(['Amy Adams', 'Bob Brown', 'Pat Perth', 'John Smith'], tutors.available*.fullName)
        Assertions.assertEquals(['Jane Doe'], tutors.busy.keySet()*.fullName)
        Assertions.assertEquals([TUTOR_UNAVAILABLE] as Set, tutors.busy.values().first())
        Assertions.assertEquals(['Staff meeting'], tutors.holidays*.explanation)
    }

    @Test
    void testInvalidSlot() {
        Assertions.assertThrows(IllegalArgumentException) {
            service.rooms(DAY, HALF_FOUR, NINE, null)
        }
        Assertions.assertThrows(IllegalArgumentException) {
            service.tutors(DAY, NINE, NINE, SYDNEY)
        }
    }

    private static String describe(TimeSlotAvailabilityService.SiteRooms site) {
        List<String> busy = site.busyRooms.collect { Room room, Set<TimetableClashType> reasons -> "${room.name} ${reasons}".toString() }
        return "${site.site.name}: free ${site.freeRooms*.name}, busy ${busy}, holidays ${site.holidays*.explanation}".toString()
    }
}
