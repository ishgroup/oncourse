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

package ish.oncourse.server.api.v1.service.impl

import com.google.inject.Inject
import groovy.transform.CompileStatic
import ish.oncourse.server.api.v1.model.AssistantConversationDTO
import ish.oncourse.server.api.v1.model.AssistantConversationMessageDTO
import ish.oncourse.server.api.v1.model.AssistantMessageRequestDTO
import ish.oncourse.server.api.v1.model.AssistantMessageRoleDTO
import ish.oncourse.server.api.v1.model.AssistantReplyDTO
import ish.oncourse.server.api.v1.service.AssistantApi
import ish.oncourse.server.assistant.AssistantConversationService
import ish.oncourse.server.assistant.AssistantConversationStore
import ish.oncourse.server.assistant.model.ModelMessage

@CompileStatic
class AssistantApiImpl implements AssistantApi {

    @Inject
    private AssistantConversationService conversationService

    @Override
    AssistantReplyDTO sendMessage(AssistantMessageRequestDTO request) {
        AssistantConversationService.Reply reply = conversationService.send(request?.conversationId, request?.text,
                Boolean.TRUE == request?.isGuidanceOnly())
        return new AssistantReplyDTO(conversationId: reply.conversationId, text: reply.text)
    }

    @Override
    AssistantConversationDTO getConversation() {
        AssistantConversationStore.Conversation conversation = conversationService.currentConversation()
        if (conversation == null) {
            return new AssistantConversationDTO(messages: [])
        }
        return new AssistantConversationDTO(
                conversationId: conversation.id,
                // only what the user typed and the assistant's answers: tool calls aren't kept, and never shown
                messages: conversation.messages
                        .findAll { ModelMessage message -> message.toolCalls.empty && message.toolResults.empty }
                        .collect { ModelMessage message -> toDTO(message) }
        )
    }

    @Override
    void clearConversation() {
        conversationService.clearConversations()
    }

    private static AssistantConversationMessageDTO toDTO(ModelMessage message) {
        AssistantMessageRoleDTO role = message.role == ModelMessage.Role.USER ? AssistantMessageRoleDTO.USER : AssistantMessageRoleDTO.ASSISTANT
        return new AssistantConversationMessageDTO(role: role, text: message.text)
    }
}
