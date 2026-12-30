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
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.dao.UnavailableRuleDao
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.ContactUnavailableRuleRelation
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.CourseClassTutor
import ish.oncourse.server.cayenne.CourseUnavailableRuleRelation
import ish.oncourse.server.cayenne.Room
import ish.oncourse.server.cayenne.RoomUnavailableRuleRelation
import ish.oncourse.server.cayenne.Session
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.cayenne.SiteUnavailableRuleRelation
import ish.oncourse.server.cayenne.Tutor
import ish.oncourse.server.cayenne.TutorAttendance
import ish.oncourse.server.cayenne.UnavailableRule
import org.apache.cayenne.Cayenne
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.Persistent
import org.apache.cayenne.query.ObjectSelect

import java.time.LocalDate
import java.time.LocalTime

import static ish.oncourse.server.timetable.TimetableClashType.*

/**
 * Proposes the sessions of a new class with {@link SchedulePlanner}, checked against the saved timetable by the rules of
 * the timetable clash check ({@link TimetableClashService}) and of the free rooms and available tutors check
 * ({@link TimeSlotAvailabilityService}): sessions of classes that aren't cancelled booked in a room or with a tutor
 * rostered at the same time, holidays the college entered, the public holidays of its state, and room, site, tutor and
 * course unavailability. A period that starts when another ends doesn't clash. The bookings and rosters are read once
 * for all the sessions. Nothing is saved.
 */
@CompileStatic
class ScheduleProposalService {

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
     * @param context the context the records were read in
     * @param site the class's site, whose unavailability rules out a day, or null for a class without a room
     * @param timeZone the time zone of the pattern's times: the site's, or the college's for a class without a room
     * @param room the room asked for, or null to choose one of {@code rooms}
     * @param rooms the rooms of the site in the order they are preferred, see {@link #rooms}; empty for none
     * @param places the class's places, or null
     * @param tutor the tutor asked for, or null to choose one of {@code tutors}
     * @param tutors the tutors who may teach the class in the order they are preferred, see {@link #courseTutors}
     */
    ScheduleProposal propose(ObjectContext context, SchedulePattern pattern, Course course, Site site, TimeZone timeZone,
                             Room room, List<Room> rooms, Integer places, Contact tutor, List<Contact> tutors,
                             PublicHolidays publicHolidays) {
        Map<Long, Room> roomsById = new LinkedHashMap<>()
        (room == null ? rooms : [room] + rooms).each { Room it -> roomsById.put(it.id, it) }
        Map<Long, Contact> tutorsById = new LinkedHashMap<>()
        (tutor == null ? tutors : [tutor] + tutors).each { Contact it -> tutorsById.put(it.id, it) }

        DatabaseCalendar calendar = new DatabaseCalendar(context, course, site, timeZone, unavailableRuleDao.getHolidays(context),
                publicHolidays, roomsById, tutorsById)
        return SchedulePlanner.plan(pattern, room == null ? null : toRoom(room), rooms.collect { Room it -> toRoom(it) }, places,
                tutor == null ? null : toTutor(tutor), tutors.collect { Contact it -> toTutor(it) }, calendar)
    }

    /**
     * @return the rooms of the site, the smallest first and then by name, so a class gets the smallest room that seats it
     */
    static List<Room> rooms(ObjectContext context, Site site) {
        return ObjectSelect.query(Room)
                .where(Room.SITE.eq(site))
                .orderBy(Room.SEATED_CAPACITY.asc(), Room.NAME.asc(), Room.ID.asc())
                .select(context)
    }

    /**
     * The tutors of classes of the course that aren't cancelled, who haven't finished before the day: the ones who
     * taught the most classes of it first, then by name.
     */
    static List<Contact> courseTutors(ObjectContext context, Course course, LocalDate day) {
        List<CourseClassTutor> roles = tutorRoles([course.id]).select(context)
        Map<Contact, Set<Long>> classes = new LinkedHashMap<>()
        roles.each { CourseClassTutor role ->
            Tutor tutor = role.tutor
            if (tutor?.contact != null && !TimeSlotAvailabilityService.finishedBefore(tutor, day)) {
                classes.computeIfAbsent(tutor.contact, { new HashSet<Long>() }).add(Cayenne.longPKForObject(role.courseClass))
            }
        }
        return classes.keySet().sort(false, { Contact a, Contact b ->
            classes[b].size() <=> classes[a].size() ?: compareNames(a, b)
        } as Comparator<Contact>)
    }

    /**
     * The query of who taught the courses: the tutor roles of their classes that aren't cancelled, with the tutors and
     * their contacts.
     */
    static ObjectSelect<CourseClassTutor> tutorRoles(Collection<Long> courseIds) {
        return ObjectSelect.query(CourseClassTutor)
                .where(CourseClassTutor.COURSE_CLASS.dot(CourseClass.COURSE).dot(Course.ID).in(courseIds))
                .and(CourseClassTutor.COURSE_CLASS.dot(CourseClass.IS_CANCELLED).isFalse())
                .prefetch(CourseClassTutor.TUTOR.disjoint())
                .prefetch(CourseClassTutor.TUTOR.dot(Tutor.CONTACT).disjoint())
    }

    /**
     * Orders tutors by last and first name, then by contact id
     */
    static int compareNames(Contact a, Contact b) {
        int result = (a.lastName ?: '').compareToIgnoreCase(b.lastName ?: '')
        if (result == 0) {
            result = (a.firstName ?: '').compareToIgnoreCase(b.firstName ?: '')
        }
        return result != 0 ? result : a.id <=> b.id
    }

    static ScheduleProposal.Room toRoom(Room room) {
        return new ScheduleProposal.Room(room.id, room.name, room.seatedCapacity)
    }

    static ScheduleProposal.Tutor toTutor(Contact contact) {
        return new ScheduleProposal.Tutor(contact.id, contact.fullName)
    }

    /**
     * The saved timetable the proposed sessions are checked against. The holidays and the course and site rules are
     * read at once; the bookings and rosters of the rooms and tutors, and their rules, once the days are known.
     */
    private static class DatabaseCalendar implements ScheduleCalendar {

        private final ObjectContext context
        private final Course course
        private final Site site
        private final TimeZone timeZone
        private final List<UnavailableRule> holidays
        private final PublicHolidays publicHolidays
        private final List<UnavailableRule> courseRules
        private final List<UnavailableRule> siteRules
        private final Map<Long, Room> rooms
        private final Map<Long, Contact> tutors

        private final Map<Long, List<Session>> bookingsByRoom = new HashMap<>()
        private final Map<Long, List<TutorAttendance>> rostersByTutor = new HashMap<>()
        private final Map<Long, List<UnavailableRule>> roomRules = new HashMap<>()
        private final Map<Long, List<UnavailableRule>> tutorRules = new HashMap<>()
        private final Set<Long> preparedRooms = new HashSet<>()
        private final Set<Long> preparedTutors = new HashSet<>()

        DatabaseCalendar(ObjectContext context, Course course, Site site, TimeZone timeZone, List<UnavailableRule> holidays,
                         PublicHolidays publicHolidays, Map<Long, Room> rooms, Map<Long, Contact> tutors) {
            this.context = context
            this.course = course
            this.site = site
            this.timeZone = timeZone
            this.holidays = holidays
            this.publicHolidays = publicHolidays
            this.rooms = rooms
            this.tutors = tutors
            this.courseRules = rules(SessionClashRules.getUnavailableRules(context, CourseUnavailableRuleRelation,
                    CourseUnavailableRuleRelation.COURSE, [course]), course)
            this.siteRules = site == null ? new ArrayList<UnavailableRule>() : rules(SessionClashRules.getUnavailableRules(context,
                    SiteUnavailableRuleRelation, SiteUnavailableRuleRelation.SITE, [site]), site)
        }

        @Override
        List<TimetableClash> dayClashes(LocalDate date, LocalTime start, LocalTime end) {
            Date from = TimeSlotAvailabilityService.instant(date, start, timeZone)
            Date to = TimeSlotAvailabilityService.instant(date, end, timeZone)
            TimetableClashSession session = proposed(date, start, end, null)
            List<TimetableClash> result = []

            List<UnavailableRule> collegeHolidays = clashing(holidays, from, to)
            collegeHolidays.each { UnavailableRule it -> result << ruleClash(HOLIDAY, date, session, it.id, it.explanation, it) }
            // a public holiday the college has entered as an all-day holiday too is listed once, as the college's holiday
            if (!TimetableClashService.coversDay(collegeHolidays)) {
                publicHolidays.clashing(from, to, timeZone).each { PublicHoliday holiday ->
                    result << new TimetableClash(type: HOLIDAY, date: date, session: session, referenceName: holiday.description,
                            ruleDescription: holiday.description, publicHoliday: holiday)
                }
            }
            clashing(courseRules, from, to).each { UnavailableRule it -> result << ruleClash(COURSE_UNAVAILABLE, date, session, course.id, course.name, it) }
            if (site != null) {
                clashing(siteRules, from, to).each { UnavailableRule it -> result << ruleClash(SITE_UNAVAILABLE, date, session, site.id, site.name, it) }
            }
            return result
        }

        @Override
        void prepare(List<LocalDate> dates, LocalTime start, LocalTime end, Collection<ScheduleProposal.Room> checkedRooms,
                     Collection<ScheduleProposal.Tutor> checkedTutors) {
            List<Room> roomRecords = checkedRooms.collect { ScheduleProposal.Room it -> rooms[it.id] }.findAll { Room it -> it != null }
            List<Contact> tutorRecords = checkedTutors.collect { ScheduleProposal.Tutor it -> tutors[it.contactId] }.findAll { Contact it -> it != null }
            preparedRooms.addAll(roomRecords*.id)
            preparedTutors.addAll(tutorRecords*.id)
            if (dates.empty) {
                return
            }
            Date windowStart = TimeSlotAvailabilityService.instant(dates.first(), start, timeZone)
            Date windowEnd = TimeSlotAvailabilityService.instant(dates.last(), end, timeZone)
            if (!roomRecords.empty) {
                bookingsByRoom.putAll(SessionClashRules.getRoomBookings(context, roomRecords*.id, windowStart, windowEnd)
                        .groupBy { Session it -> it.room.id })
                byId(SessionClashRules.getUnavailableRules(context, RoomUnavailableRuleRelation, RoomUnavailableRuleRelation.ROOM, roomRecords), roomRules)
            }
            if (!tutorRecords.empty) {
                rostersByTutor.putAll(SessionClashRules.getTutorRosters(context, tutorRecords*.id, windowStart, windowEnd)
                        .groupBy { TutorAttendance it -> it.courseClassTutor.tutor.contact.id })
                byId(SessionClashRules.getUnavailableRules(context, ContactUnavailableRuleRelation, ContactUnavailableRuleRelation.CONTACT, tutorRecords), tutorRules)
            }
        }

        @Override
        List<TimetableClash> roomClashes(ScheduleProposal.Room room, LocalDate date, LocalTime start, LocalTime end) {
            if (!(room.id in preparedRooms)) {
                throw new IllegalStateException("Room ${room.id} wasn't prepared.")
            }
            Date from = TimeSlotAvailabilityService.instant(date, start, timeZone)
            Date to = TimeSlotAvailabilityService.instant(date, end, timeZone)
            TimetableClashSession session = proposed(date, start, end, room)
            List<TimetableClash> result = []
            (bookingsByRoom[room.id] ?: new ArrayList<Session>())
                    .findAll { Session it -> SessionClashRules.overlaps(it.startDatetime, it.endDatetime, from, to) }
                    .sort(false, { Session a, Session b -> a.startDatetime <=> b.startDatetime } as Comparator<Session>)
                    .each { Session it ->
                        result << new TimetableClash(type: ROOM, date: date, session: session, otherSession: TimetableClashSession.of(it),
                                referenceId: room.id, referenceName: room.name)
                    }
            clashing(roomRules[room.id], from, to).each { UnavailableRule it -> result << ruleClash(ROOM_UNAVAILABLE, date, session, room.id, room.name, it) }
            return result
        }

        @Override
        List<TimetableClash> tutorClashes(ScheduleProposal.Tutor tutor, LocalDate date, LocalTime start, LocalTime end) {
            if (!(tutor.contactId in preparedTutors)) {
                throw new IllegalStateException("Tutor ${tutor.contactId} wasn't prepared.")
            }
            Date from = TimeSlotAvailabilityService.instant(date, start, timeZone)
            Date to = TimeSlotAvailabilityService.instant(date, end, timeZone)
            TimetableClashSession session = proposed(date, start, end, null)
            List<TimetableClash> result = []
            (rostersByTutor[tutor.contactId] ?: new ArrayList<TutorAttendance>())
                    .findAll { TutorAttendance it -> SessionClashRules.overlaps(it.startDatetime, it.endDatetime, from, to) }
                    .sort(false, { TutorAttendance a, TutorAttendance b -> a.startDatetime <=> b.startDatetime } as Comparator<TutorAttendance>)
                    .each { TutorAttendance it ->
                        result << new TimetableClash(type: TUTOR, date: date, session: session, otherSession: TimetableClashSession.of(it.session),
                                referenceId: tutor.contactId, referenceName: tutor.name)
                    }
            clashing(tutorRules[tutor.contactId], from, to).each { UnavailableRule it ->
                result << ruleClash(TUTOR_UNAVAILABLE, date, session, tutor.contactId, tutor.name, it)
            }
            return result
        }

        /**
         * The proposed session, which isn't saved: no id, no class
         */
        private TimetableClashSession proposed(LocalDate date, LocalTime start, LocalTime end, ScheduleProposal.Room room) {
            return new TimetableClashSession(roomId: room?.id, roomName: room?.name, siteId: site?.id, siteName: site?.name,
                    timeZone: timeZone.ID, start: date.atTime(start), end: date.atTime(end))
        }

        private List<UnavailableRule> clashing(List<UnavailableRule> rules, Date from, Date to) {
            return rules == null ? new ArrayList<UnavailableRule>() : rules.findAll { UnavailableRule it -> it.isClashed(from, to, timeZone) }
        }

        private static TimetableClash ruleClash(TimetableClashType type, LocalDate date, TimetableClashSession session,
                                                Long referenceId, String referenceName, UnavailableRule rule) {
            return new TimetableClash(type: type, date: date, session: session, referenceId: referenceId,
                    referenceName: referenceName, ruleId: rule.id, ruleDescription: rule.explanation)
        }

        private static List<UnavailableRule> rules(Map<Persistent, List<UnavailableRule>> rules, Persistent owner) {
            Long id = Cayenne.longPKForObject(owner)
            for (Map.Entry<Persistent, List<UnavailableRule>> entry : rules.entrySet()) {
                if (Cayenne.longPKForObject(entry.key) == id) {
                    return entry.value
                }
            }
            return new ArrayList<UnavailableRule>()
        }

        private static void byId(Map<Persistent, List<UnavailableRule>> rules, Map<Long, List<UnavailableRule>> result) {
            rules.each { Persistent key, List<UnavailableRule> value -> result.put(Cayenne.longPKForObject(key), value) }
        }
    }
}
