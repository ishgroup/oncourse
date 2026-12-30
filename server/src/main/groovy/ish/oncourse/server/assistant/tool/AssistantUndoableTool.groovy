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
import org.apache.cayenne.ObjectContext

/**
 * A propose tool whose applied change sets the user can undo, from the confirmation on the review card: the fields it
 * changed are written back to their values before the change, or the records it created are deleted, if none of its
 * records changed since. Only the user undoes a change set, through the REST API, never the AI model; the model can
 * only show the card again ({@link UndoLastChangeTool}). Undo checks the user's permissions again with
 * {@link #undoRefusal}.
 */
@CompileStatic
interface AssistantUndoableTool extends AssistantProposeTool {

    /**
     * Reads the records each change wrote, as stored right after the commit of Confirm. Called in the transaction of
     * Confirm after its commit, with the records still locked, in a new context, so that they are read from the
     * database as Undo reads them.
     *
     * @return the records by change, in the order of the changes, by record as {@link AssistantChangeSet.Change#proposedRecords}
     */
    List<Map<String, Map<String, Object>>> appliedRecords(AssistantChangeSet changeSet, ObjectContext context)

    /**
     * Checks at Undo that the current user may still undo every change of the change set: write the fields back, or
     * delete the records it created.
     *
     * @return why they may not, or null if they may
     */
    String undoRefusal(AssistantChangeSet changeSet)

    /**
     * Writes the changed fields back to their values before the change, without committing it. Called in the
     * transaction that commits it: the tool locks the records in the order Confirm does before it reads them, so none
     * can change between its check and the commit.
     *
     * @return false, changing nothing, if any record changed since the change set was applied
     * @throws AssistantUndoRefusedException to refuse it, changing nothing, with a reason for the user, e.g. the
     * automation it saved was enabled since
     */
    boolean undo(AssistantChangeSet changeSet, ObjectContext context)
}
