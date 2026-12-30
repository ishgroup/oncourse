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

/**
 * A propose tool whose change can be larger than one card may hold (L-10): the job is split into batches, each a
 * change set of its own within the records a card may change, with a summary, which the user confirms one at a time,
 * in order (see {@link AssistantChangeSet#inBatch}).
 */
@CompileStatic
interface AssistantBatchedProposeTool extends AssistantProposeTool {

    /**
     * Builds the change sets of the job as {@link #propose} does: one if it fits one card, otherwise one for each
     * batch, in order, each linked to the batch before it.
     *
     * @return the change sets, not yet kept
     * @throws AssistantToolException if the input is invalid, e.g. a record doesn't exist
     */
    List<AssistantChangeSet> proposeInBatches(Map<String, Object> input, AssistantRequest request) throws AssistantToolException
}
