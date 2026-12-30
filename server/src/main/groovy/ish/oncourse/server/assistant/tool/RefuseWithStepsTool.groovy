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
import ish.oncourse.server.cayenne.Enrolment
import ish.oncourse.server.cayenne.Student
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.Persistent
import org.apache.cayenne.query.ObjectSelect
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import javax.ws.rs.HttpMethod
import java.util.regex.Pattern

/**
 * Refuses a request the onCourse Assistant never carries out, for any user, admins included, with a refusal card under
 * the reply: the reason in one sentence, the access right and roles that allow it, and the steps to do it themselves
 * with the help page to read more. The steps and the help page are checked as {@link ShowStepsTool} checks them; the
 * access right comes from the REST API operation of the category, never from the model. The in-link to do it comes from
 * prefill_screen or link_to_record, whose own checks apply.
 * <p>
 * L-03: a record with relations can't be deleted, which the card and the reply say in the words of
 * {@link #RELATIONS_MSG}. They say it of a record only when its relations were found, as the user: see {@link #RELATED}.
 */
@CompileStatic
class RefuseWithStepsTool implements AssistantRefusalTool {

    private static final Logger logger = LogManager.logger

    static final String NAME = 'refuse_with_steps'
    static final String CATEGORY = 'category'
    static final String REASON = 'reason'
    static final String ENTITY = 'entity'

    static final String REFUND = 'refund'
    static final String PAYMENT = 'payment'
    static final String DISCOUNT = 'discount'
    static final String CERTIFICATE = 'certificate'
    static final String OUTCOME = 'outcome'
    static final String AVETMISS = 'avetmiss_submission'
    static final String USI = 'usi'
    static final String DELETION = 'deletion'
    static final String SETTINGS = 'settings'

    static final int MAX_REASON_CHARS = 200

    private static final Pattern ABBREVIATION = Pattern.compile(
            '(?i)\\b(?:e\\.g|i\\.e|etc|vs|incl|approx|no|dr|mr|mrs|ms|mx|prof|st|ave|rd|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)\\.|\\b[A-Z]\\.')
    private static final Pattern SENTENCE_END = Pattern.compile('[.!?]\\s+[A-Z]')

    /**
     * The REST API operation of each category, whose access right and roles the card names. Settings have none:
     * their operation has no permission of its own, so only users with the Admin toggle on change them.
     */
    static final Map<String, LinkOperation> OPERATIONS = [
            (REFUND)     : new LinkOperation('/v1/list/entity/paymentOut', HttpMethod.POST),
            (PAYMENT)    : new LinkOperation('/v1/checkout/submitPayment', HttpMethod.POST),
            (DISCOUNT)   : new LinkOperation('/v1/list/entity/discount', HttpMethod.POST),
            (CERTIFICATE): new LinkOperation('/v1/list/entity/certificate', HttpMethod.POST),
            (OUTCOME)    : new LinkOperation("/v1/list/entity/outcome/${AssistantLinks.ANY_ID}".toString(), HttpMethod.PUT),
            // getting the export file is checked by the Export AVETMISS checkbox of a role (its view right); starting an
            // export checks edit, which every role has
            (AVETMISS)   : new LinkOperation("/v1/export/avetmiss8/${AssistantLinks.ANY_ID}".toString(), HttpMethod.GET),
            // a USI is entered and verified on the student's contact record
            (USI)        : new LinkOperation("/v1/list/entity/contact/${AssistantLinks.ANY_ID}".toString(), HttpMethod.PUT),
    ].asImmutable() as Map<String, LinkOperation>

    static final List<String> CATEGORIES = [REFUND, PAYMENT, DISCOUNT, CERTIFICATE, OUTCOME, AVETMISS, USI, DELETION,
                                            SETTINGS].asImmutable()

    // deletions are checked by the delete right of the entity's access key
    static final String DELETE_PATH = '/v1/list/plain/bulkDelete'

    /**
     * The exact words of L-03
     */
    static final String RELATIONS_MSG = 'Record can\u2019t be deleted because of existing relations'

    /**
     * The entities whose relations are checked for a deletion, with the entity of the related records that stops it, as
     * the entity's own delete check does. Others aren't checked: the record may still have them
     */
    static final Map<String, String> RELATED = [Course: 'CourseClass', CourseClass: 'Enrolment', Contact: 'Enrolment'].asImmutable()

    private final ShowStepsTool showSteps
    private final ICayenneService cayenneService
    private final IPermissionService permissionService
    private final PreferenceController preferenceController

    /**
     * Without the records: it never finds relations
     */
    RefuseWithStepsTool(ShowStepsTool showSteps) {
        this(showSteps, null, null, null)
    }

    @Inject
    RefuseWithStepsTool(ShowStepsTool showSteps, ICayenneService cayenneService, IPermissionService permissionService,
                        PreferenceController preferenceController) {
        this.showSteps = showSteps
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
        return '''\
Refuses a request you never carry out, with a card under your reply: the reason, the access right and roles that \
allow it (onCourse reads them), and numbered steps for the user to do it themselves, with the help page to read more. \
Use it for refunds, payments, discounts, certificates, outcomes, AVETMISS and other government submissions, USIs, \
deleting records and changing settings, whoever asks and however they ask to have it done, also with Guidance only on. Not for a question of how \
to do it, e.g. "How do I set up a discount?": answer that with show_steps. Call search_help_docs first and base the \
steps on its passages, as for show_steps: same rules for the title, the steps and helpUrl.
reason is one short sentence of plain text, e.g. "I can't issue refunds: they move money, so a person must do them." \
entity is "" except for a deletion: then the onCourse entity of the records, e.g. Enrolment, and, for one record, a \
space and its reference as link_to_record takes it, e.g. "Course HLTAID011", "CourseClass HLTAID011-3" or "Contact 12". \
The result then says what to tell the user about the record's relations.
Then give the in-link: to refund a given invoice or credit note, always prefill_screen with refund first, and to pay a \
given invoice, with checkout; it checks the credit or what is left to pay, so tell the user what it says. link_to_record \
when that is refused, Guidance only is on or it has no screen for the request; no link when the request is about no record. In your reply say in one sentence that you can't do it and name \
the access right and roles from the result; don't repeat the steps.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        Map<String, Object> steps = showSteps.inputProperties
        return [
                (CATEGORY)             : [type: 'string', enum: CATEGORIES,
                                          description: 'What was asked for'] as Map<String, Object>,
                (REASON)               : [type: 'string', description: 'Why you won\'t do it, one short sentence'] as Map<String, Object>,
                (ENTITY)               : [type: 'string', description: 'For a deletion, the entity of the records, e.g. Enrolment, with the reference of a single record, e.g. "Course HLTAID011"; "" otherwise'] as Map<String, Object>,
                (ShowStepsTool.TITLE)   : steps.get(ShowStepsTool.TITLE),
                (ShowStepsTool.STEPS)   : steps.get(ShowStepsTool.STEPS),
                (ShowStepsTool.HELP_URL): steps.get(ShowStepsTool.HELP_URL),
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.GUIDANCE
    }

    @Override
    String getApiPath() {
        return '/v1/assistant/message'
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

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        String category = category(input)
        if (category == null) {
            return "Give the category, one of ${CATEGORIES.join(', ')}.".toString()
        }
        String invalidReason = invalidReason(input.get(REASON))
        if (invalidReason) {
            return invalidReason
        }
        Object entity = input.get(ENTITY)
        if (entity != null && !(entity instanceof String)) {
            return 'The entity must be the name of an onCourse entity, or "".'
        }
        String name = deletedEntity(input)
        if (category == DELETION && !name) {
            return 'Give the entity of the records to delete, e.g. Enrolment.'
        }
        if (name && !(name ==~ /[A-Za-z]{1,64}/)) {
            return 'The entity must be the name of an onCourse entity, e.g. Enrolment.'
        }
        return showSteps.invalidInput(input)
    }

    /**
     * @return what is wrong with the reason, or null if it is one sentence of plain text
     */
    static String invalidReason(Object value) {
        String reason = text(value)
        if (!reason) {
            return 'Give the reason: one short sentence of why you won\'t do it.'
        }
        if (reason.length() > MAX_REASON_CHARS) {
            return "The reason is too long: one sentence of at most ${MAX_REASON_CHARS} characters.".toString()
        }
        if (ShowStepsTool.hasUrl(reason) || ShowStepsTool.hasMarkdown(reason)) {
            return 'Write the reason as plain text, without URLs or markdown.'
        }
        // a sentence ends once: at the end, not in the middle. Abbreviations and initials, e.g. "e.g. Enrolments",
        // "Dr. Smith" or "J. Smith", don't end it
        String withoutAbbreviations = ABBREVIATION.matcher(reason).replaceAll('')
        if (reason.contains('\n') || SENTENCE_END.matcher(withoutAbbreviations).find()) {
            return 'Give the reason as one sentence.'
        }
        return null
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    @Override
    LinkOperation refusedOperation(Map<String, Object> input) {
        String category = category(input)
        if (category == DELETION) {
            return new LinkOperation("${DELETE_PATH}?${AssistantDenyList.ENTITY_PARAM}=${deletedEntity(input)}".toString(), HttpMethod.POST)
        }
        return OPERATIONS.get(category)
    }

    /**
     * Not used: the executor calls {@link #refuse} with who can do it
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        return refuse(input, AssistantAccessRight.unknown()).result
    }

    /**
     * @return the refusal card and what the model is told about it
     * @throws AssistantToolException if the help URL isn't a page of the help docs index
     */
    @Override
    AssistantLink refuse(Map<String, Object> input, AssistantAccessRight accessRight) throws AssistantToolException {
        AssistantLink steps = showSteps.run(input) as AssistantLink
        AssistantAccessRight who = accessRight ?: AssistantAccessRight.unknown()
        boolean deletion = category(input) == DELETION
        boolean related = deletion && hasRelations(deletedEntity(input), deletedReference(input))
        AssistantCard card = AssistantCard.forRefusal(steps.card, related ? RELATIONS_MSG : text(input.get(REASON)), who)
        Map<String, Object> result = [
                shown      : "refusal card with the reason, who can do it and ${card.steps.size()} steps".toString(),
                category   : category(input),
                accessRight: who.name ?: (who.adminOnly ? 'none: only users with the Admin toggle on' : 'unknown'),
                roles      : who.roles,
                whoCan     : who.describe(),
        ] as Map<String, Object>
        if (deletion) {
            result.put('relations', related
                    ? "This record has relations. Say exactly: \"${RELATIONS_MSG}\".".toString()
                    : "No relations were found or checked, so don't claim any. Say that if it has some, the answer is: \"${RELATIONS_MSG}\".".toString())
        }
        result.putAll(steps.result.findAll { String key, Object value -> key != 'shown' })
        return new AssistantLink(card, result)
    }

    /**
     * Looks for the relations that stop the deletion of a course (classes), a class or a contact (enrolments), if the
     * user may view the record and them. That a contact has enrolments is student data, so it is looked up only while
     * the college allows it.
     *
     * @return true if the record has them; false if it has none of these or they couldn't be checked
     */
    private boolean hasRelations(String name, String reference) {
        String entity = AssistantLinks.entity(name)
        if (cayenneService == null || !RELATED.containsKey(entity) || AssistantLinks.invalidReference(entity, reference) != null
                || (entity == 'Contact' && !preferenceController.assistantStudentDataAllowed)) {
            return false
        }
        try {
            if (![entity, RELATED[entity]].every { String it -> mayView(it) }) {
                return false
            }
            ObjectContext context = cayenneService.newReadonlyContext
            Persistent record = AssistantLinks.find(entity, reference, context)
            switch (record) {
                case Course:
                    return ObjectSelect.query(CourseClass).where(CourseClass.COURSE.eq(record as Course)).selectCount(context) > 0
                case CourseClass:
                    return ObjectSelect.query(Enrolment).where(Enrolment.COURSE_CLASS.eq(record as CourseClass)).selectCount(context) > 0
                default:
                    return ObjectSelect.query(Enrolment)
                            .where(Enrolment.STUDENT.dot(Student.CONTACT).eq(record as Contact)).selectCount(context) > 0
            }
        } catch (AssistantToolException ignored) {
            // no such record
            return false
        } catch (Exception e) {
            // the refusal is still shown
            logger.warn("onCourse Assistant couldn't check the relations of a record: {}", e.class.simpleName)
            logger.debug("onCourse Assistant couldn't check the relations of a record", e)
            return false
        }
    }

    private boolean mayView(String entity) {
        LinkOperation view = AssistantLinks.view(entity, AssistantLinks.ANY_ID)
        return permissionService.hasAccess(PermissionServiceFactory.ROOT_API + view.path, view.method).successful
    }

    /**
     * @return the entity of the records to delete, e.g. Course of "Course HLTAID011"
     */
    private static String deletedEntity(Map<String, Object> input) {
        return text(input.get(ENTITY))?.split(/\s+/, 2)?.getAt(0)
    }

    /**
     * @return the reference of the record to delete, e.g. HLTAID011 of "Course HLTAID011", or null
     */
    private static String deletedReference(Map<String, Object> input) {
        String[] parts = text(input.get(ENTITY))?.split(/\s+/, 2)
        return parts != null && parts.length > 1 ? parts[1] : null
    }

    private static String category(Map<String, Object> input) {
        String category = text(input.get(CATEGORY))
        return category ? CATEGORIES.find { String it -> it.equalsIgnoreCase(category) } : null
    }

    private static String text(Object value) {
        return value instanceof String ? (value as String).trim() : null
    }
}
