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
 * A tool of kind {@link AssistantToolKind#PROPOSE}: it proposes a change of records on a review card and changes
 * nothing itself. Its {@link AssistantTool#getApiPath API operation} is the one that views the records, which the
 * executor checks before the proposal; the user's permission to make the change decides whether the card offers
 * Confirm. A tool for a change only some users may even ask for checks the operation that makes it instead, e.g.
 * {@link ProposeAutomationTool} the creation of an automation, so others are refused before any proposal. Only the user
 * confirms it, through the REST API, never the AI model.
 */
@CompileStatic
interface AssistantProposeTool extends AssistantTool {

    /**
     * Builds the change set: reads the records, applies the change in a throwaway context and validates them there,
     * never committing it. Called only after the executor's checks.
     *
     * @param request the user's message, whose user and session the change set belongs to
     * @return the change set, not yet kept
     * @throws AssistantToolException if the input is invalid, e.g. a record doesn't exist
     */
    AssistantChangeSet propose(Map<String, Object> input, AssistantRequest request) throws AssistantToolException

    /**
     * Checks at Confirm that the current user may still make every change of the change set.
     *
     * @return why they may not, or null if they may
     */
    String refusal(AssistantChangeSet changeSet)

    /**
     * Applies the change set to the records read in the context, without committing it. Called in the transaction
     * that commits it: the tool locks the records it writes before it reads them, so none can change between its
     * check and the commit.
     *
     * @return false, changing nothing, if any record it writes changed since the proposal
     */
    boolean apply(AssistantChangeSet changeSet, ObjectContext context)
}
