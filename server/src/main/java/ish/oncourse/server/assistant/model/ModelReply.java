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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * The AI model's reply with its token usage: the answer, or tool calls the model waits the results of.
 */
public final class ModelReply {

    public static final String STOP_TOOL_USE = "tool_use";
    public static final String STOP_END_TURN = "end_turn";

    private final String text;
    private final String stopReason;
    private final String modelId;
    private final long inputTokens;
    private final long outputTokens;
    private final long cacheReadTokens;
    private final long cacheWriteTokens;
    private final List<ModelToolCall> toolCalls;
    private final Object providerContent;

    public ModelReply(String text) {
        this(text, null, 0, 0, 0, 0);
    }

    public ModelReply(String text, String stopReason, long inputTokens, long outputTokens,
                      long cacheReadTokens, long cacheWriteTokens) {
        this(text, stopReason, inputTokens, outputTokens, cacheReadTokens, cacheWriteTokens, Collections.emptyList(), null);
    }

    /**
     * @param toolCalls tools the model calls, empty when the reply is the answer
     * @param providerContent the reply as the provider returned it, which it gets back with the tool results, or null
     */
    public ModelReply(String text, String stopReason, long inputTokens, long outputTokens,
                      long cacheReadTokens, long cacheWriteTokens, List<ModelToolCall> toolCalls, Object providerContent) {
        this(text, stopReason, null, inputTokens, outputTokens, cacheReadTokens, cacheWriteTokens, toolCalls, providerContent);
    }

    /**
     * @param modelId the model that wrote the reply, its usage is priced by; null when unknown
     * @param toolCalls tools the model calls, empty when the reply is the answer
     * @param providerContent the reply as the provider returned it, which it gets back with the tool results, or null
     */
    public ModelReply(String text, String stopReason, String modelId, long inputTokens, long outputTokens,
                      long cacheReadTokens, long cacheWriteTokens, List<ModelToolCall> toolCalls, Object providerContent) {
        this.text = Objects.requireNonNull(text);
        this.stopReason = stopReason;
        this.modelId = modelId;
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.cacheReadTokens = cacheReadTokens;
        this.cacheWriteTokens = cacheWriteTokens;
        this.toolCalls = Collections.unmodifiableList(new ArrayList<>(toolCalls));
        this.providerContent = providerContent;
    }

    /**
     * A reply that calls tools, with what the model said before the calls.
     */
    public static ModelReply callingTools(String text, List<ModelToolCall> toolCalls) {
        return new ModelReply(text, STOP_TOOL_USE, 0, 0, 0, 0, toolCalls, null);
    }

    public String getText() {
        return text;
    }

    public String getStopReason() {
        return stopReason;
    }

    /**
     * @return the model that wrote the reply, or null when unknown
     */
    public String getModelId() {
        return modelId;
    }

    /**
     * @return input tokens neither read from nor written to the prompt cache
     */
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

    public List<ModelToolCall> getToolCalls() {
        return toolCalls;
    }

    public boolean hasToolCalls() {
        return !toolCalls.isEmpty();
    }

    public Object getProviderContent() {
        return providerContent;
    }
}
