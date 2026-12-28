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
import ish.oncourse.aql.AqlService
import ish.oncourse.aql.CompilationResult
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.api.function.EntityFunctions
import ish.oncourse.server.api.v1.model.SearchCountDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.oncourse.server.cayenne.CourseClass
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import javax.ws.rs.WebApplicationException
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.regex.Pattern

/**
 * A-02: "Copy all Term 1 classes into Term 2". The assistant doesn't create classes; it opens the class list with the
 * classes to copy and onCourse's own Duplicate dialog prefilled: the classes, how many days later the copies start, and
 * the parts of the classes the user asked to leave out. The user reviews the dialog's timetable and runs it themselves,
 * with their own permissions.
 * <p>
 * The classes are found by an AQL search, validated and run as the user, at most {@link #MAX_CLASSES} (L-10): a search
 * that matches more is refused, never cut short, as "copy all" must copy all. The route carries only the classes' ids,
 * as the list's search; the dialog's values travel on the card ({@link AssistantPrefillTool}).
 * <p>
 * onCourse stores no term dates, so the shift always comes from the user: the date the first copied class starts, or
 * a number of days or weeks, which the user must have written (L-06, {@link #notGivenByUser}). The server works the
 * days out from the earliest start of the classes, as the dialog does.
 */
@CompileStatic
class PrefillDuplicateClassesTool implements AssistantPrefillTool {

    static final String NAME = 'prefill_duplicate_classes'
    static final String SCREEN = 'duplicate_classes'
    static final String LIST_ROUTE = '/class'

    static final String AQL = 'aql'
    static final String STARTS_ON = 'startsOn'
    static final String DAYS = 'days'
    static final String LEAVE_OUT = 'leaveOut'

    // the field of the card's values with the classes' ids, also in its prefilled fields, so the dialog opens
    static final String CLASS_IDS = 'classIds'
    static final String DAYS_TO = 'daysTo'

    // L-10: the most records one card of the assistant covers
    static final int MAX_CLASSES = 50
    static final int MAX_DAYS = 3660
    // classes the model is told about by name
    static final int MAX_LISTED = 10

    // the Duplicate dialog's operation, and viewing classes
    static final LinkOperation DUPLICATE = new LinkOperation('/v1/list/entity/courseClass/duplicate', HttpMethod.POST)
    static final LinkOperation VIEW_CLASS = new LinkOperation("/v1/list/entity/courseClass/${AssistantLinks.ANY_ID}".toString(), HttpMethod.GET)

    /**
     * Parts of the classes the Duplicate dialog copies, which the user may ask to leave out: as the dialog names them,
     * with the field of its form and the words the user must have written to ask for it
     */
    static final Map<String, List<String>> OPTIONS = [
            'tutors'                : ['copyTutors', 'tutor'],
            'tutor roster overrides': ['tutorRosterOverrides', 'roster'],
            'sites and rooms'       : ['copySitesAndRooms', 'site|room|venue|campus'],
            'budget'                : ['copyCosts', 'budget|cost'],
            'training plan'         : ['copyTrainingPlans', 'training plan'],
            'discounts'             : ['applyDiscounts', 'discount'],
            'VET fields'            : ['copyVetData', 'vet'],
            'assessment tasks'      : ['copyAssessments', 'assessment'],
            'class notes'           : ['copyNotes', 'note'],
    ].asImmutable()

    static final String DATE_NOT_GIVEN = 'Refused: the user never wrote that date. onCourse stores no term dates, so ' +
            'never work out or assume when a term starts (L-06): ask the user on which date the first copied class ' +
            'should start, or how many days or weeks later the copies run, and call again with what they write.'
    static final String DAYS_NOT_GIVEN = 'Refused: the user never wrote that shift in days or weeks. Never work it out ' +
            'from term dates you assume (L-06): call again with startsOn, the date the user gave for the first copied ' +
            'class, or ask the user.'
    static final String OPTION_NOT_GIVEN = 'Refused: the user didn\'t ask to leave that out. Leave out only what the ' +
            'user asked for: call again with leaveOut [] otherwise; the user can untick it in the dialog.'

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern('d MMM yyyy', Locale.ENGLISH)

    private final ICayenneService cayenneService
    private final AqlService aqlService
    private final CountRecordsTool countRecords

    @Inject
    PrefillDuplicateClassesTool(ICayenneService cayenneService, AqlService aqlService, CountRecordsTool countRecords) {
        this.cayenneService = cayenneService
        this.aqlService = aqlService
        this.countRecords = countRecords
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return """\
Opens the class list with the classes to copy and onCourse's Duplicate dialog prefilled, as a card under your reply \
that the user clicks: for "Copy all Term 1 classes into Term 2" or "Run these classes again next term". It never \
creates classes: the user reviews the dialog's timetable and clicks Duplicate themselves. It is refused when the \
user's role can't duplicate classes.
aql: an AQL search of the CourseClass list for the classes to copy, e.g. "startDateTime >= 2027-02-01 and \
startDateTime <= 2027-04-09 and isCancelled is false", or by course, site or tags. At most ${MAX_CLASSES} classes, \
none of them a traineeship. onCourse stores no term dates: when you don't know the dates of the term to copy from, \
ask the user.
startsOn: the date the first copied class starts, yyyy-mm-dd, as the user gave it, e.g. the start of the new term; "" \
when giving days. days: how many days later the copies run, from what the user wrote, e.g. 91 for "13 weeks later"; 0 \
when giving startsOn. Never assume a term's dates: ask the user. Every class moves by the same number of days, so \
its weekday stays only when the shift is whole weeks.
leaveOut: parts the user asked not to copy, from: ${OPTIONS.keySet().join(', ')}; [] for none.""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (AQL)      : [type: 'string', description: 'AQL search of the classes to copy'] as Map<String, Object>,
                (STARTS_ON): [type: 'string', description: 'Date the first copied class starts, yyyy-mm-dd, or "" when giving days'] as Map<String, Object>,
                (DAYS)     : [type: 'integer', description: 'Days later the copies run, or 0 when giving startsOn'] as Map<String, Object>,
                (LEAVE_OUT): [type: 'array', items: [type: 'string'] as Map<String, Object>,
                              description: 'Parts the user asked not to copy, or [] for none'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.LINK
    }

    /**
     * Not used: see {@link #operations}
     */
    @Override
    String getApiPath() {
        return DUPLICATE.path
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.POST
    }

    @Override
    boolean isReturnsStudentData() {
        return false
    }

    @Override
    boolean isPilotAllowed() {
        return true
    }

    /**
     * Checks the shape of all of the input, as the tool isn't strict.
     */
    @Override
    String invalidInput(Map<String, Object> input) {
        if (input == null) {
            return 'Give the aql, startsOn, days and leaveOut of the classes to copy.'
        }
        Object aql = input.get(AQL)
        if (!(aql instanceof String) || !(aql as String).trim()) {
            return 'Give the AQL search of the classes to copy.'
        }
        if ((aql as String).length() > FilterListTool.MAX_AQL_CHARS) {
            return "The AQL search is too long, at most ${FilterListTool.MAX_AQL_CHARS} characters.".toString()
        }
        Object startsOn = input.get(STARTS_ON)
        if (!(startsOn instanceof String)) {
            return 'Give startsOn as a date, yyyy-mm-dd, or "" when giving days.'
        }
        Object days = input.get(DAYS)
        if (!(days instanceof Integer || days instanceof Long || days instanceof BigInteger) || Math.abs((days as Number).longValue()) > MAX_DAYS) {
            return "Give days as a whole number of days, at most ${MAX_DAYS}, or 0 when giving startsOn.".toString()
        }
        String date = (startsOn as String).trim()
        if (date && parseDate(date) == null) {
            return 'Give startsOn as a date, yyyy-mm-dd, e.g. 2027-04-27, or "".'
        }
        if (!date == ((days as Number).longValue() == 0L)) {
            return 'Give either startsOn, with days 0, or days, with startsOn "": exactly one of them.'
        }
        Object leaveOut = input.get(LEAVE_OUT)
        if (!(leaveOut instanceof List)) {
            return 'Give leaveOut as a list, [] for none.'
        }
        for (Object part : (leaveOut as List)) {
            if (!(part instanceof String) || option(part as String) == null) {
                return "leaveOut takes only these parts: ${OPTIONS.keySet().join(', ')}.".toString()
            }
        }
        return null
    }

    /**
     * L-06: the date or the shift must be the user's, as onCourse stores no term dates; and only parts the user named
     * are left out.
     */
    @Override
    String notGivenByUser(Map<String, Object> input, AssistantRequest request) {
        List<String> userTexts = request == null ? Collections.<String>emptyList() : request.userTexts.findAll { String it -> it != null }
        LocalDate startsOn = parseDate((input.get(STARTS_ON) as String).trim())
        if (startsOn != null && !userTexts.any { String it -> writesDate(it, startsOn) }) {
            return DATE_NOT_GIVEN
        }
        long days = (input.get(DAYS) as Number).longValue()
        if (startsOn == null && !userTexts.any { String it -> writesShift(it, days) }) {
            return DAYS_NOT_GIVEN
        }
        for (Object part : (input.get(LEAVE_OUT) as List)) {
            Pattern asked = Pattern.compile("\\b(${OPTIONS[option(part as String)][1]})", Pattern.CASE_INSENSITIVE)
            if (!userTexts.any { String it -> asked.matcher(it).find() }) {
                return OPTION_NOT_GIVEN
            }
        }
        return null
    }

    /**
     * @return true if the text gives the date: written as yyyy-mm-dd, as d/m (also with . or -), or as the day with
     * the month's name, e.g. "27 April", "April 27th", "27 Apr 2027". A number alone, e.g. "Term 2", isn't a date
     */
    static boolean writesDate(String text, LocalDate date) {
        if (text.contains(date.toString())) {
            return true
        }
        String day = "0?${date.dayOfMonth}"
        String month = "0?${date.monthValue}"
        if (Pattern.compile("(?<![\\d/.-])${day}\\s*[/.-]\\s*${month}(?![\\d])").matcher(text).find()) {
            return true
        }
        String full = date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        String names = "${full}|${full.substring(0, 3)}${full == 'September' ? '|Sept' : ''}"
        return Pattern.compile("(?<!\\d)${day}(?:st|nd|rd|th)?\\s+(?:of\\s+)?(?:${names})\\b", Pattern.CASE_INSENSITIVE).matcher(text).find() ||
                Pattern.compile("\\b(?:${names})\\.?\\s+${day}(?:st|nd|rd|th)?(?!\\d)", Pattern.CASE_INSENSITIVE).matcher(text).find()
    }

    /**
     * @return true if the text gives the shift as that many days, or weeks, e.g. "91 days" or "13 weeks"
     */
    static boolean writesShift(String text, long days) {
        long size = Math.abs(days)
        if (Pattern.compile("(?<!\\d)${size}\\s*days?\\b", Pattern.CASE_INSENSITIVE).matcher(text).find()) {
            return true
        }
        return size % 7 == 0 &&
                Pattern.compile("(?<!\\d)${size.intdiv(7)}\\s*weeks?\\b", Pattern.CASE_INSENSITIVE).matcher(text).find()
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    /**
     * Not checked by the executor for a link: {@link #link} checks what the search reads itself.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    /**
     * Duplicating classes, and viewing them: they are looked up as the user.
     */
    @Override
    List<LinkOperation> operations(Map<String, Object> input) {
        return [DUPLICATE, VIEW_CLASS]
    }

    @Override
    AssistantLink link(Map<String, Object> input) throws AssistantToolException {
        String aql = (input.get(AQL) as String).trim()
        ObjectContext context = cayenneService.newReadonlyContext

        SearchCountDTO count
        try {
            count = EntityFunctions.validateAndCount('CourseClass', aql, context, aqlService)
        } catch (WebApplicationException e) {
            ValidationErrorDTO error = e.response?.entity instanceof ValidationErrorDTO ? e.response.entity as ValidationErrorDTO : null
            throw new AssistantToolException(error?.errorMessage ?: "Can't search these classes")
        }
        if (!count.valid) {
            throw new AssistantToolException(FilterListTool.invalidAql(count.errors).replace(FilterListTool.NAME, NAME))
        }
        // a link isn't checked for what its input reads (AssistantToolExecutor.executeLink): it is checked here, and a
        // search of classes needs no students' or deny-listed data
        ToolDataAccess access = countRecords.dataAccess([(CountRecordsTool.ENTITY): 'CourseClass', (CountRecordsTool.AQL): aql] as Map<String, Object>)
        if (access.denied || access.unsupported || access.studentData) {
            throw new AssistantToolException('Refused: search the classes to copy only by their own details, e.g. ' +
                    'course, dates, site, room or tags, not by students, payments or other records.')
        }
        if (count.count == 0) {
            throw new AssistantToolException('No class matches the search. Check it, or ask the user which classes to copy.')
        }
        if (count.count > MAX_CLASSES) {
            throw new AssistantToolException("${count.count} classes match, and one card covers at most ${MAX_CLASSES}. " +
                    'Nothing is shown: narrow the search, e.g. by course or site, and offer the rest on later cards, or ' +
                    'ask the user.')
        }

        CompilationResult compiled = aqlService.compile(aql, CourseClass, context)
        List<CourseClass> classes = ObjectSelect.query(CourseClass).where(compiled.cayenneExpression.get())
                .orderBy(CourseClass.START_DATE_TIME.asc())
                .limit(MAX_CLASSES)
                .select(context)
        List<CourseClass> traineeships = classes.findAll { CourseClass it -> it.course?.isTraineeship }
        if (traineeships) {
            throw new AssistantToolException("${traineeships.size()} of these classes are traineeships, which the " +
                    'Duplicate dialog doesn\'t copy: each is copied on its own with "Duplicate traineeship and enrol". ' +
                    'Leave them out of the search (course.isTraineeship is false) and tell the user.')
        }

        List<String> leaveOut = (input.get(LEAVE_OUT) as List).collect { Object it -> option(it as String) }.unique() as List<String>
        Map<String, String> values = new LinkedHashMap<String, String>()
        List<String> fields = [CLASS_IDS]
        values.put(CLASS_IDS, classes.collect { CourseClass it -> AssistantLinks.id(it) }.join(','))

        CourseClass earliest = classes.findAll { CourseClass it -> it.startDateTime != null }
                .min { CourseClass it -> it.startDateTime.time }
        Map<String, Object> result = [
                screen    : SCREEN,
                classCount: classes.size(),
                classes   : classes.take(MAX_LISTED).collect { CourseClass it -> OfferChoicesTool.label(it) },
        ] as Map<String, Object>
        if (classes.size() > MAX_LISTED) {
            result.put('more', "and ${classes.size() - MAX_LISTED} more".toString())
        }
        long days = 0L
        if (earliest == null) {
            result.put('shift', 'None of these classes has sessions, so there are no dates to move: the dialog copies ' +
                    'them as they are.')
        } else {
            LocalDate startsOn = parseDate((input.get(STARTS_ON) as String).trim())
            days = startsOn != null ? ChronoUnit.DAYS.between(earliest.start, startsOn) : (input.get(DAYS) as Number).longValue()
            if (days == 0L) {
                throw new AssistantToolException("The first of these classes already starts on ${earliest.start.format(DATE)}: " +
                        'the copies would run on the same dates. Ask the user when the copies should start.')
            }
            values.put(DAYS_TO, String.valueOf(days))
            fields.add(DAYS_TO)
            result.put('firstClassStarts', earliest.start.format(DATE))
            result.put('firstCopyStarts', earliest.start.plusDays(days).format(DATE))
            result.put('daysLater', days)
            if (days % 7 != 0) {
                result.put('weekdays', "The shift isn't whole weeks, so every copy runs on another weekday than its " +
                        'class. Tell the user, and ask if that is what they want.')
            }
        }
        leaveOut.each { String option ->
            String field = OPTIONS[option][0]
            values.put(field, 'false')
            fields.add(field)
            // the dialog unticks tutor roster overrides with tutors
            if (field == 'copyTutors' && !values.containsKey('tutorRosterOverrides')) {
                values.put('tutorRosterOverrides', 'false')
                fields.add('tutorRosterOverrides')
            }
        }
        result.put('leftOut', leaveOut)
        int cancelled = classes.count { CourseClass it -> it.isCancelled } as int
        if (cancelled) {
            result.put('cancelled', "${cancelled} of these classes are cancelled and would be copied too: tell the user, and offer to leave them out (isCancelled is false).".toString())
        }
        result.put('shown', 'The class list with these classes and the Duplicate dialog, prefilled, is shown to the ' +
                'user as a card under your reply. Nothing is created until the user reviews the dialog and clicks ' +
                'Duplicate. Mention it briefly; never write its URL.')

        String search = "id in (${classes.collect { CourseClass it -> AssistantLinks.id(it) }.join(', ')})".toString()
        String route = "${LIST_ROUTE}?search=${URLEncoder.encode(search, StandardCharsets.UTF_8.name())}".toString()
        String title = earliest == null
                ? "Duplicate ${plural(classes.size())}".toString()
                : "Duplicate ${plural(classes.size())}, ${Math.abs(days)} days ${days > 0 ? 'later' : 'earlier'}".toString()
        AssistantCard card = new AssistantCard(title, route, SCREEN, 'CourseClass', null, fields, values)
        return new AssistantLink(card, result)
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        return link(input).result
    }

    private static String plural(int count) {
        return count == 1 ? '1 class' : "${count} classes".toString()
    }

    /**
     * @return the option as {@link #OPTIONS} names it, matched ignoring case, or null
     */
    static String option(String name) {
        String trimmed = StringUtils.trimToNull(name)
        return trimmed ? OPTIONS.keySet().find { String it -> it.equalsIgnoreCase(trimmed) } : null
    }

    static LocalDate parseDate(String text) {
        if (!(text ==~ /\d{4}-\d{2}-\d{2}/)) {
            return null
        }
        try {
            return LocalDate.parse(text)
        } catch (DateTimeParseException ignored) {
            return null
        }
    }
}
