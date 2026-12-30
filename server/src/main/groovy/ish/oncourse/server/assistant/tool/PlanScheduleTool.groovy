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

import com.google.inject.Inject
import groovy.transform.CompileStatic
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.Room
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.cayenne.Tutor
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.timetable.PublicHolidays
import ish.oncourse.server.timetable.SchedulePattern
import ish.oncourse.server.timetable.SchedulePlanner
import ish.oncourse.server.timetable.ScheduleProposal
import ish.oncourse.server.timetable.ScheduleProposal.Change
import ish.oncourse.server.timetable.ScheduleProposal.ChangeType
import ish.oncourse.server.timetable.ScheduleProposalService
import ish.oncourse.server.timetable.TimeSlotAvailabilityService
import ish.oncourse.server.timetable.TimetableClash
import ish.oncourse.server.timetable.TimetableClashSession
import ish.oncourse.server.timetable.TimetableClashType
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.apache.commons.lang3.StringUtils
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import javax.ws.rs.HttpMethod
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit

/**
 * Proposes the sessions of a new class from a short request, e.g. "Sydney, Room 2, 9:00am–4:30pm, 4 Saturdays,
 * 12 places", as a schedule card under the reply (M-07, M-08, M-09, M-10). Read-only: nothing is created or saved.
 * The model gives the pattern and onCourse works out the days, in the site's time zone, then checks each session as
 * the user against the saved timetable and resolves what it can with {@link SchedulePlanner}: a session on a holiday
 * moves to the next free day of the pattern after the last session, a booked room to another room of the site that
 * seats the places, a busy tutor to another tutor who teaches the course. Every change has its reason on the card, with the clashes found.
 * <p>
 * Needs the Class view permission, Course view, and Room and Site view when a site or room is given. Tutors are contacts
 * and their names personal data, so tutors are checked and proposed only for a user whose role allows viewing contacts,
 * and only the card names them: the model gets the classes, rooms, days and holidays, never a tutor's name, so the
 * tool runs whether or not the college allows the assistant to read student data, as check_conflicts does. A tutor's
 * unavailability is never explained, on the card either.
 * <p>
 * Not strict ({@link AssistantNonStrictTool}): its input is checked here, whatever JSON the model sends.
 */
@CompileStatic
class PlanScheduleTool implements AssistantViewingTool, AssistantNonStrictTool {

    private static final Logger logger = LogManager.logger

    static final String NAME = 'plan_schedule'

    static final String COURSE = 'course'
    static final String FIRST_DATE = 'firstDate'
    static final String DAYS = 'days'
    static final String SESSIONS = 'sessions'
    static final String END_DATE = 'endDate'
    static final String START = 'start'
    static final String END = 'end'
    static final String PLACES = 'places'
    static final String SITE = 'site'
    static final String ROOM = 'room'
    static final String TUTOR = 'tutor'

    static final int MAX_TEXT_LENGTH = 100
    static final int MAX_PLACES = 9999
    // the days an end date may be after the first date
    static final int MAX_DAYS = 366
    // rooms named in the error of a room that isn't found
    static final int MAX_ROOMS_LISTED = 30
    // clashes listed on the card under Show conflicts
    static final int MAX_CARD_CONFLICTS = 100

    static final String CONTACT_VIEW_PATH = CheckConflictsTool.CONTACT_VIEW_PATH
    static final String TUTORS_NOT_CHECKED = 'The user\'s role doesn\'t allow viewing contacts, so no tutor was ' +
            'checked or proposed: tell the user, and that an administrator can tell which roles can view contacts.'

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern('H:mm')
    private static final DateTimeFormatter TIME_OUT = DateTimeFormatter.ofPattern('HH:mm')
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern('EEE d MMM', Locale.ENGLISH)

    private final ICayenneService cayenneService
    private final ScheduleProposalService scheduleService
    private final IPermissionService permissionService
    private final PreferenceController preferenceController

    @Inject
    PlanScheduleTool(ICayenneService cayenneService, ScheduleProposalService scheduleService, IPermissionService permissionService,
                     PreferenceController preferenceController) {
        this.cayenneService = cayenneService
        this.scheduleService = scheduleService
        this.permissionService = permissionService
        this.preferenceController = preferenceController
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Proposes the sessions of a new class of a course, as the current user, and shows them on a schedule card under your \
reply. Read-only: nothing is created or saved, and the user creates the class themselves. Use it for requests such as \
"Schedule HLTAID011 in Sydney, Room 2, 9:00am-4:30pm, 4 Saturdays from 5 Dec, 12 places".
Give the pattern, never the dates: onCourse works out the days from firstDate, the weekdays in days, and either the \
number of sessions or the end date, in the time zone of the site (or the college's without one). It checks each \
session against the timetable: rooms booked by other classes, tutors rostered on other sessions, room, site, tutor and \
course unavailability, holidays the college entered and the public holidays of its state. It resolves what it can: \
a session on a holiday moves to the next free day of the pattern after the last session, keeping the number of \
sessions (with an end date, the day is skipped); a booked room moves to another free room of the site that seats the places; a busy tutor to \
another free tutor who teaches the course. Without a room, it chooses the room of the site that seats the places and \
is free most; without a tutor, the tutor of the course who is free most. What it can't resolve is kept and flagged.
Ask the user for the course, the first date, the times and the number of sessions (or the end date) when they didn't \
give them, rather than guess. Never invent a course, room, tutor, fee or code. You don't know today's date: when the \
user gives no year, check that the dayOfWeek of the first session matches theirs.
The card lists the sessions and every change with its reason, and the clashes found: answer in a sentence or two with \
the number of sessions, the first and last days, the changes (e.g. "26 Dec is a public holiday (Boxing Day, NSW) -> \
session 4 moved to Sat 2 Jan") and any clash left, then the source and asOf time. The result never names tutors: the \
card does. Say that nothing was created; the user can open the new class screen with prefill_screen.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (COURSE)    : [type: 'string', description: 'The course: its code, e.g. HLTAID011, or id: and its id, e.g. id:12, as a page note gives it'] as Map<String, Object>,
                (FIRST_DATE): [type: 'string', description: 'Day of the first session, e.g. 2026-12-05'] as Map<String, Object>,
                (DAYS)      : [type: 'string', description: 'Weekdays the class meets every week, e.g. Saturday or Monday, Wednesday; an empty string for the weekday of firstDate'] as Map<String, Object>,
                (SESSIONS)  : [type: 'integer', description: 'Number of sessions, at most 20, or 0 when endDate is given'] as Map<String, Object>,
                (END_DATE)  : [type: 'string', description: 'Last day the class may meet, e.g. 2027-01-30, or an empty string when sessions is given'] as Map<String, Object>,
                (START)     : [type: 'string', description: 'Start time of each session, 24-hour, e.g. 09:00'] as Map<String, Object>,
                (END)       : [type: 'string', description: 'End time of each session on the same day, 24-hour, e.g. 16:30'] as Map<String, Object>,
                (PLACES)    : [type: 'integer', description: 'Number of places, e.g. 12, or 0 if the user gave none'] as Map<String, Object>,
                (SITE)      : [type: 'string', description: 'Name or id of the site, or an empty string'] as Map<String, Object>,
                (ROOM)      : [type: 'string', description: 'Name or id of the room, or an empty string to choose a room of the site'] as Map<String, Object>,
                (TUTOR)     : [type: 'string', description: 'The tutor\'s name or contact id, or an empty string to choose a tutor who teaches the course'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.READ
    }

    @Override
    String getApiPath() {
        return AssistantToolExecutor.LIST_COUNT_PATH
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.GET
    }

    /**
     * The model gets the classes, rooms, days and holidays only. The tutors' names are on the card, which only the user
     * sees.
     */
    @Override
    boolean isReturnsStudentData() {
        return false
    }

    @Override
    boolean isPilotAllowed() {
        return true
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        return PlanInput.parse(input).error
    }

    /**
     * Proposing a class and its timetable: the Class view permission.
     */
    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): 'CourseClass']
    }

    /**
     * The course is looked up, and the rooms of a site given are named on the card and in the result.
     */
    @Override
    List<String> viewedEntities(Map<String, Object> input) {
        PlanInput plan = PlanInput.parse(input)
        return plan.site || plan.room ? ['Course', 'Room'] : ['Course']
    }

    /**
     * A site is looked up by its name and named in the result, so viewing sites must be allowed too.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        PlanInput plan = PlanInput.parse(input)
        String refused = plan.site || plan.room ? TimeSlotInput.siteViewRefused(permissionService) : null
        return refused ? new ToolDataAccess(null, null, refused, new TreeSet<String>()) : ToolDataAccess.NONE
    }

    /**
     * @return the schedule card and what the model is told about it
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        // checked again, as a run may come without invalidInput
        PlanInput plan = PlanInput.parse(input)
        if (plan.error) {
            throw new AssistantToolException(plan.error)
        }
        ZonedDateTime now = now()
        if (plan.firstDate.isBefore(now.toLocalDate())) {
            throw new AssistantToolException("The first date ${plan.firstDate} is before today, ${now.toLocalDate()}: check the year.".toString())
        }
        Set<DayOfWeek> days = plan.days.empty ? [plan.firstDate.dayOfWeek] as Set<DayOfWeek> : plan.days
        if (!(plan.firstDate.dayOfWeek in days)) {
            throw new AssistantToolException(("The first date ${plan.firstDate} is a ${dayName(plan.firstDate)}, which isn't one " +
                    'of the days given: check the date and its year, or give the day of the first session.').toString())
        }
        SchedulePattern pattern = new SchedulePattern(plan.firstDate, days, plan.sessions, plan.endDate, plan.start, plan.end)
        if (plan.endDate != null && pattern.datesUpTo(plan.endDate).size() > SchedulePlanner.MAX_SESSIONS) {
            throw new AssistantToolException("That is more than ${SchedulePlanner.MAX_SESSIONS} sessions: propose at most ${SchedulePlanner.MAX_SESSIONS} at a time.".toString())
        }

        ObjectContext context = cayenneService.newReadonlyContext
        Course course = AssistantLinks.find('Course', plan.course, context) as Course
        Site site = plan.site ? TimeSlotInput.findSite(plan.site, context) : null
        Room room = plan.room ? findRoom(plan.room, site, context) : null
        if (room != null) {
            site = room.site
        }
        // without a site, the college's zone (Preferences > College), not the server's
        TimeZone timeZone = site != null ? TimeSlotAvailabilityService.timeZone(site) : TimeZone.getTimeZone(zone())
        List<Room> rooms = site != null ? ScheduleProposalService.rooms(context, site) : new ArrayList<Room>()

        // tutors are named only for a user who may view contacts
        boolean tutorsAllowed = permissionService.hasAccess(CONTACT_VIEW_PATH, HttpMethod.GET).successful
        Contact tutor = plan.tutor && tutorsAllowed ? findTutor(plan.tutor, context) : null
        List<Contact> tutors = tutorsAllowed ? ScheduleProposalService.courseTutors(context, course, plan.firstDate) : new ArrayList<Contact>()

        PublicHolidays publicHolidays = scheduleService.publicHolidays()
        long started = System.currentTimeMillis()
        ScheduleProposal proposal = scheduleService.propose(context, pattern, course, site, timeZone, room, rooms, plan.places,
                tutor, tutors, publicHolidays)
        logger.debug('onCourse Assistant proposed {} sessions in {} ms', proposal.sessions.size(), System.currentTimeMillis() - started)

        String title = "Proposed schedule: ${AssistantLinks.name(course)}".toString()
        AssistantSchedule schedule = schedule(course, plan.places, site, timeZone, proposal)
        AssistantCard card = AssistantCard.forSchedule(title, schedule)

        Map<String, Object> result = [
                course: [id: course.id, code: course.code, name: course.name],
        ] as Map<String, Object>
        result.places = plan.places ?: 'not given'
        if (site != null) {
            result.site = [id: site.id, name: site.name]
        }
        result.timeZone = timeZone.ID
        result.sessionCount = proposal.sessions.size()
        result.sessions = proposal.sessions.collect { ScheduleProposal.Session it ->
            [number   : it.number, date: it.date.toString(), dayOfWeek: dayName(it.date), start: it.start.format(TIME_OUT),
             end      : it.end.format(TIME_OUT), room: it.room?.name ?: 'none', tutor: it.tutor != null ? 'proposed' : 'none',
             changed  : it.changed, unresolved: !it.unresolved.empty] as Map<String, Object>
        }
        result.changes = proposal.changes.collect { Change it -> describe(it, site, plan.places, false) }
        result.unresolvedCount = proposal.unresolvedCount
        List<String> notes = []
        if (plan.sessions != null && proposal.sessions.size() < plan.sessions) {
            notes << "Only ${proposal.sessions.size()} of the ${plan.sessions} sessions could be placed within a year.".toString()
        }
        if (site == null) {
            notes << 'No site or room was given, so the sessions have no room: ask the user which site or room if they want one.'
        }
        if (plan.tutor && !tutorsAllowed) {
            notes << TUTORS_NOT_CHECKED
        } else if (!tutorsAllowed) {
            notes << 'The user\'s role doesn\'t allow viewing contacts, so no tutor was proposed.'
        } else if (tutor == null && tutors.empty) {
            notes << 'No tutor was given and nobody has taught the course yet, so the sessions have no tutor.'
        }
        if (notes) {
            result.notes = notes
        }
        result.shown = ("schedule card with ${proposal.sessions.size()} sessions, ${proposal.changes.size()} changes with " +
                'their reasons, and the clashes found under Show conflicts').toString()
        result.saved = 'Nothing was created or saved.'
        result.publicHolidays = publicHolidays.describe()
        result.source = source(publicHolidays)
        result.asOf = now.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        return new AssistantLink(card, result)
    }

    /**
     * @return the source of the answer, which names the public holidays only when they were checked
     */
    static String source(PublicHolidays publicHolidays) {
        return ('onCourse timetable: sessions of classes that aren\'t cancelled, tutor rosters, room, site, tutor and ' +
                "course unavailability rules, and ${publicHolidays.source()}, checked with the rules of the timetable " +
                'clash check').toString()
    }

    /**
     * The schedule on the card: the tutors' names are there, as only a user who may view contacts gets tutors.
     */
    static AssistantSchedule schedule(Course course, Integer places, Site site, TimeZone timeZone, ScheduleProposal proposal) {
        List<AssistantSchedule.Session> sessions = proposal.sessions.collect { ScheduleProposal.Session it ->
            new AssistantSchedule.Session(it.number, it.date, it.start.format(TIME_OUT), it.end.format(TIME_OUT), it.room?.id,
                    it.room?.name, it.tutor?.contactId, it.tutor?.name, it.changed, !it.unresolved.empty)
        }
        List<AssistantConflict> conflicts = proposal.clashes.take(MAX_CARD_CONFLICTS).collect { TimetableClash it -> conflict(it) }
        return new AssistantSchedule(course.id, course.code, course.name, places, site?.name, timeZone.ID, sessions,
                proposal.changes.collect { Change it -> describe(it, site, places, true) }, proposal.unresolvedCount,
                conflicts, proposal.clashes.size())
    }

    /**
     * Why a change was made, or couldn't be.
     *
     * @param tutorNames true to name tutors, for the card; false for the model
     */
    static String describe(Change change, Site site, Integer places, boolean tutorNames) {
        String day = change.date != null ? change.date.format(DAY) : null
        switch (change.type) {
            case ChangeType.MOVED:
                return "${day} is ${dayReason(change.clash, site)} → session ${change.session} moved to ${change.movedTo.format(DAY)}".toString()
            case ChangeType.SKIPPED:
                return "${day} is ${dayReason(change.clash, site)} → no session that day".toString()
            case ChangeType.NOT_PLACED:
                return "${day} is ${dayReason(change.clash, site)} → no free day within a year to move its session to: one session fewer".toString()
            case ChangeType.ROOM:
                return "${day}: ${roomReason(change.clash)} → ${change.toRoom.name}".toString()
            case ChangeType.ROOM_UNRESOLVED:
                String seats = places ? " that seats ${places}".toString() : ''
                return ("${day}: ${roomReason(change.clash)} and no other room at ${site?.name ?: 'the site'}${seats} is free: " +
                        'kept, resolve it before creating the class').toString()
            case ChangeType.CAPACITY:
                return "${change.fromRoom.name} seats ${change.fromRoom.capacity}, fewer than the ${places} places".toString()
            case ChangeType.NO_ROOM:
                return "No room at ${site?.name ?: 'the site'} seats ${places}: the sessions have no room".toString()
            case ChangeType.TUTOR:
                return "${day}: ${tutorReason(change.clash, tutorNames)} → ${tutorNames ? change.toTutor.name : 'another tutor of the course'}".toString()
            case ChangeType.TUTOR_UNRESOLVED:
                return "${day}: ${tutorReason(change.clash, tutorNames)} and no other tutor of the course is free: kept, resolve it before creating the class".toString()
            default:
                return change.type.name()
        }
    }

    /**
     * @return e.g. "a public holiday (Boxing Day, NSW)"
     */
    private static String dayReason(TimetableClash clash, Site site) {
        switch (clash.type) {
            case TimetableClashType.HOLIDAY:
                return clash.publicHoliday != null
                        ? "a public holiday (${clash.publicHoliday.name}, ${clash.publicHoliday.state})".toString()
                        : "a college holiday (${clash.ruleDescription ?: 'Holiday'})".toString()
            case TimetableClashType.COURSE_UNAVAILABLE:
                return 'a day the course is unavailable'
            case TimetableClashType.SITE_UNAVAILABLE:
                return "a day ${site?.name ?: 'the site'} is unavailable".toString()
            default:
                return 'unavailable'
        }
    }

    /**
     * @return e.g. "Room 2 is booked by HLTAID011-3 (09:00-12:00)"
     */
    private static String roomReason(TimetableClash clash) {
        if (clash.type == TimetableClashType.ROOM && clash.otherSession != null) {
            return "${clash.referenceName} is booked by ${clash.otherSession.classCode} (${times(clash.otherSession)})".toString()
        }
        return "${clash.referenceName} is unavailable".toString()
    }

    /**
     * Never the explanation of a tutor's unavailability
     */
    private static String tutorReason(TimetableClash clash, boolean tutorNames) {
        String tutor = tutorNames ? clash.referenceName : 'the tutor'
        if (clash.type == TimetableClashType.TUTOR && clash.otherSession != null) {
            return "${tutor} is rostered on ${clash.otherSession.classCode} (${times(clash.otherSession)})".toString()
        }
        return "${tutor} is unavailable".toString()
    }

    private static String times(TimetableClashSession session) {
        return "${session.start.format(TIME_OUT)}–${session.end.format(TIME_OUT)}".toString()
    }

    /**
     * A clash found before the changes, under Show conflicts, with a link to the class of a saved session it is with.
     */
    private static AssistantConflict conflict(TimetableClash clash) {
        List<AssistantConflict.Session> sessions = []
        if (clash.otherSession != null) {
            TimetableClashSession other = clash.otherSession
            sessions << new AssistantConflict.Session(other.classId, other.classCode, AssistantLinks.route('CourseClass', other.classId),
                    other.start.format(TIME_OUT), other.end.format(TIME_OUT), other.roomName)
        }
        switch (clash.type) {
            case TimetableClashType.ROOM:
                return new AssistantConflict(AssistantConflict.ROOM, clash.date, clash.referenceName, sessions)
            case TimetableClashType.TUTOR:
                return new AssistantConflict(AssistantConflict.TUTOR, clash.date, clash.referenceName, sessions)
            case TimetableClashType.HOLIDAY:
                return new AssistantConflict(AssistantConflict.HOLIDAY, clash.date, clash.ruleDescription ?: 'Holiday', sessions)
            case TimetableClashType.ROOM_UNAVAILABLE:
                String why = clash.ruleDescription ? " (${clash.ruleDescription})".toString() : ''
                return new AssistantConflict(AssistantConflict.UNAVAILABLE, clash.date, "${clash.referenceName} unavailable${why}".toString(), sessions)
            case TimetableClashType.COURSE_UNAVAILABLE:
                return new AssistantConflict(AssistantConflict.UNAVAILABLE, clash.date, 'Course unavailable', sessions)
            default:
                // a site or tutor: a tutor's reason is never given
                return new AssistantConflict(AssistantConflict.UNAVAILABLE, clash.date, "${clash.referenceName} unavailable".toString(), sessions)
        }
    }

    /**
     * Looks up the room by id, by its name ignoring case, or by the one room whose name contains the text, among the
     * site's rooms when a site is given.
     *
     * @throws AssistantToolException if there is no such room, or more than one
     */
    static Room findRoom(String room, Site site, ObjectContext context) throws AssistantToolException {
        if (room ==~ /\d{1,18}/) {
            Room byId = SelectById.query(Room, Long.valueOf(room)).selectOne(context)
            if (byId != null && (site == null || byId.site == site)) {
                return byId
            }
        }
        ObjectSelect<Room> query = ObjectSelect.query(Room).prefetch(Room.SITE.joint()).orderBy(Room.NAME.asc())
        if (site != null) {
            query = query.where(Room.SITE.eq(site))
        }
        List<Room> rooms = query.select(context)
        List<Room> named = rooms.findAll { Room it -> it.name?.trim()?.equalsIgnoreCase(room) }
        List<Room> found = named ?: rooms.findAll { Room it -> StringUtils.containsIgnoreCase(it.name, room) }
        if (found.size() == 1) {
            return found[0]
        }
        String where = site != null ? " at ${site.name}".toString() : ''
        List<String> names = (found ?: rooms).take(MAX_ROOMS_LISTED).collect { Room it -> "${it.name} (${it.site?.name})".toString() }
        throw new AssistantToolException(found
                ? "More than one room${where} matches ${room}: ${names.join(', ')}. Give the site too, or the room's id.".toString()
                : "There is no room ${room}${where}. The rooms are: ${names.join(', ')}.".toString())
    }

    /**
     * Looks up the tutor by contact id, by full name ignoring case, by the one tutor whose name contains the text, or by
     * an initial and last name, e.g. J. Patel. The error never lists names: it goes to the model.
     *
     * @throws AssistantToolException if there is no such tutor, or more than one
     */
    static Contact findTutor(String tutor, ObjectContext context) throws AssistantToolException {
        List<Contact> tutors = ObjectSelect.query(Tutor)
                .prefetch(Tutor.CONTACT.disjoint())
                .select(context)
                .findAll { Tutor it -> it.contact != null }
                .collect { Tutor it -> it.contact }
                .unique(false) { Contact it -> it.id }
        if (tutor ==~ /\d{1,18}/) {
            Contact byId = tutors.find { Contact it -> it.id == Long.valueOf(tutor) }
            if (byId != null) {
                return byId
            }
        }
        List<Contact> found = tutors.findAll { Contact it -> it.fullName?.trim()?.equalsIgnoreCase(tutor) }
        if (found.empty) {
            found = tutors.findAll { Contact it -> StringUtils.containsIgnoreCase(it.fullName, tutor) }
        }
        if (found.empty) {
            found = tutors.findAll { Contact it -> initialMatches(it, tutor) }
        }
        if (found.size() == 1) {
            return found[0]
        }
        throw new AssistantToolException(found
                ? 'More than one tutor matches the name: ask the user for the tutor\'s full name.'
                : 'No tutor matches the name: ask the user to check it, or leave the tutor out to propose one who teaches the course.')
    }

    /**
     * @return true for a name such as "J. Patel" or "J Patel" of the contact Jane Patel
     */
    private static boolean initialMatches(Contact contact, String name) {
        List<String> parts = name.replace('.', ' ').trim().split(/\s+/).toList()
        if (parts.size() != 2 || parts[0].length() != 1 || !contact.firstName || !contact.lastName) {
            return false
        }
        return contact.firstName.toUpperCase(Locale.ENGLISH).startsWith(parts[0].toUpperCase(Locale.ENGLISH)) &&
                contact.lastName.trim().equalsIgnoreCase(parts[1])
    }

    private static String dayName(LocalDate date) {
        return date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    }

    /**
     * @return the college's time zone, from its preferences; the server's when it isn't set or isn't valid
     */
    protected ZoneId zone() {
        String timezone = preferenceController?.oncourseServerDefaultTimezone
        if (timezone) {
            try {
                return ZoneId.of(timezone)
            } catch (Exception ignored) {
                logger.warn("onCourse Assistant can't use the college's time zone {}, the server's is used", timezone)
            }
        }
        return ZoneId.systemDefault()
    }

    protected ZonedDateTime now() {
        return ZonedDateTime.now(zone())
    }

    /**
     * The tool's input, checked: any JSON the model sends gives either a valid input or an error for the model, which
     * never quotes the input. An empty string, 0 and a missing value are all "not given".
     */
    static final class PlanInput {

        String error
        String course
        LocalDate firstDate
        Set<DayOfWeek> days = new LinkedHashSet<DayOfWeek>()
        Integer sessions
        LocalDate endDate
        LocalTime start
        LocalTime end
        Integer places
        String site
        String room
        String tutor

        private static PlanInput invalid(String error) {
            return new PlanInput(error: error)
        }

        static PlanInput parse(Map<String, Object> input) {
            if (input == null) {
                return invalid('Give the course, the first date, the times and the number of sessions or the end date.')
            }
            PlanInput result = new PlanInput()
            Object course = input.get(COURSE)
            result.course = AssistantLinks.reference(course)
            String invalidCourse = course != null && !(course instanceof String || course instanceof Number)
                    ? AssistantLinks.invalidReference('Course', null)
                    : AssistantLinks.invalidReference('Course', result.course)
            if (invalidCourse) {
                return invalid(invalidCourse)
            }
            result.firstDate = date(input.get(FIRST_DATE))
            if (result.firstDate == null) {
                return invalid('Give firstDate, the day of the first session, as year-month-day, e.g. 2026-12-05.')
            }
            Object days = input.get(DAYS)
            if (days != null && !(days instanceof String)) {
                return invalid('Give days as weekday names, e.g. Saturday or Monday, Wednesday, or an empty string.')
            }
            if (days != null && (days as String).length() > MAX_TEXT_LENGTH) {
                return invalid('The days are too long.')
            }
            Set<DayOfWeek> parsedDays = days == null ? new LinkedHashSet<DayOfWeek>() : parseDays(days as String)
            if (parsedDays == null) {
                return invalid('Give days as weekday names, e.g. Saturday or Monday, Wednesday, or an empty string.')
            }
            result.days = parsedDays

            Object sessions = input.get(SESSIONS)
            Integer count = toCount(sessions)
            if (count == null || count < 0) {
                return invalid("Give sessions as a whole number of sessions, at most ${SchedulePlanner.MAX_SESSIONS}, or 0 with an end date.".toString())
            }
            if (count > SchedulePlanner.MAX_SESSIONS) {
                return invalid("Propose at most ${SchedulePlanner.MAX_SESSIONS} sessions at a time.".toString())
            }
            result.sessions = count == 0 ? null : count
            Object endDate = input.get(END_DATE)
            if (blank(endDate)) {
                result.endDate = null
            } else {
                result.endDate = date(endDate)
                if (result.endDate == null) {
                    return invalid('Give endDate as year-month-day, e.g. 2027-01-30, or an empty string.')
                }
            }
            if ((result.sessions == null) == (result.endDate == null)) {
                return invalid('Give either the number of sessions or the end date, not both: ask the user if they gave neither.')
            }
            if (result.endDate != null && result.endDate.isBefore(result.firstDate)) {
                return invalid('The end date is before the first date.')
            }
            if (result.endDate != null && ChronoUnit.DAYS.between(result.firstDate, result.endDate) > MAX_DAYS) {
                return invalid('The end date is more than a year after the first date.')
            }

            result.start = time(input.get(START))
            result.end = time(input.get(END))
            if (result.start == null || result.end == null) {
                return invalid('Give the start and end times as 24-hour hours and minutes, e.g. 09:00 and 16:30.')
            }
            if (!result.start.isBefore(result.end)) {
                return invalid('The end time must be after the start time, on the same day.')
            }
            Integer places = toCount(input.get(PLACES))
            if (places == null || places < 0 || places > MAX_PLACES) {
                return invalid('Give places as a whole number, e.g. 12, or 0 if the user gave none.')
            }
            result.places = places == 0 ? null : places

            for (String key : [SITE, ROOM, TUTOR]) {
                Object value = input.get(key)
                if (value != null && !(value instanceof String || (value instanceof Number && !(value instanceof Double || value instanceof Float || value instanceof BigDecimal)))) {
                    return invalid("Give ${key} as a name or id, or an empty string.".toString())
                }
                if (value != null && value.toString().length() > MAX_TEXT_LENGTH) {
                    return invalid("The ${key} is too long.".toString())
                }
            }
            result.site = text(input.get(SITE))
            result.room = text(input.get(ROOM))
            result.tutor = text(input.get(TUTOR))
            return result
        }

        private static boolean blank(Object value) {
            return value == null || (value instanceof String && StringUtils.isBlank(value as String))
        }

        private static String text(Object value) {
            return value == null ? null : StringUtils.trimToNull(value.toString())
        }

        /**
         * @return the whole number, 0 for none, or null if it isn't one
         */
        private static Integer toCount(Object value) {
            if (blank(value)) {
                return 0
            }
            if (value instanceof Integer || value instanceof Long || value instanceof Short) {
                long number = (value as Number).longValue()
                return number > Integer.MAX_VALUE ? Integer.MAX_VALUE : (number < 0 ? -1 : (int) number)
            }
            if (value instanceof BigDecimal || value instanceof Double || value instanceof Float) {
                BigDecimal number = new BigDecimal(value.toString())
                if (number.stripTrailingZeros().scale() > 0) {
                    return null
                }
                return number > Integer.MAX_VALUE ? Integer.MAX_VALUE : (number < 0 ? -1 : number.intValue())
            }
            if (value instanceof String && (value as String).trim() ==~ /\d{1,9}/) {
                return Integer.valueOf((value as String).trim())
            }
            return null
        }

        private static LocalDate date(Object value) {
            if (!(value instanceof String)) {
                return null
            }
            try {
                return LocalDate.parse((value as String).trim())
            } catch (DateTimeParseException ignored) {
                return null
            }
        }

        private static LocalTime time(Object value) {
            if (!(value instanceof String)) {
                return null
            }
            try {
                return LocalTime.parse((value as String).trim(), TIME)
            } catch (DateTimeParseException ignored) {
                return null
            }
        }

        /**
         * @return the weekdays of e.g. "Monday, Wednesday", "Mon and Wed" or "Saturdays", or null if a word isn't one
         */
        private static Set<DayOfWeek> parseDays(String text) {
            Set<DayOfWeek> result = new LinkedHashSet<DayOfWeek>()
            for (String word : text.toLowerCase(Locale.ENGLISH).split(/[\s,;\/&+]+/)) {
                if (!word || word == 'and') {
                    continue
                }
                String name = word.endsWith('s') && word.length() > 3 ? word.substring(0, word.length() - 1) : word
                DayOfWeek day = DayOfWeek.values().find { DayOfWeek it ->
                    String full = it.getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ENGLISH)
                    return name == full || (name.length() >= 3 && full.startsWith(name))
                }
                if (day == null) {
                    return null
                }
                result << day
            }
            return result
        }
    }
}
