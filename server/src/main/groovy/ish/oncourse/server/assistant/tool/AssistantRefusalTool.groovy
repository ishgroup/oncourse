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
 * A tool that shows the user why the onCourse Assistant won't do something and how they can do it themselves, naming
 * who can. {@link AssistantToolExecutor} reads the access right of the refused operation and the roles that have it,
 * from the same permission service and roles as other refusals, and gives them to {@link #refuse}. The refused
 * operation is never done: it only names who can do it.
 */
@CompileStatic
interface AssistantRefusalTool extends AssistantTool {

    /**
     * @return the REST API operation the user asked for, for this valid input, e.g. POST /v1/list/entity/paymentOut
     * for a refund. Its access right and roles are named on the card. Null when no access right of a role allows it,
     * only the Admin toggle, e.g. changing settings
     */
    LinkOperation refusedOperation(Map<String, Object> input)

    /**
     * Builds the refusal card. Called instead of {@link AssistantTool#run}, after the same checks.
     *
     * @param accessRight who can do the refused operation
     * @return the card for the client and the result for the model
     * @throws AssistantToolException if the input is invalid
     */
    AssistantLink refuse(Map<String, Object> input, AssistantAccessRight accessRight) throws AssistantToolException
}
