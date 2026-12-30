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
import ish.common.types.EnrolmentStatus
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Enrolment
import ish.oncourse.server.cayenne.Room
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.security.api.IPermissionService
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.exp.ExpressionFactory
import org.apache.cayenne.query.ObjectSelect
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.regex.Matcher

/**
 * The classes that start in a period with fewer enrolments than their minimum places, or less than a percentage full
 * (A-07, the "Under-enrolled classes" chip), as a table card under the reply, for the model to suggest promoting,
 * merging or cancelling them. Read-only. For merging it gives other upcoming classes of the same course with enough
 * free places.
 * <p>
 * Classes and enrolments are those of the capacity figure of {@link ReportFiguresTool}: classes that aren't cancelled
 * and start in the period, in the college's time zone, and their enrolments with a status of
 * {@link EnrolmentStatus#STATUSES_LEGIT}. A class without a start date, e.g. a self-paced one, belongs to no period
 * and is left out, which the result says.
 * <p>
 * Needs the permissions to view classes, enrolments and courses; sites are named only to a user who may view them. It
 * reads only how many enrolments a class has, never whose, so, as {@link CheckSideEffectsTool}, it runs whether or not
 * the college allows the assistant to read student data.
 * <p>
 * Not strict ({@link AssistantNonStrictTool}): its input is checked here, whatever JSON the model sends.
 */
@CompileStatic
class UnderEnrolledClassesTool implements AssistantViewingTool, AssistantNonStrictTool {

    static final String NAME = 'list_under_enrolled_classes'
    static final String PERIOD = 'period'
    static final String BELOW_PERCENT = 'belowPercent'
    static final String SITE = 'site'

    static final int DEFAULT_DAYS = 28
    // at most a year at a time, so it never reads every class of a college by mistake
    static final int MAX_DAYS = 366
    static final int MAX_CLASSES = 30
    static final int MAX_MERGE_OPTIONS = 3
    // how long after the period another class of the course may start to be suggested for merging
    static final int MERGE_DAYS_AFTER = 91

    static final String INVALID_PERIOD = 'Unknown period. Give next_2_weeks, next_10_days or next_3_months; a month name ' +
            'such as january (the next one that isn\'t over); this_week, next_week, this_month, next_month, this_quarter ' +
            'or this_year; a month such as 2027-01; days such as 2027-01-01..2027-01-31; or an empty string for the ' +
            'next 4 weeks.'

    static final String SOURCE = 'onCourse class records (minimum and maximum places) and their enrolments'
    static final String ENROLLED = 'enrolled counts enrolments with the status Active, Awaiting confirmation, Not ' +
            'processed or In transaction. Cancelled classes are left out.'
    static final String LEFT_OUT = 'Classes without a start date, e.g. self-paced classes, belong to no period and are left out.'
    static final String SITES_HIDDEN = 'The user\'s role doesn\'t allow viewing sites, so no site is named.'

    private static final DateTimeFormatter CARD_DAY = DateTimeFormatter.ofPattern('EEE d MMM uuuu', Locale.ENGLISH)
    private static final DateTimeFormatter STARTS = DateTimeFormatter.ofPattern('EEE uuuu-MM-dd HH:mm', Locale.ENGLISH)

    private final ICayenneService cayenneService
    private final IPermissionService permissionService
    private final PreferenceController preferenceController

    @Inject
    UnderEnrolledClassesTool(ICayenneService cayenneService, IPermissionService permissionService,
                             PreferenceController preferenceController) {
        this.cayenneService = cayenneService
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
Lists the under-enrolled classes that start in a period, as the current user, on a table card under your reply. \
Read-only. Use it for "Under-enrolled classes", "Which classes in the next 2 weeks are under minimum?" or "Which \
January classes are under 50% full?". A class is under-enrolled when it has fewer enrolments than its minimum places, \
or with belowPercent when less than that percentage of its maximum places is taken.
Give period as next_2_weeks, next_10_days, next_3_months, a month name (the next one that isn't over), this_week, \
next_week, this_month, next_month, this_quarter, this_year, a month (2027-01) or days (2027-01-01..2027-01-31, both \
included). When the user names no period, don't ask: give an empty string for the next 4 weeks. You don't know \
today's date: use a named period unless the user gave the year.
The card lists the classes: don't list them all again. Answer with how many there are, the dates covered, and for the \
ones that matter most what the user could do: promote the class (e.g. when it isn't on the website), merge it with a \
class of its mergeWith, which is another upcoming class of the same course with places for all its students, or \
cancel it. Never suggest merging with a class that isn't in mergeWith, nor any of these for a class that has started. \
Then give the source and asOf time. Say so when truncated is given or total is 0. To link a class, call link_to_record \
with entity CourseClass and its ref, for at most 3 classes.""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (PERIOD)       : [type: 'string', description: 'When the classes start, e.g. next_2_weeks, january or 2027-01-01..2027-01-31, or an empty string for the next 4 weeks'] as Map<String, Object>,
                (BELOW_PERCENT): [type: 'integer', description: 'List classes less than this percentage full, 1 to 100, e.g. 50, or 0 for classes under their minimum places'] as Map<String, Object>,
                (SITE)         : [type: 'string', description: 'Name or id of a site to list only classes in its rooms, or an empty string for every site'] as Map<String, Object>,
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
     * Counts of enrolments only: no names or other personal data.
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
        return UnderEnrolledInput.parse(input, now().toLocalDate()).error
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): 'CourseClass']
    }

    /**
     * The classes, the enrolments it counts and the courses it names.
     */
    @Override
    List<String> viewedEntities(Map<String, Object> input) {
        return ['CourseClass', 'Enrolment', 'Course']
    }

    /**
     * A site given is looked up by its name, so viewing sites must be allowed too.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        String refused = UnderEnrolledInput.text(input?.get(SITE)) ? TimeSlotInput.siteViewRefused(permissionService) : null
        return refused ? new ToolDataAccess(null, null, refused, new TreeSet<String>()) : ToolDataAccess.NONE
    }

    /**
     * @return the table card and what the model is told about it
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        ZonedDateTime now = now()
        ZoneId zone = now.zone
        // checked again, as a run may come without invalidInput
        UnderEnrolledInput request = UnderEnrolledInput.parse(input, now.toLocalDate())
        if (request.error) {
            throw new AssistantToolException(request.error)
        }
        ReportPeriod period = request.period
        int belowPercent = request.belowPercent
        ObjectContext context = cayenneService.newReadonlyContext
        Site site = request.site ? TimeSlotInput.findSite(request.site, context) : null
        Date from = date(period.startTime, zone)
        Date to = date(period.endTime, zone)

        List<Places> classes = places(context, from, to, site, null)
        List<Places> under = classes.findAll { Places it -> it.under(belowPercent) }
                .sort(false, { Places a, Places b -> a.start <=> b.start ?: a.id <=> b.id } as Comparator<Places>)
        List<Places> listed = under.take(maxClasses())
        Map<Long, CourseClass> records = records(context, listed*.id)

        boolean sitesShown = TimeSlotInput.siteViewRefused(permissionService) == null
        Date nowDate = Date.from(now.toInstant())
        Set<Long> courseIds = listed.findAll { Places it -> it.enrolled > 0 && it.start.after(nowDate) }*.courseId as Set<Long>
        Date mergeTo = date(period.endTime.plusDays(MERGE_DAYS_AFTER), zone)
        List<Places> others = courseIds.empty || !mergeTo.after(nowDate) ? new ArrayList<Places>() : places(context, nowDate, mergeTo, null, courseIds)

        List<Map<String, Object>> rows = listed.collect { Places it ->
            CourseClass record = records[it.id]
            Map<String, Object> row = [
                    class  : record.uniqueCode,
                    ref    : AssistantLinks.idReference(it.id),
                    course : record.course.name,
                    starts : it.start.toInstant().atZone(zone).format(STARTS),
            ] as Map<String, Object>
            if (sitesShown) {
                row.site = record.room?.site?.name ?: 'none'
            }
            row.enrolled = it.enrolled
            row.minimum = it.minimum
            row.maximum = it.maximum
            row.percentFull = it.percentFull()
            row.onWebsite = Boolean.TRUE == record.isShownOnWeb
            if (it.start.after(nowDate)) {
                row.mergeWith = mergeOptions(it, others).collect { Places other ->
                    [class : "${record.course.code}-${other.code}".toString(), ref: AssistantLinks.idReference(other.id),
                     starts: other.start.toInstant().atZone(zone).format(STARTS), enrolled: other.enrolled,
                     freePlaces: other.free()] as Map<String, Object>
                }
            } else {
                row.started = true
            }
            row
        }

        String asOf = now.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        String rule = belowPercent > 0 ? "less than ${belowPercent}% full".toString() : 'under their minimum places'
        Map<String, Object> result = [
                rule    : "classes ${rule}".toString(),
                period  : [label: period.label, from: period.start.toString(), to: period.lastDay.toString(), isDefault: request.defaultPeriod],
                timeZone: zone.id,
        ] as Map<String, Object>
        if (site != null) {
            result.site = [id: site.id, name: site.name]
        }
        result.total = under.size()
        result.classesChecked = classes.size()
        result.classes = rows
        if (under.size() > listed.size()) {
            result.truncated = "Only the first ${listed.size()} of ${under.size()} classes are listed, by start date: a shorter period or a site lists the rest.".toString()
        }
        List<String> notes = [ENROLLED, LEFT_OUT]
        int unlimited = classes.count { Places it -> !it.comparable(belowPercent) } as int
        if (unlimited > 0) {
            notes << "${unlimited} of the classes checked have no ${belowPercent > 0 ? 'maximum' : 'minimum'} places set, so they are never listed.".toString()
        }
        if (!sitesShown) {
            notes << SITES_HIDDEN
        }
        result.notes = notes
        result.source = SOURCE
        result.asOf = asOf
        if (rows.empty) {
            return result
        }
        result.shown = "table card listing ${rows.size()} classes".toString()
        String title = "${under.size()} ${under.size() == 1 ? 'class' : 'classes'} ${rule}, ${period.label}".toString()
        return new AssistantLink(card(title, listed, records, sitesShown, zone, asOf), result)
    }

    private static AssistantCard card(String title, List<Places> listed, Map<Long, CourseClass> records, boolean sitesShown,
                                      ZoneId zone, String asOf) {
        List<String> columns = ['Class', 'Course', 'Starts'] + (sitesShown ? ['Site'] : new ArrayList<String>()) +
                ['Enrolled', 'Min', 'Max']
        List<List<String>> rows = listed.collect { Places it ->
            CourseClass record = records[it.id]
            [record.uniqueCode, record.course.name, it.start.toInstant().atZone(zone).format(CARD_DAY)] +
                    (sitesShown ? [record.room?.site?.name ?: ''] : new ArrayList<String>()) +
                    [it.enrolled.toString(), it.minimum?.toString() ?: '', it.maximum?.toString() ?: '']
        }
        return AssistantCard.forTable(title, columns, rows, SOURCE, asOf)
    }

    /**
     * Other upcoming classes of the same course with free places for every student of the class, the ones that start
     * closest to it first. None for a class nobody is enrolled in: there is nobody to move.
     */
    static List<Places> mergeOptions(Places places, List<Places> others) {
        if (places.enrolled == 0) {
            return new ArrayList<Places>()
        }
        return others.findAll { Places it -> it.courseId == places.courseId && it.id != places.id && it.free() >= places.enrolled }
                .sort(false, { Places a, Places b ->
                    Math.abs(a.start.time - places.start.time) <=> Math.abs(b.start.time - places.start.time) ?: a.id <=> b.id
                } as Comparator<Places>)
                .take(MAX_MERGE_OPTIONS)
    }

    /**
     * The classes that aren't cancelled and start in the range, with their places and enrolments: one query for the
     * classes and one that counts their enrolments, whatever the number of classes.
     *
     * @param site only classes in the site's rooms, or null for every class
     * @param courseIds only classes of these courses, or null for every course
     */
    private static List<Places> places(ObjectContext context, Date from, Date to, Site site, Set<Long> courseIds) {
        Map<Long, Integer> enrolled = new HashMap<>()
        List<Object[]> counts = ObjectSelect.columnQuery(Enrolment, Enrolment.COURSE_CLASS.dot(CourseClass.ID), Enrolment.ID.count())
                .where(startingIn("${Enrolment.COURSE_CLASS.name}.".toString(), from, to, site, courseIds))
                .and(Enrolment.STATUS.in(EnrolmentStatus.STATUSES_LEGIT))
                .select(context)
        // loops, not closures: a closure with an Object[] parameter takes varargs, so Groovy would wrap each row in an array
        for (Object[] row : counts) {
            enrolled.put((row[0] as Number).longValue(), (row[1] as Number).intValue())
        }

        List<Object[]> classes = ObjectSelect.columnQuery(CourseClass, CourseClass.ID, CourseClass.COURSE.dot(Course.ID), CourseClass.CODE,
                CourseClass.START_DATE_TIME, CourseClass.MINIMUM_PLACES, CourseClass.MAXIMUM_PLACES)
                .where(startingIn('', from, to, site, courseIds))
                .select(context)
        List<Places> result = []
        for (Object[] row : classes) {
            Long id = (row[0] as Number).longValue()
            result << new Places(id, (row[1] as Number).longValue(), row[2] as String, row[3] as Date, row[4] as Integer,
                    row[5] as Integer, enrolled[id] ?: 0)
        }
        return result
    }

    /**
     * @param path path to the class with its dot, e.g. courseClass., or an empty string
     */
    private static Expression startingIn(String path, Date from, Date to, Site site, Set<Long> courseIds) {
        Expression result = ExpressionFactory.matchExp(path + CourseClass.IS_CANCELLED.name, false)
                .andExp(ExpressionFactory.greaterOrEqualExp(path + CourseClass.START_DATE_TIME.name, from))
                .andExp(ExpressionFactory.lessExp(path + CourseClass.START_DATE_TIME.name, to))
        if (site != null) {
            result = result.andExp(ExpressionFactory.matchExp(path + CourseClass.ROOM.dot(Room.SITE).dot(Site.ID).name, site.id))
        }
        if (courseIds != null) {
            result = result.andExp(ExpressionFactory.inExp(path + CourseClass.COURSE.dot(Course.ID).name, courseIds))
        }
        return result
    }

    /**
     * @return the classes listed by id, with their course, room and site
     */
    private static Map<Long, CourseClass> records(ObjectContext context, List<Long> ids) {
        if (ids.empty) {
            return new HashMap<Long, CourseClass>()
        }
        return ObjectSelect.query(CourseClass)
                .where(CourseClass.ID.in(ids))
                .prefetch(CourseClass.COURSE.disjoint())
                .prefetch(CourseClass.ROOM.disjoint())
                .prefetch(CourseClass.ROOM.dot(Room.SITE).disjoint())
                .select(context)
                .collectEntries { CourseClass it -> [(it.id): it] } as Map<Long, CourseClass>
    }

    /**
     * @return now in the college's time zone
     */
    protected ZonedDateTime now() {
        return ZonedDateTime.now(CollegeTimeZone.of(preferenceController))
    }

    /**
     * @return how many classes are listed at most
     */
    protected int maxClasses() {
        return MAX_CLASSES
    }

    private static Date date(LocalDateTime time, ZoneId zone) {
        return Date.from(time.atZone(zone).toInstant())
    }

    /**
     * A class's places and how many are taken
     */
    static final class Places {

        final Long id
        final Long courseId
        final String code
        final Date start
        final Integer minimum
        final Integer maximum
        final int enrolled

        Places(Long id, Long courseId, String code, Date start, Integer minimum, Integer maximum, int enrolled) {
            this.id = id
            this.courseId = courseId
            this.code = code
            this.start = start
            this.minimum = minimum
            this.maximum = maximum
            this.enrolled = enrolled
        }

        /**
         * @param belowPercent the percentage of the maximum places, or 0 for the minimum places
         * @return true if the class has fewer enrolments than that; as many aren't fewer
         */
        boolean under(int belowPercent) {
            if (!comparable(belowPercent)) {
                return false
            }
            return belowPercent > 0 ? enrolled * 100L < (long) belowPercent * maximum : enrolled < minimum
        }

        /**
         * @return false if the class has no places set to compare its enrolments with
         */
        boolean comparable(int belowPercent) {
            Integer places = belowPercent > 0 ? maximum : minimum
            return places != null && places > 0
        }

        int free() {
            return maximum == null ? 0 : Math.max(0, maximum - enrolled)
        }

        BigDecimal percentFull() {
            return maximum == null || maximum <= 0 ? null
                    : BigDecimal.valueOf(enrolled * 100L).divide(BigDecimal.valueOf(maximum.longValue()), 1, RoundingMode.HALF_UP)
        }
    }

    /**
     * The tool's input, checked: any JSON the model sends gives either a valid input or an error for the model, which
     * never quotes the input. An empty string, 0 and a missing value are all "not given".
     */
    static final class UnderEnrolledInput {

        static final int MAX_TEXT_LENGTH = 100

        String error
        ReportPeriod period
        boolean defaultPeriod
        int belowPercent
        String site

        private static UnderEnrolledInput invalid(String error) {
            return new UnderEnrolledInput(error: error)
        }

        /**
         * @param today today in the college's time zone
         */
        static UnderEnrolledInput parse(Map<String, Object> input, LocalDate today) {
            Map<String, Object> values = input ?: new HashMap<String, Object>()
            UnderEnrolledInput result = new UnderEnrolledInput()

            Object period = values.get(PERIOD)
            if (period != null && !(period instanceof String)) {
                return invalid(INVALID_PERIOD)
            }
            result.defaultPeriod = StringUtils.isBlank(period as String)
            result.period = result.defaultPeriod
                    ? new ReportPeriod(today, today.plusDays(DEFAULT_DAYS), ReportPeriod.Unit.RANGE)
                    : parsePeriod(period as String, today)
            if (result.period == null || !result.period.reasonable) {
                return invalid(INVALID_PERIOD)
            }
            if (ChronoUnit.DAYS.between(result.period.start, result.period.end) > MAX_DAYS) {
                return invalid('The period is too long: list at most a year at a time.')
            }

            Integer percent = percent(values.get(BELOW_PERCENT))
            if (percent == null) {
                return invalid('Give belowPercent as a whole number from 1 to 100, or 0 for classes under their minimum places.')
            }
            result.belowPercent = percent

            Object site = values.get(SITE)
            if (site != null && !(site instanceof String || site instanceof Integer || site instanceof Long)) {
                return invalid('Give the site as its name or id, or an empty string.')
            }
            result.site = text(site)
            if (result.site != null && result.site.length() > MAX_TEXT_LENGTH) {
                return invalid('The site is too long.')
            }
            return result
        }

        static String text(Object value) {
            return value == null ? null : StringUtils.trimToNull(value.toString())
        }

        /**
         * Resolves next_2_weeks and the like, from today, and the ranges check_conflicts takes, where a month name is
         * the next one that isn't over.
         *
         * @return the period, or null if it isn't one
         */
        private static ReportPeriod parsePeriod(String value, LocalDate today) {
            String period = value.trim().toLowerCase(Locale.ENGLISH).replaceAll(/\s+/, '_')
            Matcher next = period =~ /^next_(\d{1,3})_(day|week|month)s?$/
            if (next.matches()) {
                int number = Integer.parseInt(next.group(1))
                if (number == 0) {
                    return null
                }
                LocalDate end = next.group(2) == 'day' ? today.plusDays(number)
                        : (next.group(2) == 'week' ? today.plusWeeks(number) : today.plusMonths(number))
                return new ReportPeriod(today, end, ReportPeriod.Unit.RANGE)
            }
            // days may be given with spaces, e.g. 2027-01-01 to 2027-01-31
            return CheckConflictsTool.period(value, today) ?: CheckConflictsTool.period(period, today)
        }

        /**
         * @return the percentage, 0 for none, or null if it isn't one
         */
        private static Integer percent(Object value) {
            if (value == null || (value instanceof String && StringUtils.isBlank(value as String))) {
                return 0
            }
            String text = value.toString().trim()
            if (text.endsWith('%')) {
                text = text.substring(0, text.length() - 1).trim()
            }
            // 50 or 50.0
            if (!(value instanceof Number || value instanceof String) || !(text ==~ /\d{1,3}(\.0+)?/)) {
                return null
            }
            int percent = new BigDecimal(text).intValue()
            return percent > 100 ? null : percent
        }
    }
}
