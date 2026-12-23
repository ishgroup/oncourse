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
 * A tool whose result comes from records of more entities than the one of its API operation, e.g. figures of classes
 * that count their enrolments. Beside the permission of its API operation, {@link AssistantToolExecutor} checks that
 * the user's role can view the records of every one of these entities, as GET /list/count of the entity does, and
 * refuses the call naming the roles that can.
 */
@CompileStatic
interface AssistantViewingTool extends AssistantTool {

    /**
     * Called for a valid input, before {@link #dataAccess}.
     *
     * @return the entities whose records the call reads, e.g. [CourseClass, Enrolment]
     */
    List<String> viewedEntities(Map<String, Object> input)
}
