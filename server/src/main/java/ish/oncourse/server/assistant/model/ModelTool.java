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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A tool the AI model may call: its name, what it does and the JSON schema of its input, an object with the
 * properties and the required ones. The input has no other properties. A strict tool's input is constrained to the
 * schema by the model's provider; any other tool's input only follows it as asked, and the tool checks it (as every
 * tool does: strict schemas are no security control).
 */
public final class ModelTool {

    private final String name;
    private final String description;
    private final Map<String, Object> properties;
    private final List<String> required;
    private final boolean strict;

    public ModelTool(String name, String description, Map<String, Object> properties, List<String> required) {
        this(name, description, properties, required, true);
    }

    public ModelTool(String name, String description, Map<String, Object> properties, List<String> required, boolean strict) {
        this.strict = strict;
        this.name = Objects.requireNonNull(name);
        this.description = Objects.requireNonNull(description);
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        this.required = Collections.unmodifiableList(new ArrayList<>(required));
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    /**
     * @return JSON schemas of the input properties by name
     */
    public Map<String, Object> getProperties() {
        return properties;
    }

    public List<String> getRequired() {
        return required;
    }

    /**
     * @return true if the provider constrains the input to the schema
     */
    public boolean isStrict() {
        return strict;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ModelTool)) {
            return false;
        }
        ModelTool that = (ModelTool) o;
        return name.equals(that.name) && description.equals(that.description)
                && properties.equals(that.properties) && required.equals(that.required) && strict == that.strict;
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, description, properties, required, strict);
    }

    @Override
    public String toString() {
        return "ModelTool{" + name + "}";
    }
}
