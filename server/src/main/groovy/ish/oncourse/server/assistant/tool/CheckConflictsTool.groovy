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
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.timetable.PublicHolidays
import ish.oncourse.server.timetable.TimetableClash
import ish.oncourse.server.timetable.TimetableClashService
import ish.oncourse.server.timetable.TimetableClashSession
import ish.oncourse.server.timetable.TimetableClashType
import org.apache.commons.lang3.StringUtils
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import javax.ws.rs.HttpMethod
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Checks the timetable of the classes over a date range for conflicts, as a conflicts card under the reply: rooms
 * booked by two classes, tutors rostered twice and sessions on holidays the college entered or public holidays of its
 * state (from the Default server time zone in Preferences > College), found by
 * {@link TimetableClashService}, each with links that open its classes. Needs the Class view permission, and the Site
 * view permission to check only a site's rooms. The model gets the counts and the classes and rooms of the conflicts,
 * never the tutors' names. Only the card shows them, and only to a user whose role allows viewing contacts: for others
 * a tutor clash shows without the tutor's name.
 * Today, for the date range, and the as-of time are in the college's time zone.
 */
@CompileStatic
class CheckConflictsTool implements AssistantTool {

    private static final Logger logger = LogManager.logger

    static final String NAME = 'check_conflicts'
    static final String PERIOD = 'period'
    static final String SITE = 'site'

    // a check covers at most a year, so it never reads the whole timetable of a college by mistake
    static final int MAX_DAYS = 366
    static final int MAX_SITE_LENGTH = 100
    // conflicts listed on the card, and given to the model
    static final int MAX_CARD_CONFLICTS = 100
    static final int MAX_MODEL_CONFLICTS = 20

    /**
     * The source when the college's state isn't known: see {@link #source(PublicHolidays)}
     */
    static final String SOURCE = source(PublicHolidays.of(null))

    static final String INVALID_PERIOD = 'Unknown date range. Give a month name such as december (the next one that ' +
            'isn\'t over); this_week, next_week, this_month, next_month, this_quarter or this_year; a month such as ' +
            '2026-12; a day such as 2026-12-03; or days such as 2026-12-01..2026-12-31.'
    static final String PERIOD_OVER = 'The date range is over: the check covers only sessions that haven\'t finished. ' +
            'Give a range that isn\'t over, e.g. this_month or a later month.'

    /**
     * The clashes the check lists, by the conflict type of the card. Other clashes, e.g. unavailability, aren't listed
     */
    static final Map<TimetableClashType, String> TYPES = [
            (TimetableClashType.ROOM)   : AssistantConflict.ROOM,
            (TimetableClashType.TUTOR)  : AssistantConflict.TUTOR,
            (TimetableClashType.HOLIDAY): AssistantConflict.HOLIDAY,
    ].asImmutable()

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern('HH:mm')

    // viewing tutors' names: the Contact view permission, as find_available_tutors needs
    static final String CONTACT_VIEW_PATH = PermissionServiceFactory.ROOT_API + AssistantToolExecutor.LIST_COUNT_PATH + '?entity=Contact'

    private final ICayenneService cayenneService
    private final TimetableClashService clashService
    private final IPermissionService permissionService
    private final PreferenceController preferenceController

    @Inject
    CheckConflictsTool(ICayenneService cayenneService, TimetableClashService clashService, IPermissionService permissionService,
                       PreferenceController preferenceController) {
        this.cayenneService = cayenneService
        this.clashService = clashService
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
Checks the timetable of the classes over a date range for conflicts, as the current user, and shows them as a \
conflicts card under your reply. Read-only. Use it for questions such as "Check conflicts for all December classes". \
It lists three kinds of conflict: a room booked by two classes at the same time, a tutor rostered on two sessions at \
the same time, and a session on a holiday: one the college entered in onCourse, or a public holiday of the college's \
state, worked out from the Default server time zone in Preferences > College. publicHolidays in the result says which \
state that is, or why no public holidays were checked. Sessions of cancelled classes and sessions that have finished \
aren't checked.
Give period as a month name, e.g. december, meaning the next such month that isn't over; this_week, next_week, \
this_month, next_month, this_quarter or this_year; a month (2026-12), a day (2026-12-03) or days \
(2026-12-01..2026-12-31, both included). You don't know today's date: use a month name or a named range unless the \
user gave the year.
When you suggest moving a session off a public holiday, say why, e.g. "26 Dec is a public holiday (Boxing Day, NSW)".
The card lists the conflicts with links to open their classes: don't list them all again or call link_to_record for \
them. Answer in a sentence or two with the number of conflicts, the date range and how many of each kind, then the \
source and the asOf time. If conflictCount is 0, say no conflicts were found in that range.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (PERIOD): [type: 'string', description: 'The date range, e.g. december, next_month, 2026-12 or 2026-12-01..2026-12-15'] as Map<String, Object>,
                (SITE)  : [type: 'string', description: 'Name or id of a site to check only sessions in its rooms, or an empty string for every site'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.READ
    }

    @Override
    String getApiPath() {
        return '/v1/list/count'
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.GET
    }

    /**
     * The model gets classes, rooms and holidays only. The tutors' names are on the card, which only the user sees.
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
        LocalDate today = today()
        String invalid = invalid(period(input.get(PERIOD), today), today)
        if (invalid) {
            return invalid
        }
        Object site = input.get(SITE)
        if (site != null && !(site instanceof String || site instanceof Number)) {
            return 'Give the site as its name or id, or an empty string.'
        }
        if (site != null && site.toString().length() > MAX_SITE_LENGTH) {
            return 'The site is too long.'
        }
        return null
    }

    /**
     * @return what is wrong with the period, for the model, or null if it is valid. It doesn't quote the input
     */
    private static String invalid(ReportPeriod period, LocalDate today) {
        if (period == null || !period.reasonable) {
            return INVALID_PERIOD
        }
        if (ChronoUnit.DAYS.between(period.start, period.end) > MAX_DAYS) {
            return 'The date range is too long: check at most a year at a time.'
        }
        if (!period.end.isAfter(today)) {
            return PERIOD_OVER
        }
        return null
    }

    /**
     * Viewing the classes and their timetable: the Class view permission.
     */
    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): 'CourseClass']
    }

    /**
     * A site is looked up by its name and named in the result, so viewing sites must be allowed too.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        String refused = site(input) ? TimeSlotInput.siteViewRefused(permissionService) : null
        return refused ? new ToolDataAccess(null, null, refused, new TreeSet<String>()) : ToolDataAccess.NONE
    }

    /**
     * @return the conflicts card and what the model is told about it
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        ZonedDateTime now = now()
        LocalDate today = now.toLocalDate()
        // checked again, as a run may come without invalidInput
        ReportPeriod period = period(input.get(PERIOD), today)
        String invalid = invalid(period, today)
        if (invalid) {
            throw new AssistantToolException(invalid)
        }
        String siteText = site(input)
        Site site = siteText ? TimeSlotInput.findSite(siteText, cayenneService.newReadonlyContext) : null

        // the card names tutors only for a user who may view contacts
        boolean tutorNames = permissionService.hasAccess(CONTACT_VIEW_PATH, HttpMethod.GET).successful
        PublicHolidays publicHolidays = clashService.publicHolidays()
        List<TimetableClash> clashes = clashService.check(period.start, period.lastDay, site?.id, publicHolidays)
                .findAll { TimetableClash it -> TYPES.containsKey(it.type) }
        List<AssistantConflict> conflicts = clashes.take(MAX_CARD_CONFLICTS).collect { TimetableClash it -> conflict(it, tutorNames) }

        String title = site == null ? "Conflicts in ${period.label}".toString() : "Conflicts in ${period.label} at ${site.name}".toString()
        AssistantCard card = AssistantCard.forConflicts(title, clashes.size(), period.start, period.lastDay, site?.name, conflicts)

        Map<String, Object> result = [
                period       : [label: period.label, from: period.start.toString(), to: period.lastDay.toString()],
        ] as Map<String, Object>
        if (site != null) {
            result.site = [id: site.id, name: site.name]
        }
        result.conflictCount = clashes.size()
        result.byKind = [
                roomDoubleBookings : clashes.count { TimetableClash it -> it.type == TimetableClashType.ROOM },
                tutorsRosteredTwice: clashes.count { TimetableClash it -> it.type == TimetableClashType.TUTOR },
                sessionsOnHolidays : clashes.count { TimetableClash it -> it.type == TimetableClashType.HOLIDAY },
        ]
        result.conflicts = clashes.take(MAX_MODEL_CONFLICTS).collect { TimetableClash it -> forModel(it) }
        if (clashes.size() > MAX_MODEL_CONFLICTS) {
            result.listed = "Only the first ${MAX_MODEL_CONFLICTS} conflicts are listed here.".toString()
        }
        result.shown = clashes.empty
                ? 'conflicts card saying no conflicts were found'
                : (clashes.size() > MAX_CARD_CONFLICTS
                ? "conflicts card listing the first ${MAX_CARD_CONFLICTS} of ${clashes.size()} conflicts, with links to their classes"
                : "conflicts card listing ${clashes.size()} conflicts, with links to their classes").toString()
        if (!period.start.isAfter(today)) {
            result.note = 'The range has started: sessions that had finished by asOf aren\'t checked.'
        }
        result.publicHolidays = publicHolidays.describe()
        result.source = source(publicHolidays)
        result.asOf = now.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        return new AssistantLink(card, result)
    }

    /**
     * @return the source of the answer, which names the public holidays only when they were checked
     */
    static String source(PublicHolidays publicHolidays) {
        return ('onCourse timetable: sessions of classes that aren\'t cancelled and haven\'t finished, and ' +
                "${publicHolidays.source()}, checked with the rules of the timetable clash check").toString()
    }

    /**
     * @param tutorNames false to leave the tutor's name out of a tutor clash
     */
    private static AssistantConflict conflict(TimetableClash clash, boolean tutorNames) {
        List<AssistantConflict.Session> sessions = [session(clash.session)]
        if (clash.otherSession != null) {
            sessions << session(clash.otherSession)
        }
        String name = clash.type == TimetableClashType.TUTOR && !tutorNames ? null : name(clash)
        return new AssistantConflict(TYPES[clash.type], clash.date, name, sessions)
    }

    private static AssistantConflict.Session session(TimetableClashSession session) {
        return new AssistantConflict.Session(session.classId, session.classCode,
                AssistantLinks.route('CourseClass', session.classId), session.start.format(TIME), session.end.format(TIME),
                session.roomName)
    }

    /**
     * What the model is told about a conflict: the classes, the room or the holiday, never the tutor's name.
     */
    private static Map<String, Object> forModel(TimetableClash clash) {
        Map<String, Object> result = [
                kind   : TYPES[clash.type],
                date   : clash.date.toString(),
                classes: ([clash.session, clash.otherSession].findAll { TimetableClashSession it -> it != null }
                        .collect { TimetableClashSession it -> "${it.classCode} ${it.start.format(TIME)}-${it.end.format(TIME)}".toString() }),
        ] as Map<String, Object>
        if (clash.type == TimetableClashType.ROOM) {
            result.room = clash.referenceName
        } else if (clash.type == TimetableClashType.HOLIDAY) {
            result.holiday = name(clash)
        }
        return result
    }

    private static String name(TimetableClash clash) {
        if (clash.type == TimetableClashType.HOLIDAY) {
            return clash.ruleDescription ?: 'Holiday'
        }
        return clash.referenceName
    }

    /**
     * Resolves the date range the model names. A month name alone is the next such month that isn't over, as the check
     * covers sessions that haven't finished; other ranges are resolved as {@link ReportPeriod#parse} does, with
     * next_week and next_month too.
     *
     * @param today today in the college's time zone
     * @return the range, or null if it isn't one
     */
    static ReportPeriod period(Object value, LocalDate today) {
        String period = value instanceof String ? (value as String).trim().toLowerCase(Locale.ENGLISH) : null
        if (!period) {
            return null
        }
        Month month = ReportPeriod.month(period)
        if (month) {
            LocalDate start = today.withDayOfMonth(1).withMonth(month.value)
            if (!start.plusMonths(1).isAfter(today)) {
                start = start.plusYears(1)
            }
            return new ReportPeriod(start, start.plusMonths(1), ReportPeriod.Unit.MONTH)
        }
        switch (period) {
            case 'next_week':
                LocalDate week = today.with(DayOfWeek.MONDAY).plusWeeks(1)
                return new ReportPeriod(week, week.plusWeeks(1), ReportPeriod.Unit.WEEK)
            case 'next_month':
                LocalDate next = today.withDayOfMonth(1).plusMonths(1)
                return new ReportPeriod(next, next.plusMonths(1), ReportPeriod.Unit.MONTH)
            default:
                return ReportPeriod.parse(period, today)
        }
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

    /**
     * @return now in the college's time zone
     */
    protected ZonedDateTime now() {
        return ZonedDateTime.now(zone())
    }

    private LocalDate today() {
        return now().toLocalDate()
    }

    private static String site(Map<String, Object> input) {
        Object site = input.get(SITE)
        return site == null ? null : StringUtils.trimToNull(site.toString())
    }
}
