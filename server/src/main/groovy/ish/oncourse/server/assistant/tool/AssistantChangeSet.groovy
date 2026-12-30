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

import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

/**
 * Changes of records the onCourse Assistant proposed for one message of the user, shown on a review card. A propose
 * tool builds it from records it validated in a throwaway context, without saving anything. Only the user changes the
 * records, by confirming the card: then all the changes are applied in one transaction, or none.
 * <p>
 * It belongs to the user and the login session it was proposed in, and is kept with their conversations: it expires
 * with the session. Once applied, the user can undo it while it is kept, if its tool can undo it
 * ({@link AssistantUndoableTool}) and its records haven't changed since.
 */
@CompileStatic
final class AssistantChangeSet {

    enum Status {
        /**
         * Waits for the user to confirm or cancel it
         */
        PROPOSED,
        /**
         * Being applied after the user confirmed it
         */
        APPLYING,
        APPLIED,
        CANCELLED,
        /**
         * Refused at Confirm: a record changed since the proposal
         */
        STALE,
        /**
         * The session ended or the conversation was restarted before it was confirmed
         */
        EXPIRED,
        /**
         * Being undone after the user asked to undo it, once applied
         */
        UNDOING,
        /**
         * Applied, then undone: its records were written back to the values before the change
         */
        UNDONE
    }

    /**
     * What onCourse's clash check found for the new value of a change to the room or tutor of a class or session
     */
    enum ChangeStatus {
        /**
         * The room is free at that time
         */
        FREE,
        /**
         * The tutor is available at that time
         */
        AVAILABLE,
        /**
         * The room is booked by another session at that time
         */
        CLASH,
        /**
         * The tutor is rostered on another session at that time
         */
        BUSY
    }

    /**
     * Kind of a side effect, for the icon the card shows with it
     */
    enum SideEffectType {
        /**
         * The class or its sessions move to another date
         */
        DATE_MOVE,
        /**
         * The room and tutor bookings stay as they are
         */
        BOOKING_KEPT,
        /**
         * A website listing will show the change
         */
        WEBSITE,
        /**
         * Students may be messaged, e.g. by an automation
         */
        MESSAGE,
        /**
         * Anything else, e.g. an automation that sends no messages
         */
        OTHER
    }

    /**
     * A side effect with its kind: the text is what the card and the AI model get, the kind only picks the card's icon
     */
    static final class SideEffect {

        final String text

        final SideEffectType type

        SideEffect(String text, SideEffectType type) {
            this.text = text
            this.type = type
        }

        @Override
        boolean equals(Object other) {
            return other instanceof SideEffect && text == ((SideEffect) other).text && type == ((SideEffect) other).type
        }

        @Override
        int hashCode() {
            return Objects.hash(text, type)
        }

        @Override
        String toString() {
            return "SideEffect{${type}: ${text}}"
        }
    }

    /**
     * One record of the card, with its value before and after the change.
     */
    static final class Change {

        /**
         * Entity of the record, e.g. CourseClass
         */
        final String entity

        final Long entityId

        /**
         * What the record is, e.g. "ATT1-123 Basic computer skills"
         */
        final String record

        /**
         * The changed field as the user knows it, e.g. "Fee (inc tax)"
         */
        final String field

        final String before

        final String after

        /**
         * What the tool needs to apply the change, e.g. the ids of the records it writes and their new values
         */
        final Map<String, Object> target

        /**
         * The records the change writes as they were proposed, by record, e.g. "ClassCost 12": the change is refused
         * when any of them changed since
         */
        final Map<String, Map<String, Object>> proposedRecords

        /**
         * What onCourse's clash check found for the new room or tutor, shown with the new value; null when it didn't
         * check, e.g. for a fee change. Never guessed
         */
        final ChangeStatus status

        /**
         * The records Confirm writes for the change, by record, e.g. "CourseClass 5" and "ClassCost 12" for a class
         * fee: what the change set's limit of records counts. Only the records written, not the ones
         * {@link #proposedRecords} also checks, e.g. the tax of a fee
         */
        final List<String> writtenRecords

        Change(String entity, Long entityId, String record, String field, String before, String after,
               Map<String, Object> target, Map<String, Map<String, Object>> proposedRecords) {
            this(entity, entityId, record, field, before, after, target, proposedRecords, null)
        }

        /**
         * @param status what onCourse's clash check found for the new room or tutor, or null if it didn't check
         */
        Change(String entity, Long entityId, String record, String field, String before, String after,
               Map<String, Object> target, Map<String, Map<String, Object>> proposedRecords, ChangeStatus status) {
            this(entity, entityId, record, field, before, after, target, proposedRecords, status,
                    [writtenRecord(entity, entityId, record)])
        }

        /**
         * @param writtenRecords the records Confirm writes for the change, e.g. a class and its fee's ClassCost; the
         * change's own record by default
         */
        Change(String entity, Long entityId, String record, String field, String before, String after,
               Map<String, Object> target, Map<String, Map<String, Object>> proposedRecords, ChangeStatus status,
               List<String> writtenRecords) {
            this.writtenRecords = Collections.unmodifiableList(new ArrayList<String>(writtenRecords))
            this.status = status
            this.entity = entity
            this.entityId = entityId
            this.record = record
            this.field = field
            this.before = before
            this.after = after
            this.target = Collections.unmodifiableMap(new LinkedHashMap<String, Object>(target))
            Map<String, Map<String, Object>> records = new LinkedHashMap<>()
            proposedRecords.each { String key, Map<String, Object> values ->
                records.put(key, Collections.unmodifiableMap(new LinkedHashMap<String, Object>(values)))
            }
            this.proposedRecords = Collections.unmodifiableMap(records)
        }

        /**
         * @return the record a change writes, by default: the existing record, e.g. "CourseClass 5", or a new one by
         * what it is, e.g. "new Script Automation "Welcome"", so that the rows of one new record count once
         */
        static String writtenRecord(String entity, Long entityId, String record) {
            return entityId != null ? "${entity} ${entityId}".toString() : "new ${entity} ${record}".toString()
        }

        @Override
        String toString() {
            // the record's name and values may be personal data, keep them out of logs
            return "Change{${entity} ${entityId}}"
        }
    }

    final String id
    final Long userId
    final String sessionId

    /**
     * The conversation it was proposed in, which it goes with; null outside a conversation
     */
    final String conversationId

    /**
     * The user's message the change set was proposed for, quoted by its audit entries
     */
    final String requestText

    /**
     * Name of the propose tool that applies it
     */
    final String toolName

    /**
     * What the change does, e.g. "Change the fee of 2 classes to 250.00"
     */
    final String title

    final List<Change> changes

    /**
     * What the change leaves as it is, e.g. the invoices of existing enrolments
     */
    final List<String> notAffected

    /**
     * What the user should know before confirming; they don't stop the change
     */
    final List<String> warnings

    /**
     * What else happens when the change is confirmed, which can't be undone: e.g. the automations it triggers, the
     * students they may message and the website listings it changes. Only effects that will actually happen, e.g. an
     * automation only while it is enabled
     */
    final List<String> sideEffects

    /**
     * The kind of each side effect, in the order of {@link #sideEffects} and as many; empty when the tool that built
     * them didn't give their kinds. Only for the card's icons: the AI model gets the side effects' text alone
     */
    final List<SideEffectType> sideEffectTypes

    /**
     * Why the change can't be confirmed, e.g. the user's role doesn't allow it or a record isn't valid with it.
     * Confirm is offered only without any
     */
    final List<String> problems

    /**
     * What undoing the change can't reverse, e.g. the enrolments made at the new fee meanwhile; shown before Confirm
     */
    final List<String> notUndoable

    final long created

    /**
     * When it was proposed or looked up last, for the user's Confirm or Cancel: it expires when idle for too long
     */
    volatile long lastUsed

    private final AtomicReference<Status> status = new AtomicReference<>(Status.PROPOSED)

    /**
     * The records each change wrote as they were stored right after the commit, by record as
     * {@link Change#proposedRecords}, in the order of the changes: Undo is refused when any of them changed since.
     * Null until applied, or if its tool can't undo it
     */
    private volatile List<Map<String, Map<String, Object>>> appliedRecords

    /**
     * Whether it may still be undone, once applied: false once it is dropped, e.g. with the session, or after an undo
     * refused because its records changed since
     */
    private volatile boolean undoable

    /**
     * Set once it is dropped, e.g. with the session: an Undo already under way then commits nothing
     */
    private volatile boolean expiredForUndo

    /**
     * Why its tool refused to undo it, for the user, e.g. the automation it saved was enabled since; null if it wasn't
     * refused, or was refused only as its records changed
     */
    private volatile String undoRefusal

    /**
     * Of a job split into batches (L-10): its number, from 1, and how many batches the job has; 0 when it isn't a batch
     */
    private volatile int batchNumber
    private volatile int batchCount

    /**
     * Of a batch: what it changes of the whole job, shown before its changes
     */
    private volatile String batchSummary

    /**
     * Of a batch after the first: the batch before it, which the user confirms or cancels first
     */
    private volatile AssistantChangeSet previousBatch

    /**
     * Held by the request that confirms or cancels it, so that requests deciding it go one at a time
     */
    final ReentrantLock decision = new ReentrantLock()

    AssistantChangeSet(String id, AssistantRequest request, String toolName, String title, List<Change> changes,
                       List<String> notAffected, List<String> warnings, List<String> problems, long created) {
        this(id, request, toolName, title, changes, notAffected, warnings, problems, Collections.<String>emptyList(), created)
    }

    AssistantChangeSet(String id, AssistantRequest request, String toolName, String title, List<Change> changes,
                       List<String> notAffected, List<String> warnings, List<String> problems, List<String> notUndoable,
                       long created) {
        this(id, request, toolName, title, changes, notAffected, warnings, Collections.<String>emptyList(), problems,
                notUndoable, created)
    }

    /**
     * @param sideEffects what else happens when the change is confirmed, which can't be undone
     */
    AssistantChangeSet(String id, AssistantRequest request, String toolName, String title, List<Change> changes,
                       List<String> notAffected, List<String> warnings, List<String> sideEffects, List<String> problems,
                       List<String> notUndoable, long created) {
        this(id, request, toolName, title, changes, notAffected, warnings, sideEffects,
                Collections.<SideEffectType>emptyList(), problems, notUndoable, created)
    }

    private AssistantChangeSet(String id, AssistantRequest request, String toolName, String title, List<Change> changes,
                               List<String> notAffected, List<String> warnings, List<String> sideEffects,
                               List<SideEffectType> sideEffectTypes, List<String> problems, List<String> notUndoable,
                               long created) {
        this.id = id
        this.userId = request.userId
        this.sessionId = request.sessionId
        this.conversationId = request.conversationId
        this.requestText = request.text
        this.toolName = toolName
        this.title = title
        this.changes = Collections.unmodifiableList(new ArrayList<Change>(changes))
        this.notAffected = Collections.unmodifiableList(new ArrayList<String>(notAffected))
        this.warnings = Collections.unmodifiableList(new ArrayList<String>(warnings))
        this.sideEffects = Collections.unmodifiableList(new ArrayList<String>(sideEffects))
        this.sideEffectTypes = Collections.unmodifiableList(new ArrayList<SideEffectType>(sideEffectTypes))
        this.problems = Collections.unmodifiableList(new ArrayList<String>(problems))
        this.notUndoable = Collections.unmodifiableList(new ArrayList<String>(notUndoable))
        this.created = created
        this.lastUsed = created
    }

    /**
     * A change set whose side effects come with their kinds, for the card's icons.
     *
     * @param sideEffects what else happens when the change is confirmed, which can't be undone, each with its kind
     */
    static AssistantChangeSet withSideEffects(String id, AssistantRequest request, String toolName, String title,
                                              List<Change> changes, List<String> notAffected, List<String> warnings,
                                              List<SideEffect> sideEffects, List<String> problems,
                                              List<String> notUndoable, long created) {
        return new AssistantChangeSet(id, request, toolName, title, changes, notAffected, warnings,
                sideEffects.collect { SideEffect it -> it.text },
                sideEffects.collect { SideEffect it -> it.type ?: SideEffectType.OTHER }, problems, notUndoable, created)
    }

    /**
     * @return true if the user may make every change: Confirm is offered
     */
    boolean isConfirmable() {
        return problems.empty
    }

    /**
     * @return how many records confirming it writes: each record once, however many of its changes write it, e.g.
     * a class and its ClassCost for a class fee, one new automation for all the rows of its card
     */
    int getRecordCount() {
        Set<String> records = new HashSet<>()
        changes.each { Change it -> records.addAll(it.writtenRecords) }
        return records.size()
    }

    /**
     * Bulk changes are capped, so that one click can't change thousands of records: checked when it is proposed and
     * again at Confirm.
     *
     * @param maxRecords the most records one change set may write, from the server's configuration
     * @return why it writes too many records, for the model to tell the user, or null if it doesn't
     */
    String tooManyRecords(int maxRecords) {
        int count = recordCount
        if (count <= maxRecords) {
            return null
        }
        return ("This change would write ${count} records, but one proposal can change at most ${maxRecords} records " +
                'on this server. Propose it for fewer records, e.g. split it into smaller groups, and ask the user ' +
                'which to do first.').toString()
    }

    Status getStatus() {
        return status.get()
    }

    /**
     * @return true once it can't be confirmed any more: applied, cancelled, stale, expired, or being undone or undone
     */
    boolean isDecided() {
        Status now = status.get()
        return now != Status.PROPOSED && now != Status.APPLYING
    }

    /**
     * @return true if it is applied and the user may still ask to undo it
     */
    boolean isUndoable() {
        return undoable && status.get() == Status.APPLIED
    }

    /**
     * @return true if it is applied and may still be undone, or is being undone: the store keeps it for that
     */
    boolean isKeptForUndo() {
        Status now = status.get()
        return (undoable && now == Status.APPLIED) || now == Status.UNDOING
    }

    /**
     * @return true once it was dropped, e.g. with the session, so that an Undo under way must not commit
     */
    boolean isExpiredForUndo() {
        return expiredForUndo
    }

    List<Map<String, Map<String, Object>>> getAppliedRecords() {
        return appliedRecords
    }

    /**
     * Keeps the records as they were stored right after the commit, by change, so that it can be undone.
     */
    void appliedAs(List<Map<String, Map<String, Object>>> records) {
        List<Map<String, Map<String, Object>>> copy = records.collect { Map<String, Map<String, Object>> byRecord ->
            Map<String, Map<String, Object>> change = new LinkedHashMap<>()
            byRecord.each { String key, Map<String, Object> values ->
                change.put(key, Collections.unmodifiableMap(new LinkedHashMap<String, Object>(values)))
            }
            Collections.unmodifiableMap(change)
        }
        appliedRecords = Collections.unmodifiableList(copy)
        undoable = true
    }

    /**
     * It can no longer be undone, e.g. its records changed since it was applied.
     */
    void noLongerUndoable() {
        undoable = false
    }

    /**
     * It can no longer be undone, for this reason its tool gave, e.g. the automation it saved was enabled since.
     *
     * @param reason why, for the user
     */
    void noLongerUndoable(String reason) {
        undoRefusal = reason
        undoable = false
    }

    /**
     * @return why its tool refused to undo it, for the user, or null
     */
    String getUndoRefusal() {
        return undoRefusal
    }

    /**
     * Makes it a batch of a job split into batches (L-10), before it is kept.
     *
     * @param number its number, from 1
     * @param count how many batches the job has
     * @param summary what it changes of the whole job
     * @param previous the batch before it, null for the first
     */
    void inBatch(int number, int count, String summary, AssistantChangeSet previous) {
        this.batchNumber = number
        this.batchCount = count
        this.batchSummary = summary
        this.previousBatch = previous
    }

    int getBatchNumber() {
        return batchNumber
    }

    int getBatchCount() {
        return batchCount
    }

    String getBatchSummary() {
        return batchSummary
    }

    AssistantChangeSet getPreviousBatch() {
        return previousBatch
    }

    /**
     * @return true if it is a batch of a job split into batches
     */
    boolean isBatch() {
        return batchCount > 1
    }

    /**
     * The statuses of a batch the user decided: confirmed (applied, and maybe undone since), cancelled, or confirmed
     * but refused as its records changed
     */
    private static final Set<Status> DECIDED_BY_USER = EnumSet.of(Status.APPLIED, Status.UNDOING, Status.UNDONE,
            Status.CANCELLED, Status.STALE).asImmutable()

    /**
     * @return the nearest batch before it that the user hasn't decided, otherwise null: a batch is confirmed only once
     * the user decided every batch before it. One that expired, e.g. dropped as the user had too many proposals
     * waiting, was never decided: it blocks for good
     */
    AssistantChangeSet getUndecidedPreviousBatch() {
        for (AssistantChangeSet previous = previousBatch; previous != null; previous = previous.previousBatch) {
            if (!(previous.status in DECIDED_BY_USER)) {
                return previous
            }
        }
        return null
    }

    /**
     * Moves the change set from one status to another, atomically: two requests can't both confirm it.
     *
     * @return false if it isn't in the status from
     */
    boolean moveTo(Status from, Status to) {
        return status.compareAndSet(from, to)
    }

    /**
     * Expires the change set if it still waits for the user; one applied can no longer be undone
     */
    void expire() {
        status.compareAndSet(Status.PROPOSED, Status.EXPIRED)
        expiredForUndo = true
        undoable = false
    }

    @Override
    String toString() {
        // the request text and the records may hold personal data, keep them out of logs
        return "AssistantChangeSet{${toolName}, ${changes.size()} changes, ${status.get()}}"
    }
}
