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
    AssistantToolRegistry(CountRecordsTool countRecords, LinkToRecordTool linkToRecord, PrefillScreenTool prefillScreen,
                          SearchHelpDocsTool searchHelpDocs, FindFreeRoomsTool findFreeRooms,
                          FindAvailableTutorsTool findAvailableTutors, SearchAuditLogTool searchAuditLog,
                          ReportFiguresTool reportFigures, ShowStepsTool showSteps, FilterListTool filterList,
                          CheckConflictsTool checkConflicts, StudentLookupTool studentLookup,
                          RefuseWithStepsTool refuseWithSteps, DraftMessageTool draftMessage) {
        this([countRecords as AssistantTool, linkToRecord as AssistantTool, prefillScreen as AssistantTool,
              searchHelpDocs as AssistantTool, findFreeRooms as AssistantTool, findAvailableTutors as AssistantTool,
              searchAuditLog as AssistantTool, reportFigures as AssistantTool, showSteps as AssistantTool,
              filterList as AssistantTool, checkConflicts as AssistantTool, studentLookup as AssistantTool,
              refuseWithSteps as AssistantTool, draftMessage as AssistantTool])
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
     * The same tools in every request, in a fixed order, so the prompt cache holds: they come before the system prompt
     * in the cached prefix. With Guidance only on, the tools that change records are still offered, and the executor
     * refuses them, as a different list of tools would miss the cache whenever the user toggles it.
     * <p>
     * The tools that return student data are offered only when the college allows the assistant to read student data:
     * a college setting that rarely changes, so the cache still holds. The executor refuses them too, should the model
     * call one anyway.
     *
     * @param studentDataAllowed true if the college allows the assistant to read student data
     * @return definitions of the tools of the pilot
     */
    List<ModelTool> definitions(boolean studentDataAllowed) {
        return tools.values()
                .findAll { AssistantTool it -> it.pilotAllowed && (studentDataAllowed || !it.returnsStudentData) }
                .collect { AssistantTool it -> definition(it) }
    }

    static ModelTool definition(AssistantTool tool) {
        // a strict schema: every property is required
        return new ModelTool(tool.name, tool.description, tool.inputProperties, new ArrayList<String>(tool.inputProperties.keySet()))
    }
}
