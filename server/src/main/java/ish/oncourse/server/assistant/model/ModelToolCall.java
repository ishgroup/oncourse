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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The AI model asks to call a tool with this input. The id pairs the call with its {@link ModelToolResult}.
 */
public final class ModelToolCall {

    private final String id;
    private final String name;
    private final Map<String, Object> input;

    public ModelToolCall(String id, String name, Map<String, Object> input) {
        this.id = Objects.requireNonNull(id);
        this.name = Objects.requireNonNull(name);
        this.input = input == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(input));
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Map<String, Object> getInput() {
        return input;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ModelToolCall)) {
            return false;
        }
        ModelToolCall that = (ModelToolCall) o;
        return id.equals(that.id) && name.equals(that.name) && input.equals(that.input);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, input);
    }

    @Override
    public String toString() {
        // the input may quote the user's text, keep it out of logs
        return "ModelToolCall{" + id + ", " + name + "}";
    }
}
