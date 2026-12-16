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

import groovy.transform.CompileStatic
import ish.common.types.AutomationStatus
import ish.common.types.EnrolmentStatus
import ish.common.types.EntityEvent
import ish.common.types.SystemEventType
import ish.common.types.TriggerType
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Enrolment
import ish.oncourse.server.cayenne.Script
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect

import java.time.Clock
import java.util.regex.Pattern

/**
 * What else happens when a change of a review card is confirmed, which the user can't undo: the automations it
 * triggers, the students they may message and the website listings it changes. It reads the automations enabled now,
 * with the trigger onCourse fires for the change, so the card lists only effects that will actually happen: an
 * automation that is disabled, or set off by another record, event or field, isn't listed.
 */
@CompileStatic
class AssistantSideEffects {

    /**
     * A message block of an automation, one of the blocks that send messages, e.g. {@code message { template ... }},
     * {@code email { ... }}, {@code smtp { ... }} or {@code sms(...)}
     */
    private static final Pattern MESSAGE = Pattern.compile(/\b(message|email|smtp|sms)\s*[({]/)

    private final Clock clock

    AssistantSideEffects(Clock clock) {
        this.clock = clock
    }

    /**
     * The enabled automations onCourse runs when records of the entity are saved with these fields changed, as its
     * commit listener picks them: triggered by an entity event of the entity on update, and by any field or one of
     * these.
     *
     * @param entity the entity name, e.g. CourseClass
     * @param attributes the fields the change saves, e.g. feeExGst
     * @return the automations, by name
     */
    static List<Script> onUpdate(ObjectContext context, String entity, Collection<String> attributes) {
        List<Script> scripts = ObjectSelect.query(Script)
                .where(Script.AUTOMATION_STATUS.eq(AutomationStatus.ENABLED))
                .and(Script.TRIGGER_TYPE.eq(TriggerType.ENTITY_EVENT))
                .and(Script.ENTITY_CLASS.eq(entity))
                .and(Script.ENTITY_EVENT_TYPE.in(EntityEvent.UPDATE, EntityEvent.CREATE_OR_UPDATE))
                .select(context)
        return byName(scripts.findAll { Script it -> it.entityAttribute == null || attributes.contains(it.entityAttribute) })
    }

    /**
     * The enabled automations onCourse runs on an onCourse event, e.g. "Class cancelled".
     *
     * @return the automations, by name
     */
    static List<Script> onEvent(ObjectContext context, SystemEventType event) {
        return byName(ObjectSelect.query(Script)
                .where(Script.AUTOMATION_STATUS.eq(AutomationStatus.ENABLED))
                .and(Script.TRIGGER_TYPE.eq(TriggerType.ONCOURSE_EVENT))
                .and(Script.SYSTEM_EVENT_TYPE.eq(event))
                .select(context))
    }

    /**
     * A heuristic: it looks for a message block in the automation's text, without running or parsing it, so a block
     * built another way isn't seen, and one that never runs, e.g. behind a condition, still counts.
     *
     * @return true if the automation has a block that sends an email or SMS, e.g. {@code message { ... }}
     */
    static boolean sendsMessages(Script script) {
        return script.script != null && MESSAGE.matcher(script.script).find()
    }

    /**
     * @return how many students are enrolled in the classes, each counted once: those an automation of the classes
     * messages at most
     */
    static int students(ObjectContext context, Collection<CourseClass> classes) {
        if (classes.empty) {
            return 0
        }
        List<Enrolment> enrolments = ObjectSelect.query(Enrolment)
                .where(Enrolment.COURSE_CLASS.in(classes))
                .and(Enrolment.STATUS.in(EnrolmentStatus.STATUSES_LEGIT))
                .select(context)
        return (enrolments.collect { Enrolment it -> it.student.id } as Set).size()
    }

    /**
     * The classes the website lists now: shown on the web with their course, not cancelled and not finished.
     */
    List<CourseClass> onWebsite(Collection<CourseClass> classes) {
        return classes.findAll { CourseClass it -> listed(it) }.toList()
    }

    /**
     * The rule agreed for the assistant, as onCourse has no single rule elsewhere for what the website lists: a class
     * counts as listed when it and its course are shown on the web, it isn't cancelled and hasn't finished. The side
     * effects, what Undo can't reverse and Confirm's check of the side effects all use it.
     *
     * @return true if the website lists the class now
     */
    boolean listed(CourseClass courseClass) {
        return Boolean.TRUE == courseClass.isShownOnWeb && Boolean.TRUE == courseClass.course?.isShownOnWeb &&
                Boolean.TRUE != courseClass.isCancelled &&
                (courseClass.endDateTime == null || courseClass.endDateTime.time >= clock.millis())
    }

    /**
     * What each automation does when it runs for the records, one line each.
     *
     * @param scripts the automations that run
     * @param when when they run, e.g. "when a class is saved"
     * @param students students enrolled in the classes, whom an automation that sends messages may message
     * @param named true if the user may view automations: otherwise their names aren't shown, and the same lines are
     * listed once
     */
    static List<String> automations(List<Script> scripts, String when, int students, boolean named) {
        return automationEffects(scripts, when, students, named).collect { AssistantChangeSet.SideEffect it -> it.text }
    }

    /**
     * What each automation does when it runs for the records, one line each as {@link #automations}, with its kind:
     * message for an automation that sends messages, other for the rest.
     */
    static List<AssistantChangeSet.SideEffect> automationEffects(List<Script> scripts, String when, int students, boolean named) {
        return scripts.collect { Script script ->
            String automation = named ? "Automation \"${script.name}\"" : 'An automation'
            if (sendsMessages(script) && students > 0) {
                return message("${automation} runs ${when} and sends messages: it may notify up to ${students} enrolled ${students == 1 ? 'student' : 'students'}.".toString())
            }
            if (sendsMessages(script)) {
                return message("${automation} runs ${when} and sends messages.".toString())
            }
            return new AssistantChangeSet.SideEffect("${automation} runs ${when}.".toString(), AssistantChangeSet.SideEffectType.OTHER)
        }.unique()
    }

    private static AssistantChangeSet.SideEffect message(String text) {
        return new AssistantChangeSet.SideEffect(text, AssistantChangeSet.SideEffectType.MESSAGE)
    }

    private static List<Script> byName(List<Script> scripts) {
        return scripts.sort(false) { Script a, Script b -> a.name <=> b.name ?: a.id <=> b.id }
    }
}
