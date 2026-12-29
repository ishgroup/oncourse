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

package ish.oncourse.server.assistant.model;

import org.apache.commons.lang3.StringUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * What the AI model is asked: the system prompt, the tools it may call and the conversation so far, which ends with
 * the user's message or the results of the tools the model called.
 */
public final class ModelRequest {

    private final String systemPrompt;
    private final List<ModelMessage> messages;
    private final List<ModelTool> tools;
    private final Duration timeout;

    public ModelRequest(String systemPrompt, List<ModelMessage> messages) {
        this(systemPrompt, messages, Collections.emptyList());
    }

    public ModelRequest(String systemPrompt, List<ModelMessage> messages, List<ModelTool> tools) {
        this(systemPrompt, messages, tools, null);
    }

    /**
     * @param timeout the longest the model may take to reply, or null for the provider's own timeout
     */
    public ModelRequest(String systemPrompt, List<ModelMessage> messages, List<ModelTool> tools, Duration timeout) {
        this.systemPrompt = Objects.requireNonNull(systemPrompt);
        this.messages = Collections.unmodifiableList(new ArrayList<>(messages));
        this.tools = Collections.unmodifiableList(new ArrayList<>(tools));
        this.timeout = timeout;
    }

    /**
     * @return the longest the model may take to reply, or null for the provider's own timeout
     */
    public Duration getTimeout() {
        return timeout;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public List<ModelMessage> getMessages() {
        return messages;
    }

    public List<ModelTool> getTools() {
        return tools;
    }

    /**
     * @return text of the last message the user typed, or null if there is none
     */
    public String getLastUserText() {
        for (int i = messages.size() - 1; i >= 0; i--) {
            ModelMessage message = messages.get(i);
            if (message.getRole() == ModelMessage.Role.USER && message.getToolResults().isEmpty()) {
                return message.getText();
            }
        }
        return null;
    }

    /**
     * Checks that the model's reply to this request isn't empty: every provider that may get an empty one calls it.
     * An empty reply is accepted only when the model ends its turn after it wrote text next to an earlier tool call for
     * the same message, as that text is the answer then. Not after another stop reason, e.g. a refusal or max tokens:
     * the answer isn't complete.
     *
     * @throws AssistantModelException if the reply has neither text nor tool calls and the answer isn't written yet
     */
    public void checkNotEmpty(ModelReply reply) throws AssistantModelException {
        if (StringUtils.isBlank(reply.getText()) && !reply.hasToolCalls()
                && !(ModelReply.STOP_END_TURN.equals(reply.getStopReason()) && hasTextNextToToolCalls())) {
            throw new AssistantModelException("empty reply, stop reason " + reply.getStopReason());
        }
    }

    /**
     * @return true if the model wrote text next to its tool calls since the last message the user typed
     */
    private boolean hasTextNextToToolCalls() {
        for (int i = messages.size() - 1; i >= 0; i--) {
            ModelMessage message = messages.get(i);
            if (message.getToolCalls().isEmpty() && message.getToolResults().isEmpty()) {
                return false;
            }
            if (StringUtils.isNotBlank(message.getText())) {
                return true;
            }
        }
        return false;
    }
}
