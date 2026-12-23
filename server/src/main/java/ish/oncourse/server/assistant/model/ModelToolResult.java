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

import java.util.Objects;

/**
 * What a tool call returned to the AI model, or why it failed or was refused.
 */
public final class ModelToolResult {

    private final String toolCallId;
    private final String content;
    private final boolean error;

    public ModelToolResult(String toolCallId, String content, boolean error) {
        this.toolCallId = Objects.requireNonNull(toolCallId);
        this.content = Objects.requireNonNull(content);
        this.error = error;
    }

    public String getToolCallId() {
        return toolCallId;
    }

    public String getContent() {
        return content;
    }

    /**
     * @return true if the call failed or was refused, so the content explains why
     */
    public boolean isError() {
        return error;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ModelToolResult)) {
            return false;
        }
        ModelToolResult that = (ModelToolResult) o;
        return error == that.error && toolCallId.equals(that.toolCallId) && content.equals(that.content);
    }

    @Override
    public int hashCode() {
        return Objects.hash(toolCallId, content, error);
    }

    @Override
    public String toString() {
        // the content may contain student data, keep it out of logs
        return "ModelToolResult{" + toolCallId + ", " + (error ? "error, " : "") + content.length() + " chars}";
    }
}
