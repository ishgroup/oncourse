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

package ish.oncourse.server.assistant

import com.google.inject.Inject
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.validation.EntityValidator
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.services.ISystemUserService

import javax.ws.rs.NotAuthorizedException
import javax.ws.rs.core.Response

/**
 * Users' thumbs up or down on the onCourse Assistant's replies. The feedback keeps the reply and the message it
 * answered, taken from the user's conversation on the server rather than from the request, while the conversation
 * still has them.
 */
@Singleton
@CompileStatic
class AssistantFeedbackService {

    static final int MAX_COMMENT_LENGTH = 2000

    static final String NO_RATING_MSG = 'Rate the reply with thumbs up or down'
    static final String TOO_LONG_COMMENT_MSG = "A comment can't be longer than ${MAX_COMMENT_LENGTH} characters".toString()
    static final String UNKNOWN_REPLY_MSG = 'The reply to rate was not found'

    private final AssistantAccess access
    private final ISystemUserService systemUserService
    private final AssistantConversationStore conversationStore
    private final AssistantUsageService usageService

    /**
     * With every role at the default level of the assistant's access key: see {@link AssistantAccess#withDefaultRoles}.
     */
    AssistantFeedbackService(PreferenceController preferenceController, ISystemUserService systemUserService,
                             AssistantConversationStore conversationStore, AssistantUsageService usageService) {
        this(AssistantAccess.withDefaultRoles(preferenceController), systemUserService, conversationStore, usageService)
    }

    @Inject
    AssistantFeedbackService(AssistantAccess access, ISystemUserService systemUserService,
                             AssistantConversationStore conversationStore, AssistantUsageService usageService) {
        this.access = access
        this.systemUserService = systemUserService
        this.conversationStore = conversationStore
        this.usageService = usageService
    }

    /**
     * Saves the current user's rating of one of their replies, replacing an earlier rating of it.
     *
     * @param helpful true for thumbs up, false for thumbs down, null is refused
     * @param comment optional comment, at most 2000 characters: null keeps the comment given before when the rating is
     * the same and clears it when the rating changes, blank clears it, other text replaces it
     */
    void rate(Long replyId, Boolean helpful, String comment) {
        SystemUser user = systemUserService.currentUser
        if (user == null) {
            throw new NotAuthorizedException(Response.status(Response.Status.UNAUTHORIZED).build())
        }
        // AssistantAvailablePermission refuses the request first
        if (!access.isAvailableTo(user)) {
            EntityValidator.throwForbiddenErrorException(null, null, AssistantConversationService.NOT_AVAILABLE_MSG)
        }
        if (helpful == null) {
            EntityValidator.throwClientErrorException('rating', NO_RATING_MSG)
        }
        // blank stays blank rather than null, as it clears the comment
        String trimmed = comment?.trim()
        if (trimmed != null && trimmed.length() > MAX_COMMENT_LENGTH) {
            EntityValidator.throwClientErrorException('comment', TOO_LONG_COMMENT_MSG)
        }

        List<String> exchange = exchangeOf(user.id, systemUserService.currentSessionId, replyId)
        if (!usageService.saveFeedback(user.id, replyId, helpful, trimmed, exchange[0], exchange[1])) {
            EntityValidator.throwClientErrorException('replyId', UNKNOWN_REPLY_MSG)
        }
    }

    /**
     * @return the user's message and the reply from the user's current conversation, or nulls when it no longer has them
     */
    private List<String> exchangeOf(Long userId, String sessionId, Long replyId) {
        AssistantConversationStore.Conversation conversation = replyId == null ? null : conversationStore.latest(userId, sessionId)
        List<ModelMessage> messages = conversation?.messages ?: Collections.<ModelMessage>emptyList()
        for (int i = 0; i < messages.size(); i++) {
            ModelMessage message = messages[i]
            if (message.role == ModelMessage.Role.ASSISTANT && replyId == message.replyId) {
                ModelMessage question = i > 0 ? messages[i - 1] : null
                return [question?.role == ModelMessage.Role.USER ? question.text : null, message.text]
            }
        }
        return [null, null] as List<String>
    }
}
