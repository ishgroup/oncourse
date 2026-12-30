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

import com.google.inject.Inject
import groovy.transform.CompileStatic
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.dao.UnavailableRuleDao
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.ContactUnavailableRuleRelation
import ish.oncourse.server.cayenne.Room
import ish.oncourse.server.cayenne.RoomUnavailableRuleRelation
import ish.oncourse.server.cayenne.Session
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.cayenne.SiteUnavailableRuleRelation
import ish.oncourse.server.cayenne.Tutor
import ish.oncourse.server.cayenne.TutorAttendance
import ish.oncourse.server.cayenne.UnavailableRule
import ish.util.LocalDateUtils
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.Persistent
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.query.ObjectSelect

import java.time.LocalDate
import java.time.LocalTime

import static ish.oncourse.server.timetable.TimetableClashType.*

/**
 * Which rooms are free and which tutors are available in a time slot: the ones a session in that slot wouldn't clash
 * with, by the rules of the class timetable and of the date range clash check ({@link TimetableClashService}):
 * <ul>
 *     <li>a room is busy when a session of a class that isn't cancelled is booked in it, or a rule of the room or of its
 *     site makes it unavailable;</li>
 *     <li>a tutor is busy when they are rostered on a session of a class that isn't cancelled, or one of their
 *     unavailability rules applies.</li>
 * </ul>
 * A period that starts when the slot ends, or ends when it starts, doesn't clash. Holidays the college has entered,
 * and the public holidays of the college's state ({@link PublicHolidays}), apply to every room and tutor, so they are
 * given beside the rooms and tutors rather than making them all busy.
 */
@CompileStatic
class TimeSlotAvailabilityService {

    @Inject
    private ICayenneService cayenneService

    @Inject
    private UnavailableRuleDao unavailableRuleDao

    @Inject
    private PreferenceController preferenceController

    /**
     * @return the public holidays of the college's state, from the Default server time zone in Preferences > College
     */
    PublicHolidays publicHolidays() {
        return PublicHolidays.of(preferenceController.oncourseServerDefaultTimezone)
    }

    /**
     * Checks every room, or the rooms of one site, in the slot. The slot's times are local times of each room's site:
     * 9:00 is 9:00 in Sydney for a Sydney room and 9:00 in Perth for a Perth room. A site without a time zone is taken
     * to be in the server time zone, like its sessions.
     *
     * @param siteId check only the rooms of this site; null checks every room
     * @return the sites with rooms, sorted by name, with their rooms sorted by name
     */
    List<SiteRooms> rooms(LocalDate date, LocalTime start, LocalTime end, Long siteId) {
        return rooms(date, start, end, siteId, publicHolidays())
    }

    /**
     * Checks the rooms as {@link #rooms(LocalDate, LocalTime, LocalTime, Long)} does, with the given public holidays.
     */
    List<SiteRooms> rooms(LocalDate date, LocalTime start, LocalTime end, Long siteId, PublicHolidays publicHolidays) {
        checkSlot(date, start, end)
        ObjectContext context = cayenneService.newContext

        ObjectSelect<Room> query = ObjectSelect.query(Room)
                .prefetch(Room.SITE.disjoint())
                .orderBy(Room.SITE.dot(Site.NAME).asc(), Room.SITE.dot(Site.ID).asc(), Room.NAME.asc(), Room.ID.asc())
        if (siteId != null) {
            query = query.where(Room.SITE.dot(Site.ID).eq(siteId))
        }
        List<Room> rooms = query.select(context)
        if (rooms.empty) {
            return []
        }

        Map<Site, SiteRooms> sites = new LinkedHashMap<>()
        rooms.each { room ->
            sites.computeIfAbsent(room.site, { Site site -> new SiteRooms(site, timeZone(site), date, start, end) })
        }
        Date windowStart = sites.values()*.start.min()
        Date windowEnd = sites.values()*.end.max()

        Map<Long, List<Session>> bookings = SessionClashRules.getRoomBookings(context, rooms*.id, windowStart, windowEnd)
                .groupBy { it.room.id }
        Map<Persistent, List<UnavailableRule>> roomRules = SessionClashRules.getUnavailableRules(context,
                RoomUnavailableRuleRelation, RoomUnavailableRuleRelation.ROOM, rooms)
        Map<Persistent, List<UnavailableRule>> siteRules = SessionClashRules.getUnavailableRules(context,
                SiteUnavailableRuleRelation, SiteUnavailableRuleRelation.SITE, sites.keySet())
        List<UnavailableRule> holidays = unavailableRuleDao.getHolidays(context)

        sites.values().each { SiteRooms site ->
            site.addHolidays(clashingRules(holidays, site.start, site.end, site.timeZone), publicHolidays)
            site.siteUnavailable = !clashingRules(siteRules[site.site], site.start, site.end, site.timeZone).empty
        }
        rooms.each { room ->
            SiteRooms site = sites[room.site]
            Set<TimetableClashType> reasons = new LinkedHashSet<>()
            List<Session> roomBookings = bookings[room.id] ?: new ArrayList<Session>()
            if (roomBookings.any { Session it -> SessionClashRules.overlaps(it.startDatetime, it.endDatetime, site.start, site.end) }) {
                reasons << ROOM
            }
            if (!clashingRules(roomRules[room], site.start, site.end, site.timeZone).empty) {
                reasons << ROOM_UNAVAILABLE
            }
            if (site.siteUnavailable) {
                reasons << SITE_UNAVAILABLE
            }
            if (reasons.empty) {
                site.freeRooms << room
            } else {
                site.busyRooms.put(room, reasons)
            }
        }
        return new ArrayList<SiteRooms>(sites.values())
    }

    /**
     * Checks every tutor who hasn't finished before the slot's day.
     *
     * @param timeZone the time zone of the slot's times: of the site the tutor would teach at, or the server time zone
     * @return the tutors, available and busy, sorted by name
     */
    Tutors tutors(LocalDate date, LocalTime start, LocalTime end, TimeZone timeZone) {
        return tutors(date, start, end, timeZone, publicHolidays())
    }

    /**
     * Checks the tutors as {@link #tutors(LocalDate, LocalTime, LocalTime, TimeZone)} does, with the given public holidays.
     */
    Tutors tutors(LocalDate date, LocalTime start, LocalTime end, TimeZone timeZone, PublicHolidays publicHolidays) {
        checkSlot(date, start, end)
        ObjectContext context = cayenneService.newContext
        Tutors result = new Tutors(timeZone, date, start, end)

        List<Contact> tutors = ObjectSelect.query(Tutor)
                .prefetch(Tutor.CONTACT.disjoint())
                .orderBy(Tutor.CONTACT.dot(Contact.LAST_NAME).asc(), Tutor.CONTACT.dot(Contact.FIRST_NAME).asc(), Tutor.ID.asc())
                .select(context)
                .findAll { Tutor it -> it.contact != null && !finishedBefore(it, date) }
                .collect { Tutor it -> it.contact }
                .unique(false) { Contact it -> it.id }

        List<UnavailableRule> holidays = unavailableRuleDao.getHolidays(context)
        result.addHolidays(clashingRules(holidays, result.start, result.end, timeZone), publicHolidays)
        if (tutors.empty) {
            return result
        }

        Map<Long, List<TutorAttendance>> rosters = SessionClashRules.getTutorRosters(context, tutors*.id, result.start, result.end)
                .groupBy { it.courseClassTutor.tutor.contact.id }
        Map<Persistent, List<UnavailableRule>> rules = SessionClashRules.getUnavailableRules(context,
                ContactUnavailableRuleRelation, ContactUnavailableRuleRelation.CONTACT, tutors)

        tutors.each { tutor ->
            Set<TimetableClashType> reasons = new LinkedHashSet<>()
            List<TutorAttendance> tutorRosters = rosters[tutor.id] ?: new ArrayList<TutorAttendance>()
            if (tutorRosters.any { TutorAttendance it -> SessionClashRules.overlaps(it.startDatetime, it.endDatetime, result.start, result.end) }) {
                reasons << TUTOR
            }
            if (!clashingRules(rules[tutor], result.start, result.end, timeZone).empty) {
                reasons << TUTOR_UNAVAILABLE
            }
            if (reasons.empty) {
                result.available << tutor
            } else {
                result.busy.put(tutor, reasons)
            }
        }
        return result
    }

    /**
     * The time zone of the site's sessions: see {@link Session#getTimeZone()}.
     */
    static TimeZone timeZone(Site site) {
        return site?.localTimezone ? TimeZone.getTimeZone(site.localTimezone) : TimeZone.getDefault()
    }

    private static void checkSlot(LocalDate date, LocalTime start, LocalTime end) {
        if (date == null || start == null || end == null || !start.isBefore(end)) {
            throw new IllegalArgumentException("Time slot ${date} ${start} - ${end} is not valid.")
        }
    }

    /**
     * @return true if the tutor finished before the day, so they aren't available to teach on it
     */
    static boolean finishedBefore(Tutor tutor, LocalDate date) {
        return tutor.dateFinished != null && LocalDateUtils.dateToValue(tutor.dateFinished).isBefore(date)
    }

    /**
     * @param rules the rules, or null for none
     */
    private static List<UnavailableRule> clashingRules(List<UnavailableRule> rules, Date start, Date end, TimeZone timeZone) {
        return rules == null ? new ArrayList<UnavailableRule>() : rules.findAll { UnavailableRule it -> it.isClashed(start, end, timeZone) }
    }

    static Date instant(LocalDate date, LocalTime time, TimeZone timeZone) {
        return Date.from(date.atTime(time).atZone(timeZone.toZoneId()).toInstant())
    }

    /**
     * The slot in one time zone.
     */
    static abstract class Slot {
        final TimeZone timeZone
        final Date start
        final Date end
        /**
         * Holidays of the college a session in the slot would clash with
         */
        final List<UnavailableRule> holidays = []
        /**
         * Public holidays of the college's state a session in the slot would clash with. Empty when the college has
         * entered an all-day holiday that the slot falls on, which is in {@link #holidays}
         */
        final List<PublicHoliday> publicHolidays = []

        Slot(TimeZone timeZone, LocalDate date, LocalTime start, LocalTime end) {
            this.timeZone = timeZone
            this.start = instant(date, start, timeZone)
            this.end = instant(date, end, timeZone)
        }

        void addHolidays(List<UnavailableRule> collegeHolidays, PublicHolidays publicHolidays) {
            holidays.addAll(collegeHolidays)
            if (!TimetableClashService.coversDay(collegeHolidays)) {
                this.publicHolidays.addAll(publicHolidays.clashing(start, end, timeZone))
            }
        }
    }

    /**
     * The rooms of a site in the slot, in the site's time zone.
     */
    static class SiteRooms extends Slot {
        final Site site
        /**
         * True if a rule of the site makes it unavailable in the slot: then every room of it is busy
         */
        boolean siteUnavailable
        final List<Room> freeRooms = []
        /**
         * Why each busy room is busy: {@link TimetableClashType#ROOM} when it is booked,
         * {@link TimetableClashType#ROOM_UNAVAILABLE} or {@link TimetableClashType#SITE_UNAVAILABLE}
         */
        final Map<Room, Set<TimetableClashType>> busyRooms = new LinkedHashMap<>()

        SiteRooms(Site site, TimeZone timeZone, LocalDate date, LocalTime start, LocalTime end) {
            super(timeZone, date, start, end)
            this.site = site
        }
    }

    /**
     * The tutors in the slot.
     */
    static class Tutors extends Slot {
        final List<Contact> available = []
        /**
         * Why each busy tutor is busy: {@link TimetableClashType#TUTOR} when they are rostered on a session,
         * {@link TimetableClashType#TUTOR_UNAVAILABLE}
         */
        final Map<Contact, Set<TimetableClashType>> busy = new LinkedHashMap<>()

        Tutors(TimeZone timeZone, LocalDate date, LocalTime start, LocalTime end) {
            super(timeZone, date, start, end)
        }
    }
}
