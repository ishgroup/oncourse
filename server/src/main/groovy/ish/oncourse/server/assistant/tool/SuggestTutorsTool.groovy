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
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.CourseClassTutor
import ish.oncourse.server.cayenne.CourseModule
import ish.oncourse.server.cayenne.Module
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.cayenne.Tutor
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.timetable.PublicHolidays
import ish.oncourse.server.timetable.ScheduleProposalService
import ish.oncourse.server.timetable.TimeSlotAvailabilityService
import ish.oncourse.server.timetable.TimetableClashType
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Suggests tutors for a course, or for a class of it, from the classes they have taught (A-05), e.g. "M. Nguyen has
 * taught 6 First Aid classes this year": the tutors of classes of the same course, or of courses that share a unit
 * with it, that aren't cancelled and have started in a period, most classes of the course first. The tutors of a
 * course are those plan_schedule proposes ({@link ScheduleProposalService#tutorRoles}). With a time slot it also tells
 * who is available then, by the check of {@link FindAvailableTutorsTool}.
 * <p>
 * Permissions and personal data are those of {@link FindAvailableTutorsTool}: it needs the Contact view permission,
 * here with Class and Course view, and as tutors' names are personal data it runs only when the college allows the
 * assistant to read student data. A busy tutor's reason is only the kind of clash, never the class they teach then or
 * the explanation of their unavailability. Courses that share a unit are looked up only for a user who may view units.
 * <p>
 * Not strict ({@link AssistantNonStrictTool}): its input is checked here, whatever JSON the model sends.
 */
@CompileStatic
class SuggestTutorsTool implements AssistantViewingTool, AssistantNonStrictTool {

    static final String NAME = 'suggest_tutors'
    static final String COURSE = 'course'
    static final String COURSE_CLASS = 'courseClass'
    static final String PERIOD = 'period'

    static final int DEFAULT_MONTHS = 12
    static final int MAX_TUTORS = 20
    static final int MAX_COURSES_LISTED = 10
    static final int MAX_TEXT_LENGTH = 100

    static final String UNIT_VIEW_PATH = PermissionServiceFactory.ROOT_API + AssistantToolExecutor.LIST_COUNT_PATH + '?entity=Module'

    static final String INVALID_PERIOD = 'Unknown period. Give this_year, last_year, this_financial_year, last_month; a ' +
            'year such as 2026; days such as 2026-01-01..2026-06-30; or an empty string for the last 12 months.'
    static final String SOURCE = 'onCourse class records: the tutors of classes that aren\'t cancelled and have started in the period'
    static final String COUNTED = 'Counts are classes that have started in the period, not cancelled. Classes without a ' +
            'start date, e.g. self-paced ones, aren\'t counted, and tutors who have finished are left out.'
    static final String UNITS_HIDDEN = 'The user\'s role doesn\'t allow viewing units, so only classes of the same course were counted.'
    static final String NO_TUTORS = 'No tutor has taught the course, or one that shares a unit with it, in the period: say ' +
            'so. A longer period may find some, and find_available_tutors lists every tutor who is free in a time slot.'
    static final String SITE_UNUSED = 'The site only gives the time zone of a time slot: the tutors aren\'t limited to it.'

    private static final DateTimeFormatter CARD_DAY = DateTimeFormatter.ofPattern('d MMM uuuu', Locale.ENGLISH)
    private static final DateTimeFormatter LOCAL_TIME = DateTimeFormatter.ofPattern('uuuu-MM-dd HH:mm')

    private final ICayenneService cayenneService
    private final TimeSlotAvailabilityService availability
    private final IPermissionService permissionService
    private final PreferenceController preferenceController

    @Inject
    SuggestTutorsTool(ICayenneService cayenneService, TimeSlotAvailabilityService availability,
                      IPermissionService permissionService, PreferenceController preferenceController) {
        this.cayenneService = cayenneService
        this.availability = availability
        this.permissionService = permissionService
        this.preferenceController = preferenceController
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return """\
Suggests tutors for a course or class from the classes they have taught, as the current user, on a table card under \
your reply. Read-only. Use it for "Suggest tutors for a First Aid class" or "Who has taught HLTAID011?". It ranks the \
tutors by how many classes of the course they have taught in the period, then by classes of courses that share a unit \
with it, with the last class each taught.
Give course (its code or part of its name) or courseClass, not both. No date or time is needed: don't ask for one, \
give empty strings. When the user did give a day and times, give date, start and end, and each tutor has available: \
true or false in that slot, with only the kind of clash.
Period is this_year, last_year, this_financial_year, a year (2026) or days (2026-01-01..2026-06-30, both included), \
or an empty string for the last 12 months.
Answer with the best two or three and why, e.g. "M. Nguyen has taught 6 First Aid classes this year, the last on \
3 Nov", naming the period, then the source and asOf time; the card lists the rest. Never guess why a tutor is \
unavailable. Without a slot, say you haven't checked who is free and offer to for a day and time. To link a tutor, \
call link_to_record with entity Contact and the contactId, for at most 3.""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        Map<String, Object> properties = [
                (COURSE)      : [type: 'string', description: 'The course: its code, part of its name, or id: and its id, e.g. id:12, or an empty string when courseClass is given'] as Map<String, Object>,
                (COURSE_CLASS): [type: 'string', description: 'The class, e.g. HLTAID011-3 or id:12, or an empty string when course is given'] as Map<String, Object>,
                (PERIOD)      : [type: 'string', description: 'When the classes they taught started, e.g. this_year, or an empty string for the last 12 months'] as Map<String, Object>,
        ] as Map<String, Object>
        properties.put(TimeSlotInput.DATE, [type: 'string', description: 'Day to check who is available, e.g. 2026-12-19, or an empty string'] as Map<String, Object>)
        properties.put(TimeSlotInput.START, [type: 'string', description: 'Start time on that day, 24-hour, e.g. 09:00, or an empty string'] as Map<String, Object>)
        properties.put(TimeSlotInput.END, [type: 'string', description: 'End time on that day, 24-hour, e.g. 16:30, or an empty string'] as Map<String, Object>)
        properties.put(TimeSlotInput.SITE, [type: 'string', description: 'Name or id of the site whose time zone those times are in, or an empty string for the college\'s'] as Map<String, Object>)
        return properties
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
     * Tutors' names are personal data.
     */
    @Override
    boolean isReturnsStudentData() {
        return true
    }

    @Override
    boolean isPilotAllowed() {
        return true
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        return invalid(input, now())
    }

    /**
     * @param now now in the college's time zone
     * @return what is wrong with the input, for the model, or null if it is valid. It doesn't quote the input
     */
    static String invalid(Map<String, Object> input, ZonedDateTime now) {
        Map<String, Object> values = input ?: new HashMap<String, Object>()
        for (String key : [COURSE, COURSE_CLASS, PERIOD, TimeSlotInput.DATE, TimeSlotInput.START, TimeSlotInput.END, TimeSlotInput.SITE]) {
            Object value = values.get(key)
            if (value != null && !(value instanceof String || value instanceof Integer || value instanceof Long)) {
                return "Give ${key} as text, or an empty string.".toString()
            }
            if (value != null && value.toString().length() > MAX_TEXT_LENGTH) {
                return "The ${key} is too long.".toString()
            }
        }
        String course = text(values, COURSE)
        String courseClass = text(values, COURSE_CLASS)
        if ((course == null) == (courseClass == null)) {
            return 'Give either the course or the class, not both: ask the user which course when they gave neither.'
        }
        String invalidReference = courseClass != null
                ? AssistantLinks.invalidReference('CourseClass', courseClass)
                : AssistantLinks.invalidReference('Course', course)
        if (invalidReference) {
            return invalidReference
        }
        ReportPeriod period = period(values, now.toLocalDate())
        if (period == null || !period.reasonable) {
            return INVALID_PERIOD
        }
        if (period.startTime.isAfter(now.toLocalDateTime())) {
            return 'The period hasn\'t started, so nobody has taught in it yet: give one that has, e.g. this_year.'
        }
        return hasSlot(values) ? TimeSlotInput.invalid(values) : null
    }

    /**
     * Viewing tutors: the Contact view permission.
     */
    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): 'Contact']
    }

    /**
     * The course, and the classes the tutors taught.
     */
    @Override
    List<String> viewedEntities(Map<String, Object> input) {
        return ['CourseClass', 'Course']
    }

    /**
     * A site given for its time zone is named in the result, so viewing sites must be allowed too.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        String refused = hasSlot(input) && TimeSlotInput.hasSite(input) ? TimeSlotInput.siteViewRefused(permissionService) : null
        return refused ? new ToolDataAccess(null, null, refused, new TreeSet<String>()) : ToolDataAccess.NONE
    }

    /**
     * @return the table card and what the model is told about it
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        ZonedDateTime now = now()
        // checked again, as a run may come without invalidInput
        String invalid = invalid(input, now)
        if (invalid) {
            throw new AssistantToolException(invalid)
        }
        ZoneId zone = now.zone
        ObjectContext context = cayenneService.newReadonlyContext
        String classReference = text(input, COURSE_CLASS)
        CourseClass courseClass = classReference ? AssistantLinks.find('CourseClass', classReference, context) as CourseClass : null
        Course course = courseClass != null ? courseClass.course : findCourse(text(input, COURSE), context)
        ReportPeriod period = period(input, now.toLocalDate())
        TimeSlotInput slot = hasSlot(input) ? TimeSlotInput.of(input) : null

        boolean unitsShown = permissionService.hasAccess(UNIT_VIEW_PATH, HttpMethod.GET).successful
        List<Course> related = unitsShown ? coursesSharingUnit(context, course) : new ArrayList<Course>()
        // only classes that have started: a tutor hasn't taught the later ones yet
        Date from = date(period.startTime, zone)
        Date to = [date(period.endTime, zone), Date.from(now.toInstant())].min()
        List<CourseClassTutor> roles = ScheduleProposalService.tutorRoles([course.id] + related*.id)
                .and(CourseClassTutor.COURSE_CLASS.dot(CourseClass.START_DATE_TIME).gte(from))
                .and(CourseClassTutor.COURSE_CLASS.dot(CourseClass.START_DATE_TIME).lt(to))
                .prefetch(CourseClassTutor.COURSE_CLASS.disjoint())
                .prefetch(CourseClassTutor.COURSE_CLASS.dot(CourseClass.COURSE).disjoint())
                .select(context)
        List<Taught> tutors = rank(roles, course.id, slot != null ? slot.date : now.toLocalDate())
        List<Taught> listed = tutors.take(maxTutors())

        Map<String, Object> result = [
                course: [id: course.id, code: course.code, name: course.name],
        ] as Map<String, Object>
        if (courseClass != null) {
            result.courseClass = [class: courseClass.uniqueCode, ref: AssistantLinks.idReference(courseClass.id),
                                  starts: local(courseClass.startDateTime, zone), ends: local(courseClass.endDateTime, zone)]
        }
        result.period = [label: period.label, from: period.start.toString(), to: period.lastDay.toString(),
                         isDefault: text(input, PERIOD) == null]
        result.timeZone = zone.id
        if (related) {
            result.coursesSharingUnit = related.take(MAX_COURSES_LISTED).collect { Course it -> "${it.code} ${it.name}".toString() }
            result.coursesSharingUnitCount = related.size()
        }

        // contact id to the kinds of clash of a tutor who is busy in the slot; an available one isn't in it
        Map<Long, List<String>> busy = new HashMap<>()
        List<String> notes = [COUNTED]
        if (slot != null) {
            Site site = slot.site ? slot.findSite(context) : null
            TimeZone timeZone = site != null ? TimeSlotAvailabilityService.timeZone(site) : TimeZone.getTimeZone(zone)
            PublicHolidays publicHolidays = availability.publicHolidays()
            TimeSlotAvailabilityService.Tutors checked = availability.tutors(slot.date, slot.start, slot.end, timeZone, publicHolidays)
            checked.busy.each { Contact contact, Set<TimetableClashType> types ->
                busy.put(contact.id, types.collect { TimetableClashType it -> FindAvailableTutorsTool.REASONS[it] })
            }
            Map<String, Object> described = slot.describe()
            described.timeZone = timeZone.ID
            if (site != null) {
                described.site = [id: site.id, name: site.name]
            }
            List<String> holidays = FindFreeRoomsTool.holidays(checked)
            if (holidays) {
                described.holidays = holidays
            }
            described.publicHolidays = publicHolidays.describe()
            described.source = FindAvailableTutorsTool.source(publicHolidays)
            result.slot = described
        } else if (TimeSlotInput.hasSite(input)) {
            notes << SITE_UNUSED
        }

        result.tutors = listed.collect { Taught it ->
            Map<String, Object> tutor = [
                    contactId             : it.contact.id,
                    name                  : it.contact.fullName,
                    classesOfCourse       : it.ofCourse.size(),
                    classesOfRelatedCourses: it.ofRelated.size(),
                    lastClass             : [class: it.last.uniqueCode, starts: local(it.last.startDateTime, zone)],
            ] as Map<String, Object>
            if (slot != null) {
                tutor.available = !busy.containsKey(it.contact.id)
                if (busy.containsKey(it.contact.id)) {
                    tutor.reasons = busy[it.contact.id]
                }
            }
            tutor
        }
        result.total = tutors.size()
        if (tutors.size() > listed.size()) {
            result.truncated = "Only the first ${listed.size()} of ${tutors.size()} tutors are listed, the ones who taught the most.".toString()
        }
        if (!unitsShown) {
            notes << UNITS_HIDDEN
        }
        if (tutors.empty) {
            notes << NO_TUTORS
        }
        result.notes = notes
        result.source = SOURCE
        String asOf = now.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        result.asOf = asOf
        if (tutors.empty) {
            return result
        }
        result.shown = "table card listing ${listed.size()} tutors".toString()

        List<String> columns = ['Tutor', "${course.code} classes".toString()] + (related ? ['Related classes'] : new ArrayList<String>()) +
                ['Last class'] + (slot != null ? ['Available'] : new ArrayList<String>())
        List<List<String>> rows = listed.collect { Taught it ->
            [it.contact.fullName, it.ofCourse.size().toString()] + (related ? [it.ofRelated.size().toString()] : new ArrayList<String>()) +
                    ["${it.last.uniqueCode}, ${it.last.startDateTime.toInstant().atZone(zone).format(CARD_DAY)}".toString()] +
                    (slot != null ? [busy.containsKey(it.contact.id) ? "No, ${busy[it.contact.id].join(', ')}".toString() : 'Yes'] : new ArrayList<String>())
        }
        String title = "Tutors who taught ${course.name}, ${period.label}".toString()
        return new AssistantLink(AssistantCard.forTable(title, columns, rows, SOURCE, asOf), result)
    }

    /**
     * The tutors of the roles: the ones who taught the most classes of the course first, then the most of the related
     * courses, then the one who taught last, then by name. A tutor with two roles in a class taught it once.
     *
     * @param day tutors who finished before this day are left out
     */
    private static List<Taught> rank(List<CourseClassTutor> roles, Long courseId, LocalDate day) {
        Map<Long, Taught> byContact = new LinkedHashMap<>()
        roles.each { CourseClassTutor role ->
            Tutor tutor = role.tutor
            if (tutor?.contact != null && !TimeSlotAvailabilityService.finishedBefore(tutor, day)) {
                byContact.computeIfAbsent(tutor.contact.id, { Long id -> new Taught(tutor.contact) }).add(role.courseClass, courseId)
            }
        }
        return byContact.values().sort(false, { Taught a, Taught b ->
            b.ofCourse.size() <=> a.ofCourse.size() ?: b.ofRelated.size() <=> a.ofRelated.size() ?:
                    b.last.startDateTime <=> a.last.startDateTime ?: ScheduleProposalService.compareNames(a.contact, b.contact)
        } as Comparator<Taught>)
    }

    /**
     * What a tutor taught: the ids of the classes, and the last one
     */
    private static final class Taught {

        final Contact contact
        final Set<Long> ofCourse = new HashSet<>()
        final Set<Long> ofRelated = new HashSet<>()
        CourseClass last

        Taught(Contact contact) {
            this.contact = contact
        }

        void add(CourseClass courseClass, Long courseId) {
            (courseClass.course.id == courseId ? ofCourse : ofRelated).add(courseClass.id)
            if (last == null || courseClass.startDateTime.after(last.startDateTime)) {
                last = courseClass
            }
        }
    }

    /**
     * @return the other courses that have a unit of the course, by code
     */
    private static List<Course> coursesSharingUnit(ObjectContext context, Course course) {
        List<Long> units = ObjectSelect.columnQuery(CourseModule, CourseModule.MODULE.dot(Module.ID))
                .where(CourseModule.COURSE.dot(Course.ID).eq(course.id))
                .select(context)
        if (units.empty) {
            return new ArrayList<Course>()
        }
        return ObjectSelect.query(CourseModule)
                .where(CourseModule.MODULE.dot(Module.ID).in(units))
                .and(CourseModule.COURSE.dot(Course.ID).ne(course.id))
                .prefetch(CourseModule.COURSE.disjoint())
                .select(context)
                .collect { CourseModule it -> it.course }
                .unique(false) { Course it -> it.id }
                .sort(false) { Course it -> it.code }
    }

    /**
     * Looks up the course by id, by its code or whole name ignoring case, or by the one course whose code or name
     * contains the text, as users say "First Aid" rather than its code.
     *
     * @throws AssistantToolException if there is no such course, or more than one
     */
    private static Course findCourse(String course, ObjectContext context) throws AssistantToolException {
        if (course.startsWith('id:')) {
            return AssistantLinks.find('Course', course, context) as Course
        }
        List<Course> exact = ObjectSelect.query(Course)
                .where(Course.CODE.eq(course))
                .or(Course.NAME.eq(course))
                .orderBy(Course.CODE.asc())
                .limit(MAX_COURSES_LISTED + 1)
                .select(context)
        List<Course> found = exact.findAll { Course it -> it.code?.equalsIgnoreCase(course) } ?: exact
        if (found.empty) {
            found = ObjectSelect.query(Course)
                    .where(Course.CODE.containsIgnoreCase(course))
                    .or(Course.NAME.containsIgnoreCase(course))
                    .orderBy(Course.CODE.asc())
                    .limit(MAX_COURSES_LISTED + 1)
                    .select(context)
        }
        if (found.size() == 1) {
            return found[0]
        }
        throw new AssistantToolException(found
                ? ("More than one course matches ${course}, e.g. ${found.take(MAX_COURSES_LISTED).collect { Course it -> "${it.code} ${it.name}" }.join(', ')}. " +
                'Ask the user which one, then give its code.').toString()
                : "There is no course ${course}. Ask the user for its code or name.".toString())
    }

    /**
     * @return the period the classes started in, the last 12 months up to today when none is given, or null if the
     * input isn't a period
     */
    private static ReportPeriod period(Map<String, Object> input, LocalDate today) {
        String period = text(input, PERIOD)
        return period == null
                ? new ReportPeriod(today.minusMonths(DEFAULT_MONTHS), today.plusDays(1), ReportPeriod.Unit.RANGE)
                : ReportPeriod.parse(period, today)
    }

    /**
     * @return true if the input gives any part of a time slot
     */
    private static boolean hasSlot(Map<String, Object> input) {
        return [TimeSlotInput.DATE, TimeSlotInput.START, TimeSlotInput.END].any { String it -> text(input, it) != null }
    }

    private static String text(Map<String, Object> input, String key) {
        Object value = input?.get(key)
        return value == null ? null : StringUtils.trimToNull(value.toString())
    }

    private static String local(Date date, ZoneId zone) {
        return date == null ? null : date.toInstant().atZone(zone).format(LOCAL_TIME)
    }

    private static Date date(LocalDateTime time, ZoneId zone) {
        return Date.from(time.atZone(zone).toInstant())
    }

    /**
     * @return now in the college's time zone
     */
    protected ZonedDateTime now() {
        return ZonedDateTime.now(CollegeTimeZone.of(preferenceController))
    }

    /**
     * @return how many tutors are listed at most
     */
    protected int maxTutors() {
        return MAX_TUTORS
    }
}
