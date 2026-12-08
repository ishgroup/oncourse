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
 * with the session.
 */
@CompileStatic
final class AssistantChangeSet {

    /**
     * Records one change set may change
     */
    static final int MAX_RECORDS = 50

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
        EXPIRED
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

        Change(String entity, Long entityId, String record, String field, String before, String after,
               Map<String, Object> target, Map<String, Map<String, Object>> proposedRecords) {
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
     * Why the change can't be confirmed, e.g. the user's role doesn't allow it or a record isn't valid with it.
     * Confirm is offered only without any
     */
    final List<String> problems

    final long created

    /**
     * When it was proposed or looked up last, for the user's Confirm or Cancel: it expires when idle for too long
     */
    volatile long lastUsed

    private final AtomicReference<Status> status = new AtomicReference<>(Status.PROPOSED)

    /**
     * Held by the request that confirms or cancels it, so that requests deciding it go one at a time
     */
    final ReentrantLock decision = new ReentrantLock()

    AssistantChangeSet(String id, AssistantRequest request, String toolName, String title, List<Change> changes,
                       List<String> notAffected, List<String> warnings, List<String> problems, long created) {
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
        this.problems = Collections.unmodifiableList(new ArrayList<String>(problems))
        this.created = created
        this.lastUsed = created
    }

    /**
     * @return true if the user may make every change: Confirm is offered
     */
    boolean isConfirmable() {
        return problems.empty
    }

    Status getStatus() {
        return status.get()
    }

    /**
     * @return true once it can't change any more: applied, cancelled, stale or expired
     */
    boolean isDecided() {
        Status now = status.get()
        return now != Status.PROPOSED && now != Status.APPLYING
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
     * Expires the change set if it still waits for the user
     */
    void expire() {
        status.compareAndSet(Status.PROPOSED, Status.EXPIRED)
    }

    @Override
    String toString() {
        // the request text and the records may hold personal data, keep them out of logs
        return "AssistantChangeSet{${toolName}, ${changes.size()} changes, ${status.get()}}"
    }
}
