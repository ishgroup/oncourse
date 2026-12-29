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

package ish.oncourse.server.assistant

import com.google.inject.Inject
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.v1.model.AssistantChangeSetResultDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetStatusDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.oncourse.server.api.validation.EntityValidator
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantProposeTool
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.AssistantUndoRefusedException
import ish.oncourse.server.assistant.tool.AssistantUndoableTool
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.services.AuditContext
import ish.oncourse.server.services.ISystemUserService
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.tx.TransactionalOperation
import org.apache.cayenne.validation.ValidationException
import org.apache.cayenne.validation.ValidationFailure
import org.apache.cayenne.validation.ValidationResult
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import javax.ws.rs.ClientErrorException
import javax.ws.rs.NotAuthorizedException
import javax.ws.rs.core.MediaType
import javax.ws.rs.core.Response
import java.sql.SQLException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Confirms and cancels the changes the onCourse Assistant proposed on review cards. Only the user does it, through the
 * REST API: the AI model is never offered a tool for it.
 * <p>
 * Confirm checks again that the assistant is available to the user, that the server allows data changes and that the
 * user's role allows every change; refuses the change set, changing nothing, when any of its records changed since the
 * proposal; and applies all the changes in one commit, so in one transaction: all of them are saved, or none. Their
 * audit entries have the source assistant, the user's message, the values before and after and the change set's id.
 * <p>
 * Undo writes the fields of an applied change set back to their values before the change, or deletes the records it
 * created, with the permission checks of its tool and the same locks as Confirm, in one transaction; it is refused,
 * changing nothing, when any of its records changed since it was applied, saying why. Its audit entries have the action
 * Undo (Delete for a record it deletes), with the same source, message and change set id.
 */
@Singleton
@CompileStatic
class AssistantChangeSetService {

    private static final Logger logger = LogManager.logger

    static final String NOT_FOUND_MSG = 'This proposal of the onCourse Assistant has expired. Ask it again.'
    static final String DATA_CHANGES_OFF_MSG = "The onCourse Assistant can't change records on this server."
    static final String NOT_CONFIRMABLE_MSG = "This proposal can't be confirmed:"
    static final String TOO_MANY_RECORDS_MSG = "This proposal can't be confirmed: it changes %d records, more than the " +
            '%d one proposal may change on this server. Ask the onCourse Assistant for fewer records at a time.'
    static final String NOT_PROPOSED_MSG = 'This proposal is no longer waiting to be confirmed.'
    static final String EARLIER_BATCH_MSG = 'Confirm or cancel batch %d first: the batches of this change are confirmed ' +
            'one at a time, in order.'
    static final String EARLIER_BATCH_EXPIRED_MSG = 'Batch %d of this change expired before it was confirmed, so this ' +
            'batch has expired too and nothing was changed. Ask the onCourse Assistant again for the classes not ' +
            'changed yet.'
    static final String SAVE_FAILED_MSG = "Nothing was changed: the changes couldn't be saved. Please try again, or " +
            'make them yourself in onCourse.'
    static final String APPLYING_MSG = 'This change is still being saved. Check again in a moment.'
    // how long Confirm or Cancel waits for another request deciding the same change set
    static final long DECIDE_WAIT_MILLIS = TimeUnit.SECONDS.toMillis(30)
    static final String APPLIED_MSG = 'This change was made already.'
    static final String CANCELLED_MSG = 'This proposal was cancelled.'
    static final String NOT_VALID_MSG = "Nothing was changed: onCourse can't save these changes:"
    static final String STALE_MSG = 'Nothing was changed: some of these records changed since the proposal. Ask the ' +
            'onCourse Assistant again.'
    static final String UNDONE_MSG = 'This change was undone already.'
    static final String UNDOING_MSG = 'This change is still being undone. Check again in a moment.'
    static final String NOT_APPLIED_MSG = "Only a change that was made can be undone, and this one wasn't."
    static final String NOT_UNDOABLE_MSG = "This change can't be undone here. Change the records back yourself in onCourse."
    static final String UNDO_STALE_MSG = 'Nothing was undone: some of these records changed since this change was made. ' +
            'Change them back yourself in onCourse.'
    static final String UNDO_NOT_VALID_MSG = "Nothing was undone: onCourse can't save the records as they were:"
    static final String UNDO_FAILED_MSG = "Nothing was undone: the records couldn't be saved. Please try again, or " +
            'change them back yourself in onCourse.'
    static final int MAX_FAILURES = 5
    static final int MAX_FAILURE_LENGTH = 200

    private final AssistantAccess access
    private final ISystemUserService systemUserService
    private final AssistantConversationStore conversationStore
    private final AssistantToolRegistry registry
    private final AssistantConfig config
    private final ICayenneService cayenneService

    /**
     * With every role at the default level of the assistant's access key: see {@link AssistantAccess#withDefaultRoles}.
     */
    AssistantChangeSetService(PreferenceController preferenceController, ISystemUserService systemUserService,
                              AssistantConversationStore conversationStore, AssistantToolRegistry registry,
                              AssistantConfig config, ICayenneService cayenneService) {
        this(AssistantAccess.withDefaultRoles(preferenceController), systemUserService, conversationStore, registry,
                config, cayenneService)
    }

    @Inject
    AssistantChangeSetService(AssistantAccess access, ISystemUserService systemUserService,
                              AssistantConversationStore conversationStore, AssistantToolRegistry registry,
                              AssistantConfig config, ICayenneService cayenneService) {
        this.access = access
        this.systemUserService = systemUserService
        this.conversationStore = conversationStore
        this.registry = registry
        this.config = config
        this.cayenneService = cayenneService
    }

    /**
     * Applies the current user's change set, if it may still be applied. When a record changed since the proposal,
     * nothing is changed: the change set is stale, and the request is refused with 409.
     *
     * @return the change set, applied
     */
    AssistantChangeSet confirm(String changeSetId) {
        AssistantChangeSet changeSet = find(changeSetId, true)
        if (!config.dataChanges) {
            EntityValidator.throwForbiddenErrorException(null, null, DATA_CHANGES_OFF_MSG)
        }
        AssistantTool tool = registry.find(changeSet.toolName)
        if (!(tool instanceof AssistantProposeTool) || !tool.pilotAllowed) {
            EntityValidator.throwForbiddenErrorException(null, null, DATA_CHANGES_OFF_MSG)
        }
        if (!changeSet.confirmable) {
            EntityValidator.throwForbiddenErrorException(null, null, "${NOT_CONFIRMABLE_MSG} ${changeSet.problems.join(' ')}".toString())
        }
        // checked when it was proposed too: Confirm never writes more records, whatever proposed it
        if (changeSet.tooManyRecords(config.maxRecordsPerChangeSet)) {
            EntityValidator.throwForbiddenErrorException(null, null,
                    String.format(TOO_MANY_RECORDS_MSG, changeSet.recordCount, config.maxRecordsPerChangeSet))
        }
        // a batch of a larger change (L-10) waits for the user to decide every batch before it: one at a time, in
        // order. Refused as Confirm isn't allowed yet, not as a conflict: the card keeps waiting for the user. An
        // earlier batch that expired can never be decided: this one expires too, and nothing is changed
        AssistantChangeSet earlier = changeSet.undecidedPreviousBatch
        if (earlier != null && earlier.status == AssistantChangeSet.Status.EXPIRED) {
            changeSet.expire()
            conversationStore.removeChangeSet(changeSet)
            throw conflictWith(changeSet, changeSet.status, String.format(EARLIER_BATCH_EXPIRED_MSG, earlier.batchNumber))
        }
        if (earlier != null) {
            EntityValidator.throwForbiddenErrorException(null, null, String.format(EARLIER_BATCH_MSG, earlier.batchNumber))
        }
        return decide(changeSet) {
            // expired meanwhile, e.g. by the user's logout
            if (!changeSet.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.APPLYING)) {
                throw conflict(changeSet, changeSet.status)
            }
            try {
                apply(tool as AssistantProposeTool, changeSet)
            } finally {
                // refused, or failed before its commit: it can still be confirmed, e.g. once the user's role allows
                // it. Once committed it is applied, and stays so whatever comes after
                changeSet.moveTo(AssistantChangeSet.Status.APPLYING, AssistantChangeSet.Status.PROPOSED)
            }
        }
    }

    /**
     * Looks the current user's change set up, e.g. for Check again on its card, and changes nothing: never applies or
     * cancels it. While another request decides it, waits for that one, as Confirm does, so that it returns the
     * settled status, e.g. proposed again after a Confirm that failed before its commit.
     *
     * @return the status: applying or undoing only if the other request takes longer than {@link #decideWaitMillis}
     */
    AssistantChangeSet.Status status(String changeSetId) {
        return lookUp(changeSetId).status
    }

    /**
     * Where a change set is, read once: its settled status, and whether the user may still undo it.
     */
    static final class Lookup {
        final AssistantChangeSet.Status status
        final boolean canUndo

        Lookup(AssistantChangeSet.Status status, boolean canUndo) {
            this.status = status
            this.canUndo = canUndo
        }
    }

    /**
     * As {@link #status}, with whether the user may still undo it, from one lookup of the change set: it can't be
     * found for one and gone for the other, e.g. when the session ends in between.
     */
    Lookup lookUp(String changeSetId) {
        AssistantChangeSet changeSet = find(changeSetId)
        boolean locked
        try {
            locked = changeSet.decision.tryLock(decideWaitMillis(), TimeUnit.MILLISECONDS)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt()
            locked = false
        }
        if (!locked) {
            return new Lookup(inFlight(changeSet), false)
        }
        try {
            return new Lookup(changeSet.status, changeSet.undoable)
        } finally {
            changeSet.decision.unlock()
        }
    }

    /**
     * Decides the change set, one request at a time: Confirm and Cancel of the same change set wait for each other,
     * e.g. after a double click or in two tabs, and each reads the status only once it is its turn. So the status a
     * refusal reports is final: applied, cancelled, stale or expired. Only a request that waits longer than
     * {@link #decideWaitMillis} is refused with applying, as the other one is still at it.
     *
     * @param action runs while the change set waits for the user, and the request holds its lock
     * @return the change set, decided
     */
    private AssistantChangeSet decide(AssistantChangeSet changeSet, Closure action) {
        return decide(changeSet, AssistantChangeSet.Status.PROPOSED, action)
    }

    /**
     * @param expected the status the change set must have once it is the request's turn, otherwise the request is
     * refused with 409: proposed for Confirm and Cancel, applied for Undo
     */
    private AssistantChangeSet decide(AssistantChangeSet changeSet, AssistantChangeSet.Status expected, Closure action) {
        boolean locked
        try {
            locked = changeSet.decision.tryLock(decideWaitMillis(), TimeUnit.MILLISECONDS)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt()
            locked = false
        }
        if (!locked) {
            throw conflict(changeSet, inFlight(changeSet))
        }
        try {
            AssistantChangeSet.Status status = changeSet.status
            if (status != expected) {
                throw expected == AssistantChangeSet.Status.APPLIED ? undoConflict(changeSet, status) : conflict(changeSet, status)
            }
            action.call()
            return changeSet
        } finally {
            changeSet.decision.unlock()
        }
    }

    /**
     * @return what the request holding the change set's lock does with it: undoing it, or else applying it
     */
    private static AssistantChangeSet.Status inFlight(AssistantChangeSet changeSet) {
        return changeSet.status == AssistantChangeSet.Status.UNDOING ? AssistantChangeSet.Status.UNDOING : AssistantChangeSet.Status.APPLYING
    }

    /**
     * @return how long a request waits for another one deciding the same change set
     */
    protected long decideWaitMillis() {
        return DECIDE_WAIT_MILLIS
    }

    private void apply(AssistantProposeTool tool, AssistantChangeSet changeSet) {
        String refusal = tool.refusal(changeSet)
        if (refusal) {
            logger.info("onCourse Assistant change set of {} refused at Confirm: no permission", tool.name)
            EntityValidator.throwForbiddenErrorException(null, null, refusal)
        }
        boolean applied
        // the records of every change as stored right after the commit, for Undo; set by the attempt that commits
        AtomicReference<List<Map<String, Map<String, Object>>>> appliedRecords = new AtomicReference<>()
        try {
            try {
                applied = applyInTransaction(tool, changeSet, appliedRecords)
            } catch (Exception e) {
                if (!deadlock(e)) {
                    throw e
                }
                // the database broke a deadlock with another transaction by rolling this one back: once more
                logger.info("onCourse Assistant change set of {} met a deadlock at Confirm, retrying", tool.name)
                appliedRecords.set(null)
                applied = applyInTransaction(tool, changeSet, appliedRecords)
            }
        } catch (Exception e) {
            ValidationException invalid = validationCause(e)
            if (invalid != null) {
                logger.info("onCourse Assistant change set of {} not valid at Confirm", tool.name)
                throw clientError(Response.Status.BAD_REQUEST.statusCode, "${NOT_VALID_MSG} ${describe(invalid.validationResult)}".toString())
            }
            // nothing was saved: the transaction rolled back
            logger.warn("onCourse Assistant change set of {} could not be saved: {}", tool.name, e.class.name)
            logger.debug("onCourse Assistant change set of {} could not be saved", tool.name, e)
            throw clientError(Response.Status.BAD_REQUEST.statusCode, SAVE_FAILED_MSG)
        }
        if (!applied) {
            changeSet.moveTo(AssistantChangeSet.Status.APPLYING, AssistantChangeSet.Status.STALE)
            logger.info("onCourse Assistant change set of {} refused at Confirm: records changed since the proposal", tool.name)
            throw conflict(changeSet, AssistantChangeSet.Status.STALE)
        }
        // undoable only with the records of all its changes, each complete; otherwise it stays as it is, not undoable,
        // as nothing but this makes a change set undoable
        List<Map<String, Map<String, Object>>> records = appliedRecords.get()
        if (records != null && complete(records, changeSet)) {
            changeSet.appliedAs(records)
        }
        // committed: applied, at once, so that nothing after it can make it look unsaved and be confirmed again
        changeSet.moveTo(AssistantChangeSet.Status.APPLYING, AssistantChangeSet.Status.APPLIED)
        // the latest change of its conversation, which "Undo that" offers to undo
        conversationStore.applied(changeSet)
        try {
            afterCommit(tool, changeSet)
        } catch (Exception e) {
            // the changes are saved: the change set stays applied
            logger.warn("onCourse Assistant change set of {} was applied, but a step after its commit failed: {}", tool.name,
                    e.class.name)
            logger.debug("onCourse Assistant change set of {} failed after its commit", tool.name, e)
        }
    }

    /**
     * The check and the commit in one transaction: the tool locks the records before it checks them, so none can
     * change before the commit, and every change is saved or none.
     *
     * @param appliedRecords gets the records of every change as stored after the commit, if the tool can undo the
     * change set and they could all be read
     * @return true if committed, false if a record changed since the proposal and nothing was changed
     */
    private boolean applyInTransaction(AssistantProposeTool tool, AssistantChangeSet changeSet,
                                       AtomicReference<List<Map<String, Map<String, Object>>>> appliedRecords) {
        ObjectContext context = cayenneService.newContext
        try {
            return cayenneService.serverRuntime.performInTransaction({
                if (!tool.apply(changeSet, context)) {
                    return false
                }
                AuditContext.Scope scope = AuditContext.open(AuditContext.assistant(changeSet.requestText, changeSet.id))
                try {
                    commit(context)
                } finally {
                    scope.close()
                }
                if (tool instanceof AssistantUndoableTool) {
                    appliedRecords.set(readAppliedRecords(tool as AssistantUndoableTool, changeSet))
                }
                return true
            } as TransactionalOperation<Boolean>)
        } catch (Exception e) {
            context.rollbackChanges()
            throw e
        }
    }

    /**
     * Reads the records as stored after the commit, still in its transaction and with the records locked, in a new
     * context so that they come from the database, as Undo reads them.
     *
     * A failure doesn't stop Confirm: its changes are committed all the same, and only Undo is lost. So the failure is
     * logged and no records are returned, never part of them: Undo would take a record missing from them for unchanged.
     *
     * @return the records of every change, or null if they couldn't all be read: the change set is applied, but can't
     * be undone
     */
    private List<Map<String, Map<String, Object>>> readAppliedRecords(AssistantUndoableTool tool, AssistantChangeSet changeSet) {
        List<Map<String, Map<String, Object>>> records
        try {
            records = tool.appliedRecords(changeSet, cayenneService.newContext)
        } catch (Exception e) {
            logger.warn("onCourse Assistant change set of {} is applied, but can't be undone: its records couldn't be read after the commit: {}",
                    tool.name, e.class.name)
            logger.debug("onCourse Assistant change set of {} can't be undone", tool.name, e)
            return null
        }
        if (!complete(records, changeSet)) {
            logger.warn("onCourse Assistant change set of {} is applied, but can't be undone: its records read after the commit are incomplete",
                    tool.name)
            return null
        }
        return records
    }

    /**
     * @return true if there are the records of every change, each with every record it was proposed with, and none empty
     */
    static boolean complete(List<Map<String, Map<String, Object>>> records, AssistantChangeSet changeSet) {
        if (records == null || records.size() != changeSet.changes.size()) {
            return false
        }
        for (int i = 0; i < records.size(); i++) {
            Map<String, Map<String, Object>> applied = records[i]
            if (applied == null || applied.empty || applied.keySet() != changeSet.changes[i].proposedRecords.keySet()
                    || applied.values().any { Map<String, Object> it -> it == null || it.empty }) {
                return false
            }
        }
        return true
    }

    /**
     * Undoes the current user's applied change set: writes the fields it changed back to their values before the
     * change, in one transaction, with the permission checks and the locks of Confirm. When a record changed since the
     * change set was applied, nothing is changed and the request is refused with 409; it then can't be undone any
     * more. The audit entries have the action Undo, the source assistant, the user's message and the change set's id.
     *
     * @return the change set, undone
     */
    AssistantChangeSet undo(String changeSetId) {
        AssistantChangeSet changeSet = find(changeSetId, true)
        if (!config.dataChanges) {
            EntityValidator.throwForbiddenErrorException(null, null, DATA_CHANGES_OFF_MSG)
        }
        AssistantTool tool = registry.find(changeSet.toolName)
        if (!(tool instanceof AssistantProposeTool) || !tool.pilotAllowed) {
            EntityValidator.throwForbiddenErrorException(null, null, DATA_CHANGES_OFF_MSG)
        }
        return decide(changeSet, AssistantChangeSet.Status.APPLIED) {
            // dropped since it was found, e.g. by the user's logout
            if (changeSet.expiredForUndo) {
                throw clientError(Response.Status.NOT_FOUND.statusCode, NOT_FOUND_MSG)
            }
            if (!(tool instanceof AssistantUndoableTool) || !changeSet.undoable) {
                throw undoConflict(changeSet, AssistantChangeSet.Status.APPLIED)
            }
            // dropped meanwhile, e.g. by the user's logout
            if (!changeSet.moveTo(AssistantChangeSet.Status.APPLIED, AssistantChangeSet.Status.UNDOING)) {
                throw undoConflict(changeSet, changeSet.status)
            }
            try {
                revert(tool as AssistantUndoableTool, changeSet)
            } finally {
                // refused, or failed before its commit: it stays applied
                changeSet.moveTo(AssistantChangeSet.Status.UNDOING, AssistantChangeSet.Status.APPLIED)
            }
        }
    }

    private void revert(AssistantUndoableTool tool, AssistantChangeSet changeSet) {
        String refusal = tool.undoRefusal(changeSet)
        if (refusal) {
            logger.info("onCourse Assistant change set of {} refused at Undo: no permission", tool.name)
            EntityValidator.throwForbiddenErrorException(null, null, refusal)
        }
        boolean undone
        try {
            try {
                undone = undoInTransaction(tool, changeSet)
            } catch (Exception e) {
                if (!deadlock(e)) {
                    throw e
                }
                logger.info("onCourse Assistant change set of {} met a deadlock at Undo, retrying", tool.name)
                undone = undoInTransaction(tool, changeSet)
            }
        } catch (Exception e) {
            if (expiredDuringUndo(e)) {
                logger.info("onCourse Assistant change set of {} expired during Undo: nothing undone", tool.name)
                throw clientError(Response.Status.NOT_FOUND.statusCode, NOT_FOUND_MSG)
            }
            AssistantUndoRefusedException refused = undoRefusedCause(e)
            if (refused != null) {
                // e.g. the automation it saved was enabled since: it is someone else's now, and stays as it is
                changeSet.noLongerUndoable(refused.message)
                logger.info("onCourse Assistant change set of {} refused at Undo: records changed since", tool.name)
                throw undoConflict(changeSet, AssistantChangeSet.Status.APPLIED)
            }
            ValidationException invalid = validationCause(e)
            if (invalid != null) {
                logger.info("onCourse Assistant change set of {} not valid at Undo", tool.name)
                throw clientError(Response.Status.BAD_REQUEST.statusCode, "${UNDO_NOT_VALID_MSG} ${describe(invalid.validationResult)}".toString())
            }
            logger.warn("onCourse Assistant change set of {} could not be undone: {}", tool.name, e.class.name)
            logger.debug("onCourse Assistant change set of {} could not be undone", tool.name, e)
            throw clientError(Response.Status.BAD_REQUEST.statusCode, UNDO_FAILED_MSG)
        }
        if (!undone) {
            // the records are someone else's now: writing the old values back would overwrite their change
            changeSet.noLongerUndoable()
            logger.info("onCourse Assistant change set of {} refused at Undo: records changed since", tool.name)
            throw undoConflict(changeSet, AssistantChangeSet.Status.APPLIED)
        }
        changeSet.moveTo(AssistantChangeSet.Status.UNDOING, AssistantChangeSet.Status.UNDONE)
        logger.info("onCourse Assistant change set of {} undone: {} changes", tool.name, changeSet.changes.size())
    }

    /**
     * @return true if the failure is, or was caused by, the change set expiring before Undo's commit, e.g. wrapped by
     * the transaction
     */
    private static boolean expiredDuringUndo(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>())
        for (Throwable t = failure; t != null && seen.add(t); t = t.cause) {
            if (t instanceof ExpiredDuringUndo) {
                return true
            }
        }
        return false
    }

    /**
     * @return the refusal of the tool the failure is, or was caused by, e.g. wrapped by the transaction; null if none
     */
    private static AssistantUndoRefusedException undoRefusedCause(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>())
        for (Throwable t = failure; t != null && seen.add(t); t = t.cause) {
            if (t instanceof AssistantUndoRefusedException) {
                return t as AssistantUndoRefusedException
            }
        }
        return null
    }

    /**
     * Rolls Undo's transaction back: the change set expired before its commit.
     */
    private static final class ExpiredDuringUndo extends RuntimeException {
        ExpiredDuringUndo() {
            super('expired during undo', null, false, false)
        }
    }

    /**
     * The check and the commit of Undo in one transaction, as for Confirm.
     *
     * @return true if committed, false if a record changed since the change set was applied and nothing was changed
     */
    private boolean undoInTransaction(AssistantUndoableTool tool, AssistantChangeSet changeSet) {
        ObjectContext context = cayenneService.newContext
        try {
            return cayenneService.serverRuntime.performInTransaction({
                if (!tool.undo(changeSet, context)) {
                    return false
                }
                // the session ended or the chat was restarted since Undo started: nothing is undone. Expiry doesn't wait
                // for the change set's lock, so this check, the last before the commit, decides: expired before it,
                // the transaction rolls back whole; after it, the commit undoes the change whole
                if (changeSet.expiredForUndo) {
                    throw new ExpiredDuringUndo()
                }
                AuditContext.Scope scope = AuditContext.open(AuditContext.assistantUndo(changeSet.requestText, changeSet.id))
                try {
                    commit(context)
                } finally {
                    scope.close()
                }
                return true
            } as TransactionalOperation<Boolean>)
        } catch (Exception e) {
            context.rollbackChanges()
            throw e
        }
    }

    /**
     * @return true if the failure is, or was caused by, a deadlock the database broke by rolling the transaction back
     * (SQLSTATE 40001, MariaDB error 1213)
     */
    static boolean deadlock(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>())
        for (Throwable t = failure; t != null && seen.add(t); t = t.cause) {
            if (t instanceof SQLException) {
                SQLException sql = t as SQLException
                if (sql.SQLState == '40001' || sql.errorCode == 1213) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Runs after the commit of an applied change set; a failure here leaves it applied.
     */
    protected void afterCommit(AssistantProposeTool tool, AssistantChangeSet changeSet) {
        logger.info("onCourse Assistant change set of {} applied: {} changes", tool.name, changeSet.changes.size())
    }

    /**
     * @return the validation failure the exception is, or was caused by, e.g. wrapped by the transaction; null if none
     */
    static ValidationException validationCause(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>())
        for (Throwable t = failure; t != null && seen.add(t); t = t.cause) {
            if (t instanceof ValidationException) {
                return t as ValidationException
            }
        }
        return null
    }

    /**
     * Saves all the changes, in the transaction of the check.
     */
    protected void commit(ObjectContext context) {
        context.commitChanges()
    }

    /**
     * @return why the records aren't valid, for the user: the descriptions of the failures, one line each, without
     * control characters and at most {@link #MAX_FAILURES} of them, each at most {@link #MAX_FAILURE_LENGTH} characters
     */
    static String describe(ValidationResult result) {
        List<ValidationFailure> all = result?.failures ?: Collections.<ValidationFailure>emptyList()
        List<String> failures = all.collect { ValidationFailure it ->
            String text = String.valueOf(it.description).replaceAll(/[\p{Cntrl}]+/, ' ').trim()
            text.length() > MAX_FAILURE_LENGTH ? text.substring(0, MAX_FAILURE_LENGTH) + '...' : text
        }.findAll { String it -> it }.unique()
        if (failures.empty) {
            return 'onCourse refused the changes.'
        }
        List<String> shown = failures.take(MAX_FAILURES)
        return shown.join('; ') + (failures.size() > shown.size() ? " (and ${failures.size() - shown.size()} more)" : '') + '.'
    }

    /**
     * Cancels the current user's change set, if it still waits to be confirmed. Nothing is changed.
     *
     * @return the change set, cancelled
     */
    AssistantChangeSet cancel(String changeSetId) {
        AssistantChangeSet changeSet = find(changeSetId)
        return decide(changeSet) {
            // expired meanwhile, e.g. by the user's logout
            if (!changeSet.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.CANCELLED)) {
                throw conflict(changeSet, changeSet.status)
            }
        }
    }

    /**
     * @return the current user's change set of this login session, once checked that the assistant is available to them
     */
    private AssistantChangeSet find(String changeSetId) {
        return find(changeSetId, false)
    }

    /**
     * @param changes true to Confirm or Undo the change set: only users whose role has Edit on the assistant may,
     * as the role may have been lowered to View since the proposal
     * @return the current user's change set of this login session, once checked that the assistant is available to them
     */
    private AssistantChangeSet find(String changeSetId, boolean changes) {
        SystemUser user = systemUserService.currentUser
        if (user == null) {
            throw new NotAuthorizedException(Response.status(Response.Status.UNAUTHORIZED).build())
        }
        // AssistantAvailablePermission refuses the request first
        AssistantAccess.Level level = access.levelOf(user)
        if (!level.available) {
            EntityValidator.throwForbiddenErrorException(null, null, AssistantConversationService.NOT_AVAILABLE_MSG)
        }
        if (changes && !level.mayPropose) {
            EntityValidator.throwForbiddenErrorException(null, null, AssistantAccess.VIEW_ONLY_MSG)
        }
        AssistantChangeSet changeSet = conversationStore.findChangeSet(changeSetId, user.id, systemUserService.currentSessionId)
        if (changeSet == null) {
            throw clientError(Response.Status.NOT_FOUND.statusCode, NOT_FOUND_MSG)
        }
        return changeSet
    }

    /**
     * 409 for a change set that no longer waits for the user, with its status, so that the card can show it: applied,
     * cancelled, stale (refused as a record changed), expired, or still being applied by a request that took too long.
     *
     * @param status the status read under the change set's lock, or applying when it couldn't be taken in time
     */
    static ClientErrorException conflict(AssistantChangeSet changeSet, AssistantChangeSet.Status status) {
        return conflictWith(changeSet, status, conflictMessage(status))
    }

    /**
     * 409 for an Undo of a change set that isn't applied, or can't be undone any more, with its status and why.
     *
     * @param status the status read under the change set's lock
     */
    static ClientErrorException undoConflict(AssistantChangeSet changeSet, AssistantChangeSet.Status status) {
        String message
        switch (status) {
            case AssistantChangeSet.Status.UNDONE:
                message = UNDONE_MSG
                break
            case AssistantChangeSet.Status.UNDOING:
                message = UNDOING_MSG
                break
            case AssistantChangeSet.Status.APPLYING:
                message = APPLYING_MSG
                break
            case AssistantChangeSet.Status.APPLIED:
                message = notUndoableMessage(changeSet)
                break
            default:
                message = NOT_APPLIED_MSG
        }
        return conflictWith(changeSet, status, message)
    }

    /**
     * @return why an applied change set can't be undone: the reason its tool gave, e.g. the automation it saved was
     * enabled since; its records changed since; or its tool can't undo it
     */
    static String notUndoableMessage(AssistantChangeSet changeSet) {
        if (changeSet.undoRefusal) {
            return changeSet.undoRefusal
        }
        return changeSet.appliedRecords == null ? NOT_UNDOABLE_MSG : UNDO_STALE_MSG
    }

    private static ClientErrorException conflictWith(AssistantChangeSet changeSet, AssistantChangeSet.Status status, String message) {
        return new ClientErrorException(Response.status(Response.Status.CONFLICT)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(new AssistantChangeSetResultDTO(changeSetId: changeSet.id,
                        status: AssistantChangeSetStatusDTO.valueOf(status.name()), errorMessage: message,
                        canUndo: changeSet.undoable))
                .build())
    }

    static String conflictMessage(AssistantChangeSet.Status status) {
        switch (status) {
            case AssistantChangeSet.Status.APPLYING:
                return APPLYING_MSG
            case AssistantChangeSet.Status.APPLIED:
                return APPLIED_MSG
            case AssistantChangeSet.Status.CANCELLED:
                return CANCELLED_MSG
            case AssistantChangeSet.Status.STALE:
                return STALE_MSG
            case AssistantChangeSet.Status.EXPIRED:
                return NOT_FOUND_MSG
            case AssistantChangeSet.Status.UNDOING:
                return UNDOING_MSG
            case AssistantChangeSet.Status.UNDONE:
                return UNDONE_MSG
            default:
                return NOT_PROPOSED_MSG
        }
    }

    private static ClientErrorException clientError(int status, String message) {
        return new ClientErrorException(Response.status(status)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(new ValidationErrorDTO(null, null, message))
                .build())
    }
}
