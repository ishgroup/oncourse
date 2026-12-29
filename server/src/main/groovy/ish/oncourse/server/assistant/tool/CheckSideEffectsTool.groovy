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
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.common.types.EnrolmentStatus
import ish.common.types.SystemEventType
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Enrolment
import ish.oncourse.server.cayenne.InvoiceLine
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import org.apache.cayenne.ObjectContext
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import java.time.Clock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * What else happens when the user does an action themselves in onCourse (G-07), e.g. "Cancelling will notify all 12
 * enrolled students", worked out from the records as the user may view them now, never from the AI model's words. It
 * shows them on a side effects card under the reply, and gives the model the same lines, to state only those. It reads
 * and changes nothing else.
 * <p>
 * The actions are a closed list, each worked out as onCourse does it:
 * <ul>
 * <li>cancel_class: what the Cancel class dialog does (CourseClassApiService.cancelClass, CancelClassHelper): it cancels
 * the class's successful enrolments that have invoice lines, with a credit note for each line, sent by email while its
 * "Send credit notes email" is ticked (the default); credits the invoice lines manually linked to the class while its
 * option is ticked (the default); runs the enabled automations of the "Class cancelled" event once, and of
 * "Enrolment cancelled" for each enrolment it cancels; and takes the class off the website.</li>
 * </ul>
 * Not strict ({@link AssistantNonStrictTool}): it checks its own input.
 */
@Singleton
@CompileStatic
class CheckSideEffectsTool implements AssistantViewingTool, AssistantNonStrictTool {

    static final String NAME = 'check_side_effects'
    static final String ACTION = 'action'
    static final String RECORD = 'record'

    static final String CANCEL_CLASS = 'cancel_class'
    static final List<String> ACTIONS = [CANCEL_CLASS].asImmutable()

    // the operation that views an automation: automations are named only to users allowed it
    static final String VIEW_AUTOMATION_PATH = '/v1/list/entity/script/0'

    static final String NO_MESSAGES = 'No enabled automation that sends messages runs when the class or its enrolments ' +
            "are cancelled: onCourse doesn't message the students about the cancellation itself."

    private final ICayenneService cayenneService
    private final IPermissionService permissionService
    private final Clock clock

    @Inject
    CheckSideEffectsTool(ICayenneService cayenneService, IPermissionService permissionService) {
        this(cayenneService, permissionService, Clock.systemDefaultZone())
    }

    CheckSideEffectsTool(ICayenneService cayenneService, IPermissionService permissionService, Clock clock) {
        this.cayenneService = cayenneService
        this.permissionService = permissionService
        this.clock = clock
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return """\
Works out what else happens when the user does an action themselves in onCourse, from the records as they are now: \
who gets notified, the enrolments and invoices affected and the website listing, e.g. how many students an \
automation may message when a class is cancelled. It shows them on a card under your reply. Call it before you warn \
of side effects of an action it covers, e.g. with show_steps for how to cancel a class, and state only the side \
effects it returns, with its numbers: never add or guess others. action is one of ${ACTIONS.join(', ')}; record is \
the class code, the course code and the class code joined by a dash, e.g. HLTAID011-3, or id: and the class id a \
page note gives, e.g. id:12. It changes nothing.""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (ACTION): [type: 'string', description: "The action, one of ${ACTIONS.join(', ')}".toString()] as Map<String, Object>,
                (RECORD): [type: 'string', description: 'The class, e.g. HLTAID011-3 or id:12'] as Map<String, Object>,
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
     * Counts only: no names, addresses or other personal data.
     */
    @Override
    boolean isReturnsStudentData() {
        return false
    }

    @Override
    boolean isPilotAllowed() {
        return true
    }

    /**
     * The class and the enrolments it counts.
     */
    @Override
    List<String> viewedEntities(Map<String, Object> input) {
        return ['CourseClass', 'Enrolment']
    }

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    /**
     * Not strict: anything but the two inputs, an action of the list and a class reference, is refused.
     */
    @Override
    String invalidInput(Map<String, Object> input) {
        if (input == null || !input.keySet().every { String it -> it in [ACTION, RECORD] }) {
            return "Give only ${ACTION} and ${RECORD}.".toString()
        }
        Object action = input.get(ACTION)
        if (!(action instanceof String) || !(StringUtils.trimToEmpty(action as String) in ACTIONS)) {
            return "Give an action of ${ACTIONS.join(', ')}. For any other action, don't state side effects you can't check.".toString()
        }
        return AssistantLinks.invalidReference('CourseClass', AssistantLinks.reference(input.get(RECORD)))
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): 'CourseClass']
    }

    /**
     * @return the side effects card and what the model is told about it
     * @throws AssistantToolException if the class doesn't exist or the action can't be done to it
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        ObjectContext context = cayenneService.newReadonlyContext
        CourseClass courseClass = AssistantLinks.find('CourseClass', AssistantLinks.reference(input.get(RECORD)), context) as CourseClass
        String label = "${courseClass.uniqueCode} ${courseClass.course.name}".toString()
        if (Boolean.TRUE == courseClass.isCancelled) {
            throw new AssistantToolException("${label} is cancelled already: cancelling it again isn't possible.".toString())
        }
        List<AssistantChangeSet.SideEffect> effects = cancelClass(context, courseClass)
        String asOf = ZonedDateTime.now(clock).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        AssistantCard card = AssistantCard.forSideEffects("If you cancel ${label}".toString(), 'CourseClass',
                AssistantLinks.id(courseClass), effects, asOf)
        return new AssistantLink(card, [
                shown      : "side effects card with ${effects.size()} side effects".toString(),
                sideEffects: effects.collect { AssistantChangeSet.SideEffect it -> it.text },
                asOf       : asOf,
                message    : 'These are all the side effects onCourse found: state only these, with their numbers.',
        ] as Map<String, Object>)
    }

    /**
     * What cancelling the class does, as CancelClassHelper does it.
     */
    List<AssistantChangeSet.SideEffect> cancelClass(ObjectContext context, CourseClass courseClass) {
        List<AssistantChangeSet.SideEffect> effects = []
        // onCourse refuses to cancel a class with an enrolment invoiced on more than one line
        Enrolment split = courseClass.successAndQueuedEnrolments.find { Enrolment it -> it.invoiceLines.size() > 1 }
        if (split != null) {
            effects.add(other('onCourse will refuse to cancel the class: one of its enrolments is invoiced on more than ' +
                    'one invoice line. Cancel that enrolment on its own first, then the class.'))
        }
        // the enrolments the dialog cancels, each with a credit note for its invoice lines
        List<Enrolment> cancelled = courseClass.enrolments.findAll { Enrolment it ->
            it.status == EnrolmentStatus.SUCCESS && !it.invoiceLines.empty
        }
        int students = (cancelled.collect { Enrolment it -> it.student.id } as Set).size()
        if (!cancelled.empty) {
            String text = "${count(cancelled.size(), 'enrolment')} ${cancelled.size() == 1 ? 'is' : 'are'} cancelled, " +
                    "each with a credit note to reverse its fee"
            if (mayView('Invoice')) {
                List<InvoiceLine> lines = cancelled.collectMany { Enrolment it -> it.invoiceLines }
                int invoices = (lines.collect { InvoiceLine it -> it.invoice.id } as Set).size()
                text += " (${count(lines.size(), 'invoice line')} on ${count(invoices, 'invoice')})"
            }
            effects.add(other("${text}.".toString()))
            effects.add(message("With \"Send credit notes email\" ticked (the default), the ${cancelled.size() == 1 ? 'credit note is' : "${cancelled.size()} credit notes are"} emailed to whoever was invoiced.".toString()))
        } else {
            effects.add(other('No enrolment is cancelled: the class has no successful enrolment with an invoice.'))
        }
        int manual = courseClass.invoiceLines.size()
        if (manual > 0) {
            effects.add(other("With \"Create credit notes to reverse invoices manually linked to the class\" ticked (the default), ${count(manual, 'invoice line')} manually linked to the class ${manual == 1 ? 'gets a credit note' : 'get credit notes'} too.".toString()))
        }

        boolean named = permissionService.hasAccess(PermissionServiceFactory.ROOT_API + VIEW_AUTOMATION_PATH, HttpMethod.GET).successful
        List<Script> onClass = AssistantSideEffects.onEvent(context, SystemEventType.CLASS_CANCELLED)
        List<Script> onEnrolment = cancelled.empty ? Collections.<Script>emptyList()
                : AssistantSideEffects.onEvent(context, SystemEventType.ENROLMENT_CANCELLED)
        // who an automation of the class event may message: the class's enrolled students
        effects.addAll(AssistantSideEffects.automationEffects(onClass, 'when the class is cancelled',
                AssistantSideEffects.students(context, [courseClass]), named))
        effects.addAll(AssistantSideEffects.automationEffects(onEnrolment,
                "for each of the ${count(cancelled.size(), 'enrolment')} cancelled".toString(), students, named))
        if (!(onClass + onEnrolment).any { Script it -> AssistantSideEffects.sendsMessages(it) }) {
            effects.add(other(NO_MESSAGES))
        }

        if (new AssistantSideEffects(clock).listed(courseClass)) {
            effects.add(new AssistantChangeSet.SideEffect('The website lists this class now: it comes off the website once cancelled.',
                    AssistantChangeSet.SideEffectType.WEBSITE))
        }
        return effects
    }

    private boolean mayView(String entity) {
        return permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/list/count?entity=' + entity, HttpMethod.GET).successful
    }

    private static String count(int n, String what) {
        return "${n} ${what}${n == 1 ? '' : 's'}".toString()
    }

    private static AssistantChangeSet.SideEffect other(String text) {
        return new AssistantChangeSet.SideEffect(text, AssistantChangeSet.SideEffectType.OTHER)
    }

    private static AssistantChangeSet.SideEffect message(String text) {
        return new AssistantChangeSet.SideEffect(text, AssistantChangeSet.SideEffectType.MESSAGE)
    }
}
