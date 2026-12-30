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
 * One turn of a conversation with the AI model: text, an assistant turn that calls tools,
 * or a user turn that returns the results of those calls.
 */
public final class ModelMessage {

    public enum Role {
        USER, ASSISTANT
    }

    private final Role role;
    private final String text;
    private final List<ModelToolCall> toolCalls;
    private final List<ModelToolResult> toolResults;
    private final Object providerContent;
    private final Long replyId;
    private final List<String> suggestions;
    private final List<String> toolsRun;

    public ModelMessage(Role role, String text) {
        this(role, text, Collections.emptyList(), Collections.emptyList(), null);
    }

    private ModelMessage(Role role, String text, List<ModelToolCall> toolCalls, List<ModelToolResult> toolResults,
                         Object providerContent) {
        this(role, text, toolCalls, toolResults, providerContent, null);
    }

    private ModelMessage(Role role, String text, List<ModelToolCall> toolCalls, List<ModelToolResult> toolResults,
                         Object providerContent, Long replyId) {
        this(role, text, toolCalls, toolResults, providerContent, replyId, Collections.emptyList(), Collections.emptyList());
    }

    private ModelMessage(Role role, String text, List<ModelToolCall> toolCalls, List<ModelToolResult> toolResults,
                         Object providerContent, Long replyId, List<String> suggestions, List<String> toolsRun) {
        this.role = Objects.requireNonNull(role);
        this.text = Objects.requireNonNull(text);
        this.toolCalls = Collections.unmodifiableList(new ArrayList<>(toolCalls));
        this.toolResults = Collections.unmodifiableList(new ArrayList<>(toolResults));
        this.providerContent = providerContent;
        this.replyId = replyId;
        this.suggestions = Collections.unmodifiableList(new ArrayList<>(suggestions));
        this.toolsRun = Collections.unmodifiableList(new ArrayList<>(toolsRun));
    }

    public static ModelMessage user(String text) {
        return new ModelMessage(Role.USER, text);
    }

    public static ModelMessage assistant(String text) {
        return new ModelMessage(Role.ASSISTANT, text);
    }

    /**
     * The assistant's answer with the id of its recorded usage, which users rate it by.
     *
     * @param replyId the reply's id, or null when its usage wasn't recorded
     */
    public static ModelMessage assistant(String text, Long replyId) {
        return new ModelMessage(Role.ASSISTANT, text, Collections.emptyList(), Collections.emptyList(), null, replyId);
    }

    /**
     * The assistant's answer with the id of its recorded usage and the next steps it suggests.
     *
     * @param text the answer without its suggestions block
     * @param replyId the reply's id, or null when its usage wasn't recorded
     * @param suggestions the valid next steps the answer suggests, shown as chips under it
     */
    public static ModelMessage assistant(String text, Long replyId, List<String> suggestions) {
        return assistant(text, replyId, suggestions, Collections.emptyList());
    }

    /**
     * The assistant's answer with the id of its recorded usage, the next steps it suggests and the tools that ran for it.
     *
     * @param text the answer without its suggestions block
     * @param replyId the reply's id, or null when its usage wasn't recorded
     * @param suggestions the valid next steps the answer suggests, shown as chips under it
     * @param toolsRun names of the tools that ran for the answer, without the calls that failed or were refused
     */
    public static ModelMessage assistant(String text, Long replyId, List<String> suggestions, List<String> toolsRun) {
        return new ModelMessage(Role.ASSISTANT, text, Collections.emptyList(), Collections.emptyList(), null, replyId,
                suggestions, toolsRun);
    }

    /**
     * The model's reply that calls tools, to send back to the model with the results of the calls.
     */
    public static ModelMessage assistantCallingTools(ModelReply reply) {
        return new ModelMessage(Role.ASSISTANT, reply.getText(), reply.getToolCalls(), Collections.emptyList(),
                reply.getProviderContent());
    }

    /**
     * The results of the tool calls of the model's previous reply, in a user turn.
     */
    public static ModelMessage toolResults(List<ModelToolResult> results) {
        return new ModelMessage(Role.USER, "", Collections.emptyList(), results, null);
    }

    /**
     * This user turn, typed or with tool results, with a note after what it has: two user turns in a row aren't valid.
     */
    public ModelMessage withNote(String note) {
        return new ModelMessage(role, text.isEmpty() ? note : text + "\n\n" + note, toolCalls, toolResults, providerContent);
    }

    public Role getRole() {
        return role;
    }

    public String getText() {
        return text;
    }

    public List<ModelToolCall> getToolCalls() {
        return toolCalls;
    }

    public List<ModelToolResult> getToolResults() {
        return toolResults;
    }

    /**
     * @return the reply exactly as the model provider returned it, such as thinking blocks the provider must get back
     * with the tool results, or null
     */
    public Object getProviderContent() {
        return providerContent;
    }

    /**
     * @return id of the assistant's answer to rate it by, or null; not part of the message's equality
     */
    public Long getReplyId() {
        return replyId;
    }

    /**
     * @return the next steps an assistant's answer suggests, empty if none; not part of the message's equality
     */
    public List<String> getSuggestions() {
        return suggestions;
    }

    /**
     * @return names of the tools that ran for an assistant's answer, empty if none; not part of the message's equality
     */
    public List<String> getToolsRun() {
        return toolsRun;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ModelMessage)) {
            return false;
        }
        ModelMessage that = (ModelMessage) o;
        return role == that.role && text.equals(that.text)
                && toolCalls.equals(that.toolCalls) && toolResults.equals(that.toolResults);
    }

    @Override
    public int hashCode() {
        return Objects.hash(role, text, toolCalls, toolResults);
    }

    @Override
    public String toString() {
        // the text may contain student data, keep it out of logs
        return "ModelMessage{" + role + ", " + text.length() + " chars"
                + (toolCalls.isEmpty() ? "" : ", " + toolCalls.size() + " tool calls")
                + (toolResults.isEmpty() ? "" : ", " + toolResults.size() + " tool results") + "}";
    }
}
