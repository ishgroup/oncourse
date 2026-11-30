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

package ish.oncourse.server.assistant.tool

import com.google.inject.Inject
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.model.ModelTool

/**
 * The tools of the onCourse Assistant, and which of them the AI model is offered.
 */
@Singleton
@CompileStatic
class AssistantToolRegistry {

    private final Map<String, AssistantTool> tools = new LinkedHashMap<>()

    @Inject
    AssistantToolRegistry(CountRecordsTool countRecords) {
        this([countRecords as AssistantTool])
    }

    AssistantToolRegistry(List<AssistantTool> tools) {
        for (AssistantTool tool : tools) {
            if (this.tools.put(tool.name, tool) != null) {
                throw new IllegalArgumentException("Two onCourse Assistant tools are called ${tool.name}")
            }
        }
    }

    List<AssistantTool> getTools() {
        return new ArrayList<AssistantTool>(tools.values())
    }

    /**
     * @return the tool with this name, or null
     */
    AssistantTool find(String name) {
        return name == null ? null : tools.get(name)
    }

    /**
     * @param guidanceOnly true if only tools that don't change records may be used
     * @return true if the model may use the tool
     */
    static boolean isAvailable(AssistantTool tool, boolean guidanceOnly) {
        return tool.pilotAllowed && (!guidanceOnly || tool.kind.allowedInGuidanceOnly)
    }

    /**
     * @return definitions of the tools the model may use, in a fixed order, so the prompt cache holds
     */
    List<ModelTool> definitions(boolean guidanceOnly) {
        return tools.values().findAll { AssistantTool it -> isAvailable(it, guidanceOnly) }.collect { AssistantTool it -> definition(it) }
    }

    static ModelTool definition(AssistantTool tool) {
        // a strict schema: every property is required
        return new ModelTool(tool.name, tool.description, tool.inputProperties, new ArrayList<String>(tool.inputProperties.keySet()))
    }
}
