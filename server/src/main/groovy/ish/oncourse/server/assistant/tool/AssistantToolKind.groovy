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
 * What an onCourse Assistant tool does. With Guidance only on, the assistant uses only the tools that don't change
 * records or propose changes.
 */
@CompileStatic
enum AssistantToolKind {

    /**
     * Reads records.
     */
    READ(true),

    /**
     * Builds a link that opens an onCourse screen.
     */
    LINK(true),

    /**
     * Finds how to do something in onCourse, e.g. in the help docs.
     */
    GUIDANCE(true),

    /**
     * Changes records.
     */
    CHANGE(false),

    /**
     * Proposes a change of records on a review card: it changes nothing itself, the user confirms the change on the
     * card. Offered only when the server allows data changes and Guidance only is off.
     */
    PROPOSE(false)

    final boolean allowedInGuidanceOnly

    private AssistantToolKind(boolean allowedInGuidanceOnly) {
        this.allowedInGuidanceOnly = allowedInGuidanceOnly
    }
}
