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
import ish.common.types.OutcomeStatus
import ish.math.Money
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Enrolment
import ish.oncourse.server.cayenne.Invoice
import ish.oncourse.server.cayenne.InvoiceLine
import ish.oncourse.server.cayenne.Outcome
import ish.oncourse.server.cayenne.Student
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.PrefetchTreeNode
import org.apache.cayenne.query.SelectById
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import java.math.RoundingMode
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Looks up a student for questions such as "Show me Jane Smith's enrolments": their enrolments, whether each is paid and
 * its results, as a table card under the reply, with the source and the time it is as of. When a name matches several
 * students it shows them as choices with their birth year and suburb, and the user picks one; a choice sends the
 * contact id with the user's next message, as the tool calls of a message aren't kept in the conversation. A contact id
 * also comes from the page the user is on, for "this student".
 * <p>
 * It reads contacts, so it needs the Contact view permission, and viewing enrolments: the same check as the Contact
 * list and record operations, which have no record-level or site restrictions (GET /list and GET
 * /list/entity/contact/{id} apply only the user's own search, and a role's access keys are per entity). Students'
 * data goes to the model only when the college allows it. Whether an enrolment is paid needs the Invoice view permission, and its results the
 * Outcome view permission: without them the column is left out. Results are read-only outcome statuses: the deny-list
 * keeps the assistant from changing outcomes and issuing certificates, and no other tool reads outcomes.
 * <p>
 * One student's data is never shown with another's: the table has only the enrolments of the one student, and an
 * invoice of another contact, e.g. an employer who pays, shows only that someone else was invoiced.
 */
@CompileStatic
class StudentLookupTool implements AssistantViewingTool {

    static final String NAME = 'look_up_student'
    static final String STUDENT_NAME = 'name'
    static final String CONTACT_ID = 'contactId'

    static final int MAX_NAME_LENGTH = 100
    static final int MAX_MATCHES = 10
    static final int MAX_ENROLMENTS = 20

    static final String COLUMN_CLASS = 'Class'
    static final String COLUMN_DATE = 'Date'
    static final String COLUMN_STATUS = 'Status'
    static final String COLUMN_PAID = 'Paid'
    static final String COLUMN_RESULT = 'Result'

    static final String PAID = 'Paid'
    static final String NO_INVOICE = 'No invoice'
    static final String OTHER_PAYER = 'Invoiced to another contact'

    static final String NOT_A_STUDENT = 'This contact isn\'t a student. Ask the user which student they mean.'

    static final String INVOICE_VIEW_PATH = PermissionServiceFactory.ROOT_API + AssistantToolExecutor.LIST_COUNT_PATH + '?entity=Invoice'
    static final String OUTCOME_VIEW_PATH = PermissionServiceFactory.ROOT_API + AssistantToolExecutor.LIST_COUNT_PATH + '?entity=Outcome'

    // e.g. 20 Dec 2026: English month names, as en-AU writes Sept and Dec. with a full stop
    // an enrolment's invoices and every line of them, and its outcomes
    private static final String PAID_PREFETCH = 'invoiceLines.invoice.invoiceLines'
    private static final String RESULT_PREFETCH = 'outcomes'

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern('d MMM yyyy', Locale.ENGLISH)

    private final ICayenneService cayenneService
    private final IPermissionService permissionService

    @Inject
    StudentLookupTool(ICayenneService cayenneService, IPermissionService permissionService) {
        this.cayenneService = cayenneService
        this.permissionService = permissionService
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Looks up a student, as the current user, for questions such as "Show me Jane Smith's enrolments". Read-only. Give \
either the student's name, or the contactId of a student: the contact of the page the user is on, for "this \
student", or the one the user chose from the matches.
When several students match the name, they are shown to the user as choices with their birth year and suburb: ask in \
one short sentence which one they mean, and don't pick one yourself. The user's choice comes as their next message \
with the contact id, e.g. "Jane Smith · b. 1992 · Parramatta (contact 12)": call again with that contactId.
For one student, their enrolments are shown as a table card under your reply, with whether each is paid and its \
results. Don't repeat the table: sum it up in a sentence or two, e.g. what is still owing, and give the source and \
asOf time from the result. A row that is part of an invoice gives what is owing on the whole invoice: count each \
invoice once. Link the student with link_to_record, entity Contact and their contactId.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (STUDENT_NAME): [type: 'string', description: 'The student\'s name or part of it, e.g. Jane Smith, or an empty string when giving contactId'] as Map<String, Object>,
                (CONTACT_ID)  : [type: 'string', description: 'Id of the student\'s contact, e.g. 12, or an empty string when giving the name'] as Map<String, Object>,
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
     * Students' names, enrolments and payments are personal data.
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
        Object name = input.get(STUDENT_NAME)
        if (name != null && !(name instanceof String)) {
            return 'Give the student\'s name, or an empty string.'
        }
        if (name != null && (name as String).length() > MAX_NAME_LENGTH) {
            return 'The student\'s name is too long.'
        }
        Object idValue = input.get(CONTACT_ID)
        if (idValue != null && !(idValue instanceof String || idValue instanceof Number)) {
            return 'Give the contactId as a number, or an empty string.'
        }
        String id = contactId(input)
        if (id != null && !(id ==~ /\d{1,18}/)) {
            return 'Give the contactId as a number, e.g. 12, or an empty string.'
        }
        if (id == null && words(name as String).empty) {
            return 'Give the student\'s name, or the contactId of the student on the page or chosen from the matches.'
        }
        return null
    }

    /**
     * Viewing students: the Contact view permission.
     */
    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): 'Contact']
    }

    @Override
    List<String> viewedEntities(Map<String, Object> input) {
        return ['Contact', 'Enrolment']
    }

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        ObjectContext context = cayenneService.newReadonlyContext
        String id = contactId(input)
        if (id != null) {
            Contact contact = SelectById.query(Contact, Long.valueOf(id)).selectOne(context)
            if (contact == null) {
                throw new AssistantToolException('There is no contact with this id.')
            }
            // the same students as a name finds: nothing of a tutor or a company that isn't one
            if (!isStudent(contact)) {
                throw new AssistantToolException(NOT_A_STUDENT)
            }
            return summary(contact, context)
        }

        List<Contact> matches = ObjectSelect.query(Contact)
                .where(nameMatches(words(input.get(STUDENT_NAME) as String)))
                .and(Contact.IS_STUDENT.isTrue())
                .orderBy(Contact.LAST_NAME.ascInsensitive(), Contact.FIRST_NAME.ascInsensitive(), Contact.BIRTH_DATE.asc())
                .limit(MAX_MATCHES + 1)
                .select(context)
        if (matches.empty) {
            return [matchCount: 0,
                    note      : 'No student matches the name. Ask the user to check the spelling.'] as Map<String, Object>
        }
        if (matches.size() == 1) {
            return summary(matches[0], context)
        }
        return choices(matches.take(MAX_MATCHES), matches.size() > MAX_MATCHES)
    }

    /**
     * The students a name matches, as choices for the user and as a list for the model to ask which one.
     */
    private static AssistantLink choices(List<Contact> matches, boolean truncated) {
        List<AssistantCard.Choice> choices = matches.collect { Contact it ->
            String label = label(it)
            new AssistantCard.Choice(label, "${label} (contact ${it.id})".toString())
        }
        Map<String, Object> result = [
                matchCount: truncated ? "more than ${MAX_MATCHES}".toString() : matches.size(),
                matches   : matches.collect { Contact it ->
                    [contactId: it.id, name: it.fullName, birthYear: it.birthDate?.year, suburb: it.suburb] as Map<String, Object>
                },
                shown     : 'The matches are shown to the user as choices under your reply. Ask which one they mean; don\'t list them.',
        ] as Map<String, Object>
        if (truncated) {
            result.truncated = "Only the first ${MAX_MATCHES} matches are shown: if none is the one, ask the user for more of the name.".toString()
        }
        return new AssistantLink(AssistantCard.forChoices('Which student?', choices), result)
    }

    /**
     * The student's enrolments, newest first, as a table card and for the model.
     */
    private AssistantLink summary(Contact contact, ObjectContext context) {
        boolean paidShown = permissionService.hasAccess(INVOICE_VIEW_PATH, HttpMethod.GET).successful
        boolean resultsShown = permissionService.hasAccess(OUTCOME_VIEW_PATH, HttpMethod.GET).successful
        ZoneId zone = TimeZone.getDefault().toZoneId()
        String asOf = ZonedDateTime.now(zone).truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

        Student student = contact.student
        List<Enrolment> enrolments = student == null ? Collections.<Enrolment>emptyList() : ObjectSelect.query(Enrolment)
                .where(Enrolment.STUDENT.eq(student))
                .orderBy(Enrolment.CREATED_ON.desc())
                .prefetch(Enrolment.COURSE_CLASS.joint())
                // what the Paid and Result columns read, in a few queries rather than a few per enrolment
                .prefetch(PAID_PREFETCH, PrefetchTreeNode.DISJOINT_PREFETCH_SEMANTICS)
                .prefetch(RESULT_PREFETCH, PrefetchTreeNode.DISJOINT_PREFETCH_SEMANTICS)
                .limit(MAX_ENROLMENTS + 1)
                .select(context)

        List<String> columns = [COLUMN_CLASS, COLUMN_DATE, COLUMN_STATUS]
        if (paidShown) {
            columns.add(COLUMN_PAID)
        }
        if (resultsShown) {
            columns.add(COLUMN_RESULT)
        }
        List<Map<String, Object>> rows = enrolments.take(MAX_ENROLMENTS).collect { Enrolment enrolment ->
            Map<String, Object> row = [
                    (COLUMN_CLASS) : className(enrolment.courseClass),
                    (COLUMN_DATE)  : startDate(enrolment.courseClass, zone),
                    (COLUMN_STATUS): enrolment.status?.displayName ?: '',
            ] as Map<String, Object>
            if (paidShown) {
                row.put(COLUMN_PAID, paid(enrolment, contact))
            }
            if (resultsShown) {
                row.put(COLUMN_RESULT, result(enrolment))
            }
            row
        }

        String name = contact.fullName
        Integer birthYear = contact.birthDate?.year
        String source = "${name} contact record".toString()
        AssistantCard card = AssistantCard.forTable(birthYear ? "${name} · ${birthYear}".toString() : name, columns,
                rows.collect { Map<String, Object> row -> columns.collect { String column -> row.get(column) as String } },
                source, asOf)

        Map<String, Object> result = [
                contactId : contact.id,
                name      : name,
                birthYear : birthYear,
                suburb    : contact.suburb,
                enrolments: rows,
                shown     : "table card with ${rows.size()} enrolments".toString(),
                source    : source,
                asOf      : asOf,
        ] as Map<String, Object>
        if (enrolments.empty) {
            result.note = 'The student has no enrolments.'
        }
        if (enrolments.size() > MAX_ENROLMENTS) {
            result.truncated = "Only the latest ${MAX_ENROLMENTS} enrolments are shown: the contact record has the rest.".toString()
        }
        List<String> withheld = []
        if (!paidShown) {
            withheld.add('whether enrolments are paid: the user\'s role doesn\'t allow viewing invoices')
        }
        if (!resultsShown) {
            withheld.add('results: the user\'s role doesn\'t allow viewing outcomes')
        }
        if (withheld) {
            result.withheld = withheld
        }
        return new AssistantLink(card, result)
    }

    static String className(CourseClass courseClass) {
        if (courseClass == null) {
            return ''
        }
        String course = courseClass.course?.name
        return course ? "${course} (${courseClass.uniqueCode})".toString() : courseClass.uniqueCode
    }

    private static String startDate(CourseClass courseClass, ZoneId zone) {
        Date start = courseClass?.startDateTime
        return start == null ? '' : start.toInstant().atZone(zone).format(DATE)
    }

    /**
     * Whether the enrolment is paid, from the student's own invoices for it. An invoice of this enrolment alone tells
     * what is owing for it; an invoice that also covers other lines, e.g. two enrolments, tells its number and what is
     * owing on the whole invoice, so the rows aren't added up as if each owed it. An invoice of another contact, e.g. an
     * employer who pays, isn't the student's data: it only shows that someone else was invoiced.
     */
    static String paid(Enrolment enrolment, Contact contact) {
        List<Invoice> invoices = enrolment.invoiceLines.collect { InvoiceLine it -> it.invoice }
                .findAll { Invoice it -> it != null }
                .unique { Invoice it -> it.objectId }
        if (invoices.empty) {
            return NO_INVOICE
        }
        List<Invoice> own = invoices.findAll { Invoice it -> it.contact?.objectId == contact.objectId }
        if (own.empty) {
            return OTHER_PAYER
        }
        List<Invoice> alone = own.findAll { Invoice it -> onlyFor(it, enrolment) }
        List<String> parts = []
        if (alone) {
            Money owing = Money.ZERO
            for (Invoice invoice : alone) {
                owing = owing.add(invoice.amountOwing ?: Money.ZERO)
            }
            parts.add(owing.isGreaterThan(Money.ZERO) ? "\$${amount(owing)} owing".toString()
                    : owing.isLessThan(Money.ZERO) ? "\$${amount(owing.negate())} credit".toString() : PAID)
        }
        for (Invoice invoice : own.findAll { Invoice it -> !onlyFor(it, enrolment) }) {
            Money owing = invoice.amountOwing ?: Money.ZERO
            String state = owing.isGreaterThan(Money.ZERO) ? "\$${amount(owing)} owing on the invoice".toString()
                    : owing.isLessThan(Money.ZERO) ? "\$${amount(owing.negate())} credit on the invoice".toString() : 'paid'
            parts.add("Part of invoice ${invoice.invoiceNumber}, ${state}".toString())
        }
        return parts.join('; ')
    }

    /**
     * @return true if every line of the invoice is for the enrolment
     */
    private static boolean onlyFor(Invoice invoice, Enrolment enrolment) {
        return invoice.invoiceLines.every { InvoiceLine it -> it.enrolment?.objectId == enrolment.objectId }
    }

    private static String amount(Money money) {
        return money.toBigDecimal().setScale(2, RoundingMode.HALF_UP).toPlainString()
    }

    /**
     * The enrolment's results: the outcome status when all its outcomes have the same one, how many are achieved when
     * they differ, or empty while none is set.
     */
    static String result(Enrolment enrolment) {
        List<OutcomeStatus> statuses = enrolment.outcomes.collect { Outcome it -> it.status }
        List<OutcomeStatus> set = statuses.findAll { OutcomeStatus it -> it != null && it != OutcomeStatus.STATUS_NOT_SET }
        if (set.empty) {
            return ''
        }
        if (set.size() == statuses.size() && set.unique(false).size() == 1) {
            // without the AVETMISS code, e.g. "Competency achieved/pass" for "Competency achieved/pass (20)"
            return set[0].displayName.replaceFirst(/\s*\([^)]*\)$/, '')
        }
        int achieved = set.count { OutcomeStatus it -> it in OutcomeStatus.STATUSES_VALID_FOR_CERTIFICATE } as int
        return "${achieved} of ${statuses.size()} achieved".toString()
    }

    /**
     * @return what tells the student apart from others of the same name, e.g. "Jane Smith · b. 1992 · Parramatta"
     */
    static String label(Contact contact) {
        List<String> parts = [contact.fullName]
        if (contact.birthDate != null) {
            parts.add("b. ${contact.birthDate.year}".toString())
        }
        if (StringUtils.isNotBlank(contact.suburb)) {
            parts.add(contact.suburb.trim())
        }
        return parts.join(' · ')
    }

    private static boolean isStudent(Contact contact) {
        return Boolean.TRUE == contact.isStudent && contact.student != null
    }

    private static Expression nameMatches(List<String> words) {
        Expression where = null
        for (String word : words) {
            String like = "%${word}%".toString()
            Expression matches = Contact.FIRST_NAME.likeIgnoreCase(like).orExp(Contact.LAST_NAME.likeIgnoreCase(like))
            where = where == null ? matches : where.andExp(matches)
        }
        return where
    }

    private static String contactId(Map<String, Object> input) {
        Object value = input.get(CONTACT_ID)
        return value instanceof String || value instanceof Number ? StringUtils.trimToNull(value.toString()) : null
    }

    private static List<String> words(String text) {
        return text == null ? Collections.<String>emptyList() : text.replaceAll(/[%_\\]/, ' ').split(/\s+/).findAll { String it -> it }.toList()
    }
}
