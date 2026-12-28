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
 * A link tool that opens a screen for a new record prefilled with values the AI model drafts, e.g. the name of a new
 * course, rather than from a record. The values travel on the card ({@link AssistantCard#prefillValues}), never in the
 * route: the screen reads them from the client's state when the user opens the link. Nothing is saved: the user reviews
 * the screen and saves it themselves, with their own permissions.
 * <p>
 * Unlike the other link tools:
 * <ul>
 *     <li>it isn't strict ({@link AssistantToolRegistry#definition}): Bedrock's grammar of strict tools is near its
 *     limit, so it checks the shape of all of its input itself in {@link #invalidInput}, as the propose tools do;</li>
 *     <li>it is refused while Guidance only is on, when the user wants to do it themselves;</li>
 *     <li>a later card of the same screen in a reply replaces the earlier one, as its values may differ.</li>
 * </ul>
 */
@CompileStatic
interface AssistantPrefillTool extends AssistantLinkTool {
}
