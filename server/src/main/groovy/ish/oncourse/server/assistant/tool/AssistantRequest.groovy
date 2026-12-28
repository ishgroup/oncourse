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

    /**
     * The texts of the user's earlier messages in the conversation, oldest first, as the user wrote them
     */
    final List<String> earlierUserTexts

    /**
     * The texts of the assistant's earlier answers in the conversation, oldest first: they may repeat what a tool
     * returned, e.g. the qualifications a search matched
     */
    final List<String> earlierAnswerTexts

    AssistantRequest(Long userId, String sessionId, String text, String conversationId) {
        this(userId, sessionId, text, conversationId, null, null)
    }

    AssistantRequest(Long userId, String sessionId, String text, String conversationId, List<String> earlierUserTexts,
                     List<String> earlierAnswerTexts) {
        this.userId = userId
        this.sessionId = sessionId
        this.text = text
        this.conversationId = conversationId
        this.earlierUserTexts = Collections.unmodifiableList(earlierUserTexts == null ? new ArrayList<String>() : new ArrayList<String>(earlierUserTexts))
        this.earlierAnswerTexts = Collections.unmodifiableList(earlierAnswerTexts == null ? new ArrayList<String>() : new ArrayList<String>(earlierAnswerTexts))
    }

    /**
     * @return what the user wrote in the conversation: the earlier messages and this one (L-06: what the user gave)
     */
    List<String> getUserTexts() {
        List<String> texts = new ArrayList<String>(earlierUserTexts)
        if (text != null) {
            texts.add(text)
        }
        return texts
    }

    @Override
    String toString() {
        // the text may hold personal data, keep it out of logs
        return "AssistantRequest{user ${userId}}"
    }
}
