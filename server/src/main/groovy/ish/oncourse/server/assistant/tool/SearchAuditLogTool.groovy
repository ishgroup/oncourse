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
import groovy.json.JsonOutput
import groovy.transform.CompileStatic
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.cayenne.Audit
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Invoice
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.AuditValues
import ish.oncourse.types.AuditAction
import ish.oncourse.types.AuditSource
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.Persistent
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.map.ObjEntity
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.regex.Pattern

/**
 * Answers audit-log questions such as "Who changed the First Aid fee last week?": the entries of the audit log in a
 * date range, newest first, as the Audit log screen lists them (GET /list?entity=Audit), with the same permission:
 * viewing the audit log. Read-only.
 * <p>
 * The audit log is deny-listed for the assistant (logs), except for this tool: see {@link AssistantDenyList#denied}.
 * What it returns of an entry:
 * <ul>
 *     <li>when, who, the source (changes the assistant made are marked), the action, the entity and the record id of
 *     every entry;</li>
 *     <li>of an entry about a deny-listed area, e.g. payments, nothing more;</li>
 *     <li>the changed fields, their before/after values (recorded for the assistant's changes only), the message and
 *     the assistant request text, and the record's name: only for records without personal data
 *     ({@link AqlDataAccess#OTHER_DATA}), or for any record when the college allows the assistant to read student
 *     data. Otherwise the changed fields' names only. While it doesn't, the message of a created or deleted record,
 *     which has the record's summary, is left out too;</li>
 *     <li>secret values never: they are masked by {@link AuditValues} again on reading, and left out;</li>
 *     <li>a reference for link_to_record, for records it links to that the user may view.</li>
 * </ul>
 * The date range is required or defaulted to the last 7 days and at most {@link #MAX_DAYS} days; at most
 * {@link #MAX_ENTRIES} entries, of at most {@link #MAX_RESULT_CHARS} characters, are returned, and the result says
 * when there were more.
 */
@CompileStatic
class SearchAuditLogTool implements AssistantTool {

    static final String NAME = 'search_audit_log'

    static final String PERIOD = 'period'
    static final String FROM = 'from'
    static final String TO = 'to'
    static final String ENTITY = 'entity'
    static final String RECORD_ID = 'recordId'
    static final String USER = 'user'
    static final String SOURCE = 'source'
    static final String FIELD = 'field'

    static final List<String> PERIODS = ['', 'today', 'yesterday', 'this week', 'last week', 'this month',
                                         'last month', 'last 7 days', 'last 30 days', 'last 90 days'].asImmutable()
    static final String DEFAULT_PERIOD = 'last 7 days'
    static final List<String> SOURCES = ([''] + AuditSource.values().collect { AuditSource it -> it.name() }).asImmutable()

    static final int MAX_DAYS = 366
    static final int MAX_ENTRIES = 25
    // a created record's values can hold every field, and texts can be long
    static final int MAX_CHANGES = 20
    static final int MAX_VALUE_LENGTH = 100
    static final int MAX_TEXT_LENGTH = 300
    // of the entries as JSON, so a result stays a small part of the model's context
    static final int MAX_RESULT_CHARS = 30_000
    // entries read for a search by field, which may match in other parts of an entry, e.g. its values, read in pages
    static final int PAGE_SIZE = 100
    static final int MAX_SCANNED = 1000
    static final int MAX_FILTER_LENGTH = 100

    static final String UPDATED_FIELDS = 'Updated fields: '
    static final String UPDATED_BY = 'Updated by '
    static final String UPDATED_BY_END = ' : '
    private static final Pattern EMAIL = ~/[A-Za-z0-9._%+\-]+@[A-Za-z0-9\-]+(\.[A-Za-z0-9\-]+)+/
    static final String EMAIL_REMOVED = '[email removed]'

    static final String STUDENT_DATA_WITHHELD = "values, message, request text and record name: this college doesn't " +
            'allow the onCourse Assistant to read student data, and this record may hold personal data'

    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE
    private static final DateTimeFormatter TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME

    private final ICayenneService cayenneService
    private final IPermissionService permissionService
    private final PreferenceController preferenceController
    private final Clock clock
    // entries read at most for a search by field; tests lower it
    int maxScanned = MAX_SCANNED

    @Inject
    SearchAuditLogTool(ICayenneService cayenneService, IPermissionService permissionService,
                       PreferenceController preferenceController) {
        this(cayenneService, permissionService, preferenceController, Clock.systemDefaultZone())
    }

    SearchAuditLogTool(ICayenneService cayenneService, IPermissionService permissionService,
                       PreferenceController preferenceController, Clock clock) {
        this.cayenneService = cayenneService
        this.permissionService = permissionService
        this.preferenceController = preferenceController
        this.clock = clock
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return """\
Searches the onCourse audit log, as the current user: who changed, created or deleted which records and when, \
newest first, like the Audit log screen. Read-only. Use it for questions such as "Who changed the First Aid fee last \
week?". It is refused when the user's role can't view the audit log.
Give a period, or from and to dates (2026-12-01; both inclusive), or neither for the last 7 days; at most \
${MAX_DAYS} days. Narrow it with the entity (e.g. CourseClass for a class and its fee, Course, Contact, Enrolment), \
the record id, part of the user's name, the source (ASSISTANT for the changes the onCourse Assistant made) and part \
of a changed field's name (e.g. fee); give an empty string for each one you don't use.
The result has the date range searched and the "as of" time, and at most ${MAX_ENTRIES} entries: say so when it is \
truncated. Each entry has when, who, the source, the action, the entity and record id, and the changed fields; \
values before and after are recorded for the onCourse Assistant's changes only. For a link to the record, call \
link_to_record with the entry's link.""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (PERIOD)   : [type: 'string', enum: PERIODS,
                              description: 'Period to search, or an empty string when giving dates or none'] as Map<String, Object>,
                (FROM)     : [type: 'string', description: 'First day to search, e.g. 2026-11-24, or an empty string'] as Map<String, Object>,
                (TO)       : [type: 'string', description: 'Last day to search, e.g. 2026-11-30, or an empty string for up to now'] as Map<String, Object>,
                (ENTITY)   : [type: 'string', description: 'onCourse entity of the changed records, e.g. CourseClass, or an empty string for all'] as Map<String, Object>,
                (RECORD_ID): [type: 'string', description: 'Id of the changed record, or an empty string; needs the entity'] as Map<String, Object>,
                (USER)     : [type: 'string', description: 'Part of the name of the user who made the change, or an empty string'] as Map<String, Object>,
                (SOURCE)   : [type: 'string', enum: SOURCES,
                              description: 'Where the change came from, or an empty string for all'] as Map<String, Object>,
                (FIELD)    : [type: 'string', description: 'Part of the name of a changed field, e.g. fee, or an empty string. Finds updates, and records the onCourse Assistant created or deleted'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.READ
    }

    /**
     * The operation of the Audit log screen's list: its permission is viewing the audit log
     */
    @Override
    String getApiPath() {
        return '/v1/list'
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.GET
    }

    /**
     * The tool withholds personal data itself while the college doesn't allow student data, see the class comment,
     * so it is never refused for it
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
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): Audit.simpleName]
    }

    /**
     * It reads the audit log only, whose entries about deny-listed areas and personal data it withholds itself
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        String period = text(input, PERIOD) ?: ''
        if (!(period in PERIODS)) {
            return "Unknown period. Give one of ${PERIODS.findAll { String it -> it }.join(', ')}, or dates.".toString()
        }
        String from = text(input, FROM)
        String to = text(input, TO)
        if (period && (from || to)) {
            return 'Give a period or dates, not both.'
        }
        LocalDate fromDate = date(from)
        LocalDate toDate = date(to)
        if ((from && fromDate == null) || (to && toDate == null)) {
            return 'Give dates as YYYY-MM-DD, e.g. 2026-12-01.'
        }
        if (fromDate != null && toDate != null) {
            if (fromDate.isAfter(toDate)) {
                return 'The from date is after the to date.'
            }
            if (ChronoUnit.DAYS.between(fromDate, toDate) >= MAX_DAYS) {
                return "Search at most ${MAX_DAYS} days at a time.".toString()
            }
        }
        if (fromDate != null && fromDate.isAfter(LocalDate.now(clock))) {
            return 'The from date is after today: the audit log has no entries for it yet.'
        }
        if (fromDate != null && toDate == null && ChronoUnit.DAYS.between(fromDate, LocalDate.now(clock)) >= MAX_DAYS) {
            return "Search at most ${MAX_DAYS} days at a time: give a to date too.".toString()
        }

        String entity = text(input, ENTITY)
        if (entity && entityName(entity) == null) {
            // the entity isn't quoted: it comes from the model, which may have read it in untrusted data
            return 'Unknown entity. Give an onCourse entity name, e.g. CourseClass, Course, Contact or Enrolment.'
        }
        String recordId = text(input, RECORD_ID)
        if (recordId && !(recordId ==~ /\d{1,18}/)) {
            return 'Give the record id as a number.'
        }
        if (recordId && !entity) {
            return 'Give the entity of the record too.'
        }
        String user = text(input, USER)
        if (user && (user.length() > MAX_FILTER_LENGTH || !words(user))) {
            return 'Give part of the name of the user, e.g. their first or last name.'
        }
        String source = text(input, SOURCE) ?: ''
        if (!(source in SOURCES)) {
            return "Unknown source. Give one of ${SOURCES.findAll { String it -> it }.join(', ')}.".toString()
        }
        String field = text(input, FIELD)
        if (field && !(field ==~ /[A-Za-z0-9]{1,64}/)) {
            return 'Give part of the field name as one word, e.g. fee.'
        }
        return null
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        ZonedDateTime now = ZonedDateTime.now(clock)
        Range range = range(input, now)
        ObjectContext context = cayenneService.newReadonlyContext

        String entity = text(input, ENTITY) ? entityName(text(input, ENTITY)) : null
        String recordId = text(input, RECORD_ID)
        String user = text(input, USER)
        String source = text(input, SOURCE)
        String field = text(input, FIELD)

        Expression where = Audit.CREATED.gte(Date.from(range.start.toInstant()))
                .andExp(Audit.CREATED.lt(Date.from(range.end.toInstant())))
        if (entity) {
            where = where.andExp(Audit.ENTITY_IDENTIFIER.eq(entity))
        }
        if (recordId) {
            where = where.andExp(Audit.ENTITY_ID.eq(Long.valueOf(recordId)))
        }
        if (source) {
            where = where.andExp(Audit.SOURCE.eq(AuditSource.valueOf(source)))
        }
        if (user) {
            for (String word : words(user)) {
                String like = "%${word}%".toString()
                where = where.andExp(Audit.SYSTEM_USER.dot(SystemUser.FIRST_NAME).likeIgnoreCase(like)
                        .orExp(Audit.SYSTEM_USER.dot(SystemUser.LAST_NAME).likeIgnoreCase(like)))
            }
        }
        if (field) {
            // a rough match: the fields of an update are in its message, those of the assistant's changes in their
            // recorded values too (see fieldsOf); the entries are matched exactly below
            String like = "%${field}%".toString()
            where = where.andExp(Audit.MESSAGE.likeIgnoreCase(like)
                    .orExp(Audit.BEFORE_VALUES.likeIgnoreCase(like))
                    .orExp(Audit.AFTER_VALUES.likeIgnoreCase(like)))
        }

        // newest first, as the Audit log screen sorts them, until one more entry than is shown matches; a search by
        // field reads pages of rough matches, at most maxScanned entries
        List<Audit> audits = []
        boolean truncated = false
        boolean scanLimitReached = false
        int scanned = 0
        while (true) {
            int pageSize = field ? Math.min(PAGE_SIZE, maxScanned - scanned) : MAX_ENTRIES + 1
            List<Audit> page = ObjectSelect.query(Audit)
                    .where(where)
                    .orderBy(Audit.CREATED.desc(), Audit.ID.desc())
                    .prefetch(Audit.SYSTEM_USER.joint())
                    .offset(scanned)
                    .limit(pageSize)
                    .select(context)
            scanned += page.size()
            for (Audit audit : page) {
                if (matches(audit, field)) {
                    if (audits.size() == MAX_ENTRIES) {
                        truncated = true
                        break
                    }
                    audits.add(audit)
                }
            }
            if (truncated || !field || page.size() < pageSize) {
                break
            }
            if (scanned >= maxScanned) {
                // the range may have more matching entries, which weren't read
                truncated = true
                scanLimitReached = true
                break
            }
        }

        boolean studentDataAllowed = preferenceController.assistantStudentDataAllowed
        Records records = new Records(context, permissionService, studentDataAllowed)
        List<Map<String, Object>> entries = []
        int chars = 0
        for (Audit audit : audits) {
            Map<String, Object> entry = entry(audit, studentDataAllowed, records, now)
            chars += JsonOutput.toJson(entry).length()
            if (chars > MAX_RESULT_CHARS && !entries.empty) {
                truncated = true
                break
            }
            entries.add(entry)
        }

        Map<String, Object> searched = [
                from    : range.start.format(TIME),
                until   : range.end.format(TIME),
                period  : range.description,
                timeZone: now.zone.id,
        ] as Map<String, Object>
        Map<String, Object> filters = [:]
        [(ENTITY): entity, (RECORD_ID): recordId, (USER): user, (SOURCE): source, (FIELD): field].each { String name, String value ->
            if (value) {
                filters.put(name, value)
            }
        }

        Map<String, Object> result = [
                asOf    : now.format(TIME),
                searched: searched,
                filters : filters,
                entries : entries,
                shown   : entries.size(),
                truncated: truncated,
        ] as Map<String, Object>
        if (scanLimitReached) {
            result.truncatedNote = "Only the newest ${maxScanned} entries of the range were searched for the field, so ".toString() +
                    'older changes of it may be missing. Narrow the dates or the filters, or see them all in the Audit log screen.'
        } else if (truncated) {
            result.truncatedNote = "More entries match: only the newest ${entries.size()} are shown. Narrow the dates or ".toString() +
                    'the filters, or see them all in the Audit log screen.'
        }
        List<String> notes = ['Changes made by users record which fields changed but not their values; the changes ' +
                                      'the onCourse Assistant made record the values before and after.']
        if (!studentDataAllowed) {
            notes.add("This college doesn't allow the onCourse Assistant to read student data: entries about records " +
                    'that may hold personal data show the changed fields only, not their values.')
        }
        result.notes = notes
        return result
    }

    private Map<String, Object> entry(Audit audit, boolean studentDataAllowed, Records records, ZonedDateTime now) {
        String entity = audit.entityIdentifier
        Map<String, Object> entry = [
                auditId : audit.id,
                when    : audit.created ? ZonedDateTime.ofInstant(audit.created.toInstant(), now.zone).format(TIME) : null,
                who     : audit.systemUser ? audit.systemUser.fullName : 'no user',
                source  : audit.source?.displayName ?: 'not recorded',
                madeByAssistant: audit.source == AuditSource.ASSISTANT,
                action  : audit.action?.displayName,
                entity  : entity,
                recordId: audit.entityId,
        ] as Map<String, Object>

        String denied = denied(entity)
        if (denied) {
            entry.withheld = "details: the onCourse Assistant never works with ${denied}. The user can see them in the Audit log screen.".toString()
            return entry
        }

        Map<String, Object> link = records.link(entity, audit.entityId)
        if (link) {
            entry.link = link
        }

        List<String> fields = fieldsOf(audit)
        if (fields) {
            entry.changedFields = fields
        }
        if (!studentDataAllowed && !(entity in AqlDataAccess.OTHER_DATA)) {
            entry.withheld = STUDENT_DATA_WITHHELD
            return entry
        }

        String name = records.name(entity, audit.entityId)
        if (name) {
            entry.record = name
        }
        List<Map<String, Object>> changes = changes(entity, audit)
        if (changes) {
            entry.changes = changes
        }
        if (audit.requestText) {
            entry.request = cut(audit.requestText, MAX_TEXT_LENGTH)
        }
        // the message of a created or deleted record has its summary, which may name a person, e.g. a class's tutor
        if (audit.message && (studentDataAllowed || audit.action == AuditAction.UPDATE)) {
            entry.message = cut(message(audit), MAX_TEXT_LENGTH)
        }
        return entry
    }

    /**
     * @return true if the entry matches the search by field, or there is none
     */
    private static boolean matches(Audit audit, String field) {
        if (!field) {
            return true
        }
        // the fields of deny-listed areas are withheld, so they aren't searched either
        if (denied(audit.entityIdentifier)) {
            return false
        }
        // the rough match may be in another part, e.g. the user's email or a value
        return fieldsOf(audit).any { String it -> it.toLowerCase().contains(field.toLowerCase()) }
    }

    /**
     * @return the message without the email of the user who made the change, as the entry names them already:
     * "Updated fields: feeExGst,maximumPlaces" for "Updated fields: Updated by user@example.edu : feeExGst,maximumPlaces",
     * "Entity created: Room 5" for "Entity created by user@example.edu: Room 5"; any other email in it is removed
     */
    static String message(Audit audit) {
        String message = audit.message
        if (message == null) {
            return null
        }
        if (message.startsWith(UPDATED_FIELDS)) {
            String list = message.substring(UPDATED_FIELDS.length())
            if (list.startsWith(UPDATED_BY) && list.contains(UPDATED_BY_END)) {
                message = UPDATED_FIELDS + list.substring(list.indexOf(UPDATED_BY_END) + UPDATED_BY_END.length())
            }
        } else if (audit.action != null) {
            // the default message of AuditService
            String by = "${audit.action.displayName} by ".toString()
            int end = message.indexOf(': ', by.length())
            if (message.startsWith(by) && end > 0) {
                message = audit.action.displayName + message.substring(end)
            }
        }
        return EMAIL.matcher(message).replaceAll(EMAIL_REMOVED)
    }

    /**
     * @return the deny-listed area of the entity, or null
     */
    private static String denied(String entity) {
        return entity ? AssistantDenyList.ENTITIES.get(entity.toLowerCase()) : null
    }

    /**
     * @return names of the fields the entry changed: those of its recorded values, or, for an update without them,
     * those its message lists: "Updated fields: Updated by user@example.edu : feeExGst,maximumPlaces"
     */
    static List<String> fieldsOf(Audit audit) {
        Set<String> fields = new TreeSet<String>(audit.before.keySet())
        fields.addAll(audit.after.keySet())
        if (!fields.empty) {
            return new ArrayList<String>(fields)
        }
        String message = audit.message
        if (audit.action != AuditAction.UPDATE || !message?.startsWith(UPDATED_FIELDS)) {
            return []
        }
        String list = message.substring(UPDATED_FIELDS.length())
        if (list.startsWith(UPDATED_BY) && list.contains(UPDATED_BY_END)) {
            list = list.substring(list.indexOf(UPDATED_BY_END) + UPDATED_BY_END.length())
        }
        return list.split(',').collect { String it -> it.trim() }.findAll { String it -> it ==~ /[A-Za-z0-9_.]{1,64}/ }
    }

    /**
     * @return the recorded before/after values, masked by the current rules of {@link AuditValues}, as they may have
     * been recorded under older ones; secret values are left out
     */
    private static List<Map<String, Object>> changes(String entity, Audit audit) {
        Map<String, Object> before = AuditValues.parse(AuditValues.toJson(entity ?: '', audit.before))
        Map<String, Object> after = AuditValues.parse(AuditValues.toJson(entity ?: '', audit.after))
        List<String> fields = new ArrayList<String>(new TreeSet<String>(before.keySet() + after.keySet()))
        List<Map<String, Object>> changes = []
        for (String field : fields.take(MAX_CHANGES)) {
            if (before.get(field) == AuditValues.MASK || after.get(field) == AuditValues.MASK) {
                changes.add([field: field, hidden: 'secret, never shown'] as Map<String, Object>)
            } else {
                changes.add([field: field, before: value(before.get(field)), after: value(after.get(field))] as Map<String, Object>)
            }
        }
        if (fields.size() > MAX_CHANGES) {
            changes.add([more: "${fields.size() - MAX_CHANGES} more fields, see the entry in the Audit log screen".toString()] as Map<String, Object>)
        }
        return changes
    }

    private static String value(Object value) {
        String text = value instanceof BigDecimal ? (value as BigDecimal).toPlainString() : value?.toString()
        return text == null ? null : cut(text, MAX_VALUE_LENGTH)
    }

    private static String cut(String text, int length) {
        return text.length() > length ? text.substring(0, length) + '…' : text
    }

    /**
     * The date range searched: from the start, inclusive, until the end, exclusive
     */
    static class Range {
        final ZonedDateTime start
        final ZonedDateTime end
        final String description

        Range(ZonedDateTime start, ZonedDateTime end, String description) {
            this.start = start
            this.end = end
            this.description = description
        }
    }

    /**
     * @return the range of a valid input: its period, its dates (the to date up to its end, or up to now), or the
     * last 7 days
     */
    static Range range(Map<String, Object> input, ZonedDateTime now) {
        LocalDate today = now.toLocalDate()
        ZonedDateTime midnight = today.atStartOfDay(now.zone)
        LocalDate from = date(text(input, FROM))
        LocalDate to = date(text(input, TO))
        if (from != null || to != null) {
            ZonedDateTime end = to != null ? to.plusDays(1).atStartOfDay(now.zone) : now
            LocalDate first = from ?: to.minusDays(6)
            String description = "${first.format(DATE)} to ${to ? to.format(DATE) : 'now'}".toString()
            return new Range(first.atStartOfDay(now.zone), end, description)
        }
        String period = text(input, PERIOD) ?: DEFAULT_PERIOD
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        switch (period) {
            case 'today':
                return new Range(midnight, now, period)
            case 'yesterday':
                return new Range(midnight.minusDays(1), midnight, period)
            case 'this week':
                return new Range(monday.atStartOfDay(now.zone), now, period)
            case 'last week':
                return new Range(monday.minusWeeks(1).atStartOfDay(now.zone), monday.atStartOfDay(now.zone), period)
            case 'this month':
                return new Range(today.withDayOfMonth(1).atStartOfDay(now.zone), now, period)
            case 'last month':
                LocalDate first = today.withDayOfMonth(1)
                return new Range(first.minusMonths(1).atStartOfDay(now.zone), first.atStartOfDay(now.zone), period)
            case 'last 30 days':
                return new Range(midnight.minusDays(29), now, period)
            case 'last 90 days':
                return new Range(midnight.minusDays(89), now, period)
            default:
                return new Range(midnight.minusDays(6), now, DEFAULT_PERIOD)
        }
    }

    /**
     * The records of the entries: their names and links, looked up only for the entities the user may view.
     */
    private static class Records {
        private final ObjectContext context
        private final IPermissionService permissionService
        private final boolean studentDataAllowed
        private final Map<String, Boolean> viewable = [:]
        private final Map<String, Persistent> found = [:]

        Records(ObjectContext context, IPermissionService permissionService, boolean studentDataAllowed) {
            this.context = context
            this.permissionService = permissionService
            this.studentDataAllowed = studentDataAllowed
        }

        /**
         * @return what link_to_record links the record by, if it links the entity, the user may view it and it still
         * exists
         */
        Map<String, Object> link(String entity, Long id) {
            Persistent record = record(entity, id)
            if (record == null) {
                return null
            }
            String reference
            switch (record) {
                case Course:
                    reference = (record as Course).code
                    break
                case CourseClass:
                    CourseClass courseClass = record as CourseClass
                    reference = courseClass.course?.code && courseClass.code ? "${courseClass.course.code}-${courseClass.code}".toString() : null
                    break
                case Invoice:
                    reference = (record as Invoice).invoiceNumber?.toString()
                    break
                default:
                    reference = id.toString()
            }
            return reference ? [entity: entity, reference: reference] as Map<String, Object> : null
        }

        /**
         * @return the record's name, if the link has it and it may go to the model
         */
        String name(String entity, Long id) {
            if (!studentDataAllowed && !(entity in AqlDataAccess.OTHER_DATA)) {
                return null
            }
            Persistent record = record(entity, id)
            if (record instanceof CourseClass) {
                // the class code alone doesn't tell the model which course it is, e.g. First Aid
                String course = (record as CourseClass).course?.name
                return course ? "${AssistantLinks.name(record)} (${course})".toString() : AssistantLinks.name(record)
            }
            return record == null ? null : AssistantLinks.name(record)
        }

        private Persistent record(String entity, Long id) {
            if (id == null || !(entity in AssistantLinks.ENTITIES) || !viewable(entity)) {
                return null
            }
            String key = "${entity}/${id}".toString()
            if (!found.containsKey(key)) {
                ObjEntity objEntity = context.entityResolver.getObjEntity(entity)
                found.put(key, objEntity == null ? null :
                        SelectById.query(objEntity.javaClass as Class<Persistent>, id).selectOne(context) as Persistent)
            }
            return found.get(key)
        }

        // the permission of viewing a record depends on its entity only
        private boolean viewable(String entity) {
            if (!viewable.containsKey(entity)) {
                String path = PermissionServiceFactory.ROOT_API + AssistantLinks.view(entity, AssistantLinks.ANY_ID).path
                viewable.put(entity, permissionService.hasAccess(path, HttpMethod.GET).successful)
            }
            return viewable.get(entity)
        }
    }

    /**
     * @return the mapped entity's name, matched ignoring case, or null
     */
    private String entityName(String entity) {
        if (!(entity ==~ /[A-Za-z]{1,64}/)) {
            return null
        }
        return cayenneService.newReadonlyContext.entityResolver.objEntities
                .find { ObjEntity it -> it.name.equalsIgnoreCase(entity) }?.name
    }

    /**
     * @return the words of a user's name to match, without LIKE wildcards
     */
    private static List<String> words(String text) {
        return text.replaceAll(/[%_\\]/, ' ').split(/\s+/).findAll { String it -> it }.toList()
    }

    private static LocalDate date(String text) {
        if (!text || !(text ==~ /\d{4}-\d{2}-\d{2}/)) {
            return null
        }
        try {
            return LocalDate.parse(text, DATE)
        } catch (DateTimeParseException ignored) {
            return null
        }
    }

    private static String text(Map<String, Object> input, String name) {
        Object value = input?.get(name)
        return value instanceof String || value instanceof Number ? StringUtils.trimToNull(value.toString()) : null
    }
}
