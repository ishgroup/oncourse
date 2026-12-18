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

package ish.oncourse.server.assistant;

import ish.oncourse.server.assistant.model.AssistantModelException;
import ish.oncourse.server.assistant.model.AssistantModelProvider;
import ish.oncourse.server.assistant.model.ModelReply;
import ish.oncourse.server.assistant.model.ModelRequest;

/**
 * Counts the usage of the AI model for one message of a user: wraps the model for the message's tool loop and sums
 * the tokens of all its calls that returned a reply. One meter is used by one message, on one thread.
 */
public class AssistantUsageMeter implements AssistantModelProvider {

    private final AssistantModelProvider model;

    private String modelId;
    private int modelCalls;
    private int toolCalls;
    private long inputTokens;
    private long outputTokens;
    private long cacheReadTokens;
    private long cacheWriteTokens;

    public AssistantUsageMeter(AssistantModelProvider model) {
        this.model = model;
    }

    @Override
    public ModelReply reply(ModelRequest request) throws AssistantModelException {
        ModelReply reply = model.reply(request);
        modelCalls++;
        toolCalls += reply.getToolCalls().size();
        inputTokens += reply.getInputTokens();
        outputTokens += reply.getOutputTokens();
        cacheReadTokens += reply.getCacheReadTokens();
        cacheWriteTokens += reply.getCacheWriteTokens();
        if (reply.getModelId() != null) {
            modelId = reply.getModelId();
        }
        return reply;
    }

    /**
     * @return true if a model call returned a reply, whose tokens are billed
     */
    public boolean hasUsage() {
        return modelCalls > 0;
    }

    /**
     * @return the model of the last reply that named it, or null
     */
    public String getModelId() {
        return modelId;
    }

    public int getModelCalls() {
        return modelCalls;
    }

    public int getToolCalls() {
        return toolCalls;
    }

    public long getInputTokens() {
        return inputTokens;
    }

    public long getOutputTokens() {
        return outputTokens;
    }

    public long getCacheReadTokens() {
        return cacheReadTokens;
    }

    public long getCacheWriteTokens() {
        return cacheWriteTokens;
    }
}
