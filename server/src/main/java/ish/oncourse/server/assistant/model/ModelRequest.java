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
}
