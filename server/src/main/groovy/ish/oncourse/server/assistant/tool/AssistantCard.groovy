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
import groovy.transform.EqualsAndHashCode

import java.time.LocalDate

/**
 * A card under a reply of the onCourse Assistant: a link that opens a record or a prefilled screen of onCourse.
 * onCourse builds it from a link tool's checked input, never from text of the AI model, and only for a screen or record
 * the user may open. It goes to the client only: the model gets a description without the record's data.
 * <p>
 * A steps card ({@link #forSteps}) is the exception: its title and steps are the model's text, shown as plain text, and
 * its help link is a page of the help docs index of the release, never a URL the model wrote. A refusal card
 * ({@link #forRefusal}) is a steps card with the reason the assistant won't do it, in the model's words, and the access
 * right and roles that can, read by onCourse. A draft card ({@link #forDraft}) is a message the model wrote for the user
 * to copy and send themselves: onCourse never sends it.
 * <p>
 * A table card ({@link #forTable}) and a choices card ({@link #forChoices}) are built by a read tool from records the
 * user may view, e.g. a student's enrolments, or the people a name matches to choose from. They hold personal data,
 * which only the user sees.
 * <p>
 * A filter card ({@link #forFilter}) shows an AQL search of a list that onCourse validated and counted, with the model's
 * explanation as plain text. The user may edit the search and apply it to the list; nothing is saved.
 * <p>
 * A conflicts card ({@link #forConflicts}) lists the timetable clashes of a date range that onCourse found, each with
 * links to its classes, which the user may view.
 * <p>
 * A side effects card ({@link #forSideEffects}) lists what else happens when the user does an action themselves, e.g.
 * cancels a class, worked out from the records as they are now (G-07).
 * <p>
 * A review card ({@link #forReview}) shows a change set a propose tool built from checked records, for the user to
 * confirm or cancel. Its status is the change set's current one. The same card is shown again under a later reply to
 * offer Undo ({@link #forUndo}), when the user asks to undo the latest change.
 * <p>
 * A schedule card ({@link #forSchedule}) shows the sessions of a new class that onCourse proposed and checked against
 * the timetable, with each change and its reason. Nothing of it is saved.
 */
@CompileStatic
@EqualsAndHashCode
final class AssistantCard {

    static final String LINK = 'link'

    static final String STEPS = 'steps'

    static final String TABLE = 'table'

    static final String CHOICES = 'choices'

    static final String FILTER = 'filter'

    static final String CONFLICTS = 'conflicts'

    static final String REFUSAL = 'refusal'

    static final String DRAFT = 'draft'

    static final String REVIEW = 'review'

    static final String SCHEDULE = 'schedule'

    static final String SIDE_EFFECTS = 'side_effects'

    final String type

    /**
     * What the link opens, e.g. "Open refund for Invoice 304". It may name the record, e.g. a contact, which the user may view
     */
    final String title

    /**
     * Route inside the app, with the prefill parameters, e.g. /paymentOut/new?invoiceId=12
     */
    final String route

    /**
     * The prefilled screen, e.g. refund, or null for a link to a record
     */
    final String screen

    /**
     * Entity of the record the link opens or the screen is prefilled from, e.g. Invoice
     */
    final String entity

    final Long entityId

    /**
     * Names of the fields the screen prefills, empty for a link to a record
     */
    final List<String> prefilledFields

    /**
     * For a link of an {@link AssistantPrefillTool}: the values the screen is prefilled with, by the name of its field,
     * e.g. name: "Fashion Design". They travel on the card, never in the route, so they stay out of browser history,
     * logs and referrers. Empty for other cards
     */
    final Map<String, String> prefillValues

    /**
     * Numbered steps of a steps card, in order, empty for a link
     */
    final List<String> steps

    /**
     * URL of the help page of a steps card to read more, or null
     */
    final String helpUrl

    /**
     * Title of that help page, e.g. "Cancelling a Class"
     */
    final String helpTitle

    /**
     * The onCourse release whose help docs a steps card was checked against, e.g. 124.2.2, or null for a link
     */
    final String helpRelease

    /**
     * For a steps card: false if no help docs are indexed for the release, so the steps weren't checked against them.
     * Null for a link
     */
    final Boolean docsAvailable

    /**
     * Why the assistant won't do it, one sentence of a refusal card
     */
    final String reason

    /**
     * The access right of a refusal card that allows doing it, as the user roles screen names it, e.g.
     * "Payment out: Create"; null when only users with the Admin toggle on can
     */
    final String accessRight

    /**
     * What a refusal card knows about who can do it, see {@link AssistantAccessRight#getStatus}; null for other cards
     */
    final String accessRightStatus

    /**
     * Names of the roles that have that access right, empty for other cards
     */
    final List<String> roles

    /**
     * Who a draft message is for, in words, e.g. "Students enrolled in HLTAID011-04"
     */
    final String recipients

    /**
     * Subject of a draft message, or null, e.g. for an SMS
     */
    final String subject

    /**
     * Text of a draft message
     */
    final String body

    /**
     * The change set of a review card, null for other cards
     */
    final AssistantChangeSet changeSet

    /**
     * For a review card: true if it shows an applied change set again to offer its Undo, under a reply other than the
     * one that proposed it; it proposes nothing, so dropping the reply's proposals leaves its change set as it is
     */
    final boolean undoOffer

    /**
     * Column headings of a table card, empty for other cards
     */
    final List<String> columns

    /**
     * Rows of a table card, each with a cell for every column (empty for no value), empty for other cards
     */
    final List<List<String>> rows

    /**
     * For a table card: the records its figures come from, e.g. "Jane Smith contact record"
     */
    final String source

    /**
     * For a table card: the time its figures are as of, e.g. 2026-11-18T10:42:00+11:00
     */
    final String asOf

    /**
     * Choices of a choices card, in order, empty for other cards
     */
    final List<Choice> choices

    /**
     * The validated AQL search of a filter card, null for other cards
     */
    final String search

    /**
     * Records the search of a filter card matched when it was validated, null for other cards
     */
    final Long count

    /**
     * What the search of a filter card finds, the model's plain text, null for other cards
     */
    final String explanation

    /**
     * For a filter card: true if it offers Save as filter, which asks the assistant to propose saving its search on a
     * review card: the server allows data changes and the user may save filters of the list. Null for other cards
     */
    final Boolean canSave

    /**
     * For a steps card: true if the assistant can do the steps for the user with its own tools, e.g. prefill the
     * screen, so the card offers "Do it for me". False for anything it can only explain, such as opening a screen or
     * changing settings, so the user never gets an offer the assistant then refuses. Null for other cards
     */
    final Boolean canDoForUser

    /**
     * For a conflicts card: how many clashes the date range has, which may be more than {@link #conflicts} lists.
     * Null for other cards
     */
    final Integer conflictCount

    /**
     * For a conflicts card: the first and last days of the date range checked
     */
    final LocalDate fromDate
    final LocalDate toDate

    /**
     * For a conflicts card: the site whose rooms were checked, or null for every site
     */
    final String siteName

    /**
     * For a conflicts card: its clashes by date and time. Empty for other cards
     */
    final List<AssistantConflict> conflicts

    /**
     * For a schedule card: the proposed schedule. Null for other cards
     */
    final AssistantSchedule schedule

    /**
     * For a side effects card: what else happens when the user does the action, each worked out from the records as
     * they are now. Null for other cards; a review card's are its change set's
     */
    final List<String> sideEffects

    /**
     * For a side effects card: the kind of each side effect, in the order of {@link #sideEffects}, for its icon
     */
    final List<AssistantChangeSet.SideEffectType> sideEffectTypes

    AssistantCard(String title, String route, String screen, String entity, Long entityId, List<String> prefilledFields) {
        this(title, route, screen, entity, entityId, prefilledFields, null)
    }

    /**
     * A link to a screen prefilled with values, see {@link #prefillValues}
     */
    AssistantCard(String title, String route, String screen, String entity, Long entityId, List<String> prefilledFields,
                  Map<String, String> prefillValues) {
        this.type = LINK
        this.title = title
        this.route = route
        this.screen = screen
        this.entity = entity
        this.entityId = entityId
        this.prefilledFields = Collections.unmodifiableList(prefilledFields == null ? new ArrayList<String>() : new ArrayList<String>(prefilledFields))
        this.prefillValues = Collections.unmodifiableMap(prefillValues == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<String, String>(prefillValues))
        this.steps = Collections.<String>emptyList()
        this.roles = Collections.<String>emptyList()
        this.columns = Collections.<String>emptyList()
        this.rows = Collections.<List<String>>emptyList()
        this.choices = Collections.<Choice>emptyList()
        this.conflicts = Collections.<AssistantConflict>emptyList()
    }

    private AssistantCard(String type, String title, List<String> steps, String helpUrl, String helpTitle, String helpRelease,
                          Boolean docsAvailable, Boolean canDoForUser, String reason, AssistantAccessRight accessRight) {
        this.type = type
        this.canDoForUser = canDoForUser
        this.title = title
        this.prefilledFields = Collections.<String>emptyList()
        this.prefillValues = Collections.<String, String>emptyMap()
        this.steps = Collections.unmodifiableList(new ArrayList<String>(steps))
        this.helpUrl = helpUrl
        this.helpTitle = helpTitle
        this.helpRelease = helpRelease
        this.docsAvailable = docsAvailable
        this.reason = reason
        this.accessRight = accessRight?.name
        this.accessRightStatus = accessRight?.status
        this.roles = accessRight == null ? Collections.<String>emptyList() : accessRight.roles
        this.columns = Collections.<String>emptyList()
        this.rows = Collections.<List<String>>emptyList()
        this.choices = Collections.<Choice>emptyList()
        this.conflicts = Collections.<AssistantConflict>emptyList()
    }

    private AssistantCard(String recipients, String subject, String body) {
        this.type = DRAFT
        this.title = recipients
        this.prefilledFields = Collections.<String>emptyList()
        this.prefillValues = Collections.<String, String>emptyMap()
        this.steps = Collections.<String>emptyList()
        this.roles = Collections.<String>emptyList()
        this.columns = Collections.<String>emptyList()
        this.rows = Collections.<List<String>>emptyList()
        this.choices = Collections.<Choice>emptyList()
        this.conflicts = Collections.<AssistantConflict>emptyList()
        this.recipients = recipients
        this.subject = subject
        this.body = body
    }

    private AssistantCard(String type, String title, List<String> columns, List<List<String>> rows, String source,
                          String asOf, List<Choice> choices) {
        this.type = type
        this.title = title
        this.prefilledFields = Collections.<String>emptyList()
        this.prefillValues = Collections.<String, String>emptyMap()
        this.steps = Collections.<String>emptyList()
        this.roles = Collections.<String>emptyList()
        this.columns = Collections.unmodifiableList(new ArrayList<String>(columns))
        this.rows = Collections.unmodifiableList(rows.collect { List<String> row ->
            Collections.unmodifiableList(new ArrayList<String>(row))
        })
        this.source = source
        this.asOf = asOf
        this.choices = Collections.unmodifiableList(new ArrayList<Choice>(choices))
        this.conflicts = Collections.<AssistantConflict>emptyList()
    }

    /**
     * A table of records under the reply, with where they come from and the time they are as of.
     *
     * @param rows a cell for every column in each row
     */
    static AssistantCard forTable(String title, List<String> columns, List<List<String>> rows, String source, String asOf) {
        return new AssistantCard(TABLE, title, columns, rows, source, asOf, Collections.<Choice>emptyList())
    }

    /**
     * Choices the user picks one of, e.g. the people a name matches. A choice the user clicks is sent as their next
     * message.
     */
    static AssistantCard forChoices(String title, List<Choice> choices) {
        return new AssistantCard(CHOICES, title, Collections.<String>emptyList(), Collections.<List<String>>emptyList(),
                null, null, choices)
    }

    /**
     * A choice of a choices card: what it shows, and the message it sends when clicked
     */
    @EqualsAndHashCode
    static final class Choice {

        /**
         * What the choice shows, e.g. "Jane Smith · b. 1992 · Parramatta"
         */
        final String label

        /**
         * The message the choice sends, which tells the record chosen, e.g. "Jane Smith · b. 1992 · Parramatta (contact 12)"
         */
        final String message

        Choice(String label, String message) {
            this.label = label
            this.message = message
        }
    }

    private AssistantCard(String title, int conflictCount, LocalDate fromDate, LocalDate toDate, String siteName,
                          List<AssistantConflict> conflicts) {
        this.type = CONFLICTS
        this.title = title
        this.prefilledFields = Collections.<String>emptyList()
        this.prefillValues = Collections.<String, String>emptyMap()
        this.steps = Collections.<String>emptyList()
        this.roles = Collections.<String>emptyList()
        this.conflictCount = conflictCount
        this.fromDate = fromDate
        this.toDate = toDate
        this.siteName = siteName
        this.conflicts = Collections.unmodifiableList(new ArrayList<AssistantConflict>(conflicts))
        this.columns = Collections.<String>emptyList()
        this.rows = Collections.<List<String>>emptyList()
        this.choices = Collections.<Choice>emptyList()
    }

    /**
     * A card with the timetable clashes of a date range, each with links to its classes.
     *
     * @param conflictCount how many clashes the range has, at least as many as are listed
     * @param siteName the site whose rooms were checked, or null for every site
     */
    static AssistantCard forConflicts(String title, int conflictCount, LocalDate fromDate, LocalDate toDate,
                                      String siteName, List<AssistantConflict> conflicts) {
        return new AssistantCard(title, conflictCount, fromDate, toDate, siteName, conflicts)
    }

    boolean isConflictsCard() {
        return type == CONFLICTS
    }

    private AssistantCard(String title, String route, String entity, String search, Long count, String explanation,
                          boolean canSave) {
        this.type = FILTER
        this.canSave = canSave
        this.title = title
        this.route = route
        this.entity = entity
        this.prefilledFields = Collections.<String>emptyList()
        this.prefillValues = Collections.<String, String>emptyMap()
        this.steps = Collections.<String>emptyList()
        this.roles = Collections.<String>emptyList()
        this.search = search
        this.count = count
        this.explanation = explanation
        this.columns = Collections.<String>emptyList()
        this.rows = Collections.<List<String>>emptyList()
        this.choices = Collections.<Choice>emptyList()
        this.conflicts = Collections.<AssistantConflict>emptyList()
    }

    /**
     * A card with a validated AQL search of a list, to apply to the list without saving it.
     *
     * @param title name of the list, e.g. Classes
     * @param route route of the list, without a query, e.g. /class
     * @param count records the search matched
     */
    static AssistantCard forFilter(String title, String route, String entity, String search, Long count, String explanation) {
        return forFilter(title, route, entity, search, count, explanation, false)
    }

    /**
     * @param canSave true if the card offers Save as filter
     */
    static AssistantCard forFilter(String title, String route, String entity, String search, Long count, String explanation,
                                   boolean canSave) {
        return new AssistantCard(title, route, entity, search, count, explanation, canSave)
    }

    /**
     * A card with the numbered steps of how to do something in onCourse, and the help page to read more.
     *
     * @param helpUrl URL of a page of the help docs index, or null
     * @param docsAvailable false if no help docs are indexed for the release
     */
    static AssistantCard forSteps(String title, List<String> steps, String helpUrl, String helpTitle, String helpRelease,
                                  boolean docsAvailable) {
        return forSteps(title, steps, helpUrl, helpTitle, helpRelease, docsAvailable, false)
    }

    /**
     * @param canDoForUser true if the assistant can do the steps for the user, so the card offers "Do it for me"
     */
    static AssistantCard forSteps(String title, List<String> steps, String helpUrl, String helpTitle, String helpRelease,
                                  boolean docsAvailable, boolean canDoForUser) {
        return new AssistantCard(STEPS, title, steps, helpUrl, helpTitle, helpRelease, docsAvailable, canDoForUser, null, null)
    }

    /**
     * A card that says why the assistant won't do something, who can, and the steps to do it themselves.
     *
     * @param steps the steps card of how to do it, with its checked help page
     * @param reason why the assistant won't do it, one sentence
     * @param accessRight who can do it
     */
    static AssistantCard forRefusal(AssistantCard steps, String reason, AssistantAccessRight accessRight) {
        // a refusal never offers to do it
        return new AssistantCard(REFUSAL, steps.title, steps.steps, steps.helpUrl, steps.helpTitle, steps.helpRelease,
                steps.docsAvailable, null, reason, accessRight)
    }

    /**
     * A message the user copies and sends themselves: onCourse never sends it.
     *
     * @param recipients who the message is for, in words
     * @param subject the subject, or null
     */
    static AssistantCard forDraft(String recipients, String subject, String body) {
        return new AssistantCard(recipients, subject, body)
    }

    private AssistantCard(String title, String entity, Long entityId, List<AssistantChangeSet.SideEffect> effects, String asOf) {
        this.type = SIDE_EFFECTS
        this.title = title
        this.entity = entity
        this.entityId = entityId
        this.asOf = asOf
        this.prefillValues = Collections.<String, String>emptyMap()
        this.sideEffects = Collections.unmodifiableList(effects.collect { AssistantChangeSet.SideEffect it -> it.text })
        this.sideEffectTypes = Collections.unmodifiableList(effects.collect { AssistantChangeSet.SideEffect it ->
            it.type ?: AssistantChangeSet.SideEffectType.OTHER
        })
        this.prefilledFields = Collections.<String>emptyList()
        this.steps = Collections.<String>emptyList()
        this.roles = Collections.<String>emptyList()
        this.conflicts = Collections.<AssistantConflict>emptyList()
        this.columns = Collections.<String>emptyList()
        this.rows = Collections.<List<String>>emptyList()
        this.choices = Collections.<Choice>emptyList()
    }

    /**
     * A card of what else happens when the user does an action themselves, e.g. "If you cancel ATT1-123", each side
     * effect worked out from the records as they are now, never the AI model's text.
     *
     * @param asOf when the records were read, ISO 8601 with its offset
     */
    static AssistantCard forSideEffects(String title, String entity, Long entityId, List<AssistantChangeSet.SideEffect> effects,
                                        String asOf) {
        return new AssistantCard(title, entity, entityId, effects, asOf)
    }

    boolean isSideEffectsCard() {
        return type == SIDE_EFFECTS
    }

    private AssistantCard(AssistantChangeSet changeSet, boolean undoOffer) {
        this.type = REVIEW
        this.undoOffer = undoOffer
        this.title = changeSet.title
        this.prefilledFields = Collections.<String>emptyList()
        this.prefillValues = Collections.<String, String>emptyMap()
        this.steps = Collections.<String>emptyList()
        this.roles = Collections.<String>emptyList()
        this.conflicts = Collections.<AssistantConflict>emptyList()
        this.columns = Collections.<String>emptyList()
        this.rows = Collections.<List<String>>emptyList()
        this.choices = Collections.<Choice>emptyList()
        this.changeSet = changeSet
    }

    /**
     * A card that shows the change set for the user to review, and to confirm when they may make every change.
     */
    static AssistantCard forReview(AssistantChangeSet changeSet) {
        return new AssistantCard(changeSet, false)
    }

    /**
     * The review card of an applied change set, shown again under a later reply so that the user can undo it: its
     * Undo is the card's own, which only the user clicks.
     */
    static AssistantCard forUndo(AssistantChangeSet changeSet) {
        return new AssistantCard(changeSet, true)
    }

    /**
     * @return true for a review card that proposes its change set: one that isn't an undo offer
     */
    boolean isProposalCard() {
        return reviewCard && !undoOffer
    }

    private AssistantCard(String title, AssistantSchedule schedule) {
        this.type = SCHEDULE
        this.title = title
        this.entity = 'Course'
        this.entityId = schedule.courseId
        this.prefillValues = Collections.<String, String>emptyMap()
        this.prefilledFields = Collections.<String>emptyList()
        this.steps = Collections.<String>emptyList()
        this.roles = Collections.<String>emptyList()
        this.conflicts = Collections.<AssistantConflict>emptyList()
        this.columns = Collections.<String>emptyList()
        this.rows = Collections.<List<String>>emptyList()
        this.choices = Collections.<Choice>emptyList()
        this.schedule = schedule
    }

    /**
     * A card with the proposed sessions of a new class, the changes made to resolve clashes and the clashes found.
     */
    static AssistantCard forSchedule(String title, AssistantSchedule schedule) {
        return new AssistantCard(title, schedule)
    }

    boolean isScheduleCard() {
        return type == SCHEDULE
    }

    boolean isStepsCard() {
        return type == STEPS
    }

    boolean isFilterCard() {
        return type == FILTER
    }

    boolean isRefusalCard() {
        return type == REFUSAL
    }

    boolean isDraftCard() {
        return type == DRAFT
    }

    boolean isReviewCard() {
        return type == REVIEW
    }

    @Override
    String toString() {
        // the title, the steps and the reason may name a contact, keep them out of logs
        if (stepsCard || refusalCard) {
            return "AssistantCard{${type}, ${steps.size()}}"
        }
        // the draft may name students
        if (draftCard) {
            return 'AssistantCard{draft}'
        }
        if (type == TABLE) {
            return "AssistantCard{table, ${rows.size()}}"
        }
        if (type == CHOICES) {
            return "AssistantCard{choices, ${choices.size()}}"
        }
        // the search may name a contact
        if (filterCard) {
            return "AssistantCard{filter, ${entity}}"
        }
        if (conflictsCard) {
            return "AssistantCard{conflicts, ${conflictCount}}"
        }
        if (reviewCard) {
            return "AssistantCard{review, ${changeSet.changes.size()}}"
        }
        // the sessions and changes may name tutors
        if (scheduleCard) {
            return "AssistantCard{schedule, ${schedule.sessions.size()}}"
        }
        if (sideEffectsCard) {
            return "AssistantCard{side effects, ${sideEffects.size()}}"
        }
        return "AssistantCard{${screen ?: 'record'}, ${entity}}"
    }
}
