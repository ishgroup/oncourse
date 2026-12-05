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
 * The user's message the tool calls of one reply answer: who sent it, in which login session, and its text as the user
 * wrote it. A change set a propose tool builds belongs to them, and its audit entries quote the text.
 */
@CompileStatic
final class AssistantRequest {

    final Long userId

    /**
     * The login session, null without one (an API token)
     */
    final String sessionId

    final String text

    /**
     * The conversation the message belongs to: the change sets proposed for it go when the conversation does. Null
     * outside a conversation
     */
    final String conversationId

    AssistantRequest(Long userId, String sessionId, String text) {
        this(userId, sessionId, text, null)
    }

    AssistantRequest(Long userId, String sessionId, String text, String conversationId) {
        this.userId = userId
        this.sessionId = sessionId
        this.text = text
        this.conversationId = conversationId
    }

    @Override
    String toString() {
        // the text may hold personal data, keep it out of logs
        return "AssistantRequest{user ${userId}}"
    }
}
