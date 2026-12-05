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
 * A link an {@link AssistantLinkTool} built: the card for the client, and what the AI model is told about it.
 * A tool that builds another kind of card, e.g. {@link ShowStepsTool}, returns one from its run too.
 */
@CompileStatic
final class AssistantLink {

    final AssistantCard card

    /**
     * For the model: what the link opens, without personal data of the records
     */
    final Map<String, Object> result

    AssistantLink(AssistantCard card, Map<String, Object> result) {
        this.card = card
        this.result = result
    }
}
