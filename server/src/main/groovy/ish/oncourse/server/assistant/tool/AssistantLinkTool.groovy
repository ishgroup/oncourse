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
 * A tool of kind {@link AssistantToolKind#LINK}: it builds a link that opens a record or a prefilled screen of onCourse,
 * shown to the user as a card under the reply. It changes no data: the user reviews the screen and saves it
 * themselves, with their own permissions. Which REST API operations a link needs depends on its input, so
 * {@link AssistantToolExecutor} checks the deny-list and the user's permissions for {@link #operations} rather than for
 * the tool's own API path.
 */
@CompileStatic
interface AssistantLinkTool extends AssistantTool {

    /**
     * The REST API operations whose permissions opening the link needs, for a valid input, without reading records:
     * the screen's own operation first (create for a new-record screen, view for a record), then the view of each record
     * the screen is prefilled from. Their permissions depend on the entity only, so a record looked up by its number or
     * code is checked with the placeholder id {@link AssistantLinks#ANY_ID}.
     */
    List<LinkOperation> operations(Map<String, Object> input)

    /**
     * Looks up the records and builds the link. Called only after the checks of {@link #operations}.
     *
     * @throws AssistantToolException if a record isn't found or the screen can't be prefilled from it
     */
    AssistantLink link(Map<String, Object> input) throws AssistantToolException

}
