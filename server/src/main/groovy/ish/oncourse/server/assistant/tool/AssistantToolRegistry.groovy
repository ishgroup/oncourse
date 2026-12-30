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
                          RefuseWithStepsTool refuseWithSteps, DraftMessageTool draftMessage,
                          PlanScheduleTool planSchedule, ProposeClassFeeTool proposeClassFee, ProposeSavedFilterTool proposeSavedFilter,
                          ProposeAutomationTool proposeAutomation, PrefillNewCourseTool prefillNewCourse,
                          PrefillNewEmailTemplateTool prefillNewEmailTemplate,
                          PrefillDuplicateClassesTool prefillDuplicateClasses, OfferChoicesTool offerChoices,
                          UndoLastChangeTool undoLastChange, CheckSideEffectsTool checkSideEffects,
                          UnderEnrolledClassesTool underEnrolledClasses, SuggestTutorsTool suggestTutors) {
        this([countRecords as AssistantTool, linkToRecord as AssistantTool, prefillScreen as AssistantTool,
              prefillNewCourse as AssistantTool, prefillNewEmailTemplate as AssistantTool,
              prefillDuplicateClasses as AssistantTool,
              searchHelpDocs as AssistantTool, findFreeRooms as AssistantTool, findAvailableTutors as AssistantTool,
              searchAuditLog as AssistantTool, reportFigures as AssistantTool, showSteps as AssistantTool,
              filterList as AssistantTool, checkConflicts as AssistantTool, studentLookup as AssistantTool,
              offerChoices as AssistantTool, refuseWithSteps as AssistantTool, draftMessage as AssistantTool,
              planSchedule as AssistantTool, proposeClassFee as AssistantTool,
              proposeSavedFilter as AssistantTool, proposeAutomation as AssistantTool, undoLastChange as AssistantTool,
              checkSideEffects as AssistantTool, underEnrolledClasses as AssistantTool, suggestTutors as AssistantTool])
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
     * @param studentDataAllowed true if the college allows the assistant to read student data
     * @return definitions of the tools offered with Guidance only off
     */
    List<ModelTool> definitions(boolean studentDataAllowed) {
        return definitions(false, studentDataAllowed)
    }

    /**
     * The same tools in every request, in a fixed order, so the prompt cache holds: they come before the system prompt
     * in the cached prefix. With Guidance only on, the tools that change records are still offered, and the executor
     * refuses them, as a different list of tools would miss the cache whenever the user toggles it. The tools that
     * propose changes are the exception: they aren't offered with Guidance only on, and the executor refuses them too.
     * <p>
     * The tools that return student data are offered only when the college allows the assistant to read student data:
     * a college setting that rarely changes, so the cache still holds. The executor refuses them too, should the model
     * call one anyway.
     *
     * @param guidanceOnly true if the user wants only guidance for this message
     * @param studentDataAllowed true if the college allows the assistant to read student data
     * @return definitions of the tools offered for the message
     */
    List<ModelTool> definitions(boolean guidanceOnly, boolean studentDataAllowed) {
        return tools.values()
                .findAll { AssistantTool it -> offered(it, guidanceOnly) && (studentDataAllowed || !it.returnsStudentData) }
                .collect { AssistantTool it -> definition(it) }
    }

    /**
     * @return true if a tool that proposes changes is offered for a message
     */
    boolean offersProposals(boolean guidanceOnly) {
        return tools.values().any { AssistantTool it -> it.kind == AssistantToolKind.PROPOSE && offered(it, guidanceOnly) }
    }

    /**
     * Whether the model is offered the tool, and so may call it: a tool of the pilot (a propose tool only while the
     * server allows data changes), and not a propose tool with Guidance only on.
     */
    static boolean offered(AssistantTool tool, boolean guidanceOnly) {
        return tool.pilotAllowed && !(guidanceOnly && tool.kind == AssistantToolKind.PROPOSE)
    }

    /**
     * Every property is required and there are no others. Every tool but the propose tools is strict: Bedrock
     * constrains its input to the schema. Bedrock compiles the strict schemas of a request into one grammar and refuses
     * the request when it is too large ("The compiled grammar is too large", HTTP 400). With every tool strict, data
     * changes on, it was. On the eval profile the 14 tools offered with data changes off compiled, and still did with
     * propose_class_fee or propose_saved_filter strict as well, but not with propose_automation, nor with all 16 but it
     * (SST-264, docs/security/SST-264-automation-review.md, F13): a new strict tool may go over the limit. The propose
     * tools check all of their input themselves, as every tool does; a propose tool only proposes a card. A tool added
     * since that isn't a propose tool is kept out of the grammar the same way: an {@link AssistantNonStrictTool}, e.g.
     * the prefill tools ({@link AssistantPrefillTool}), offer_choices, plan_schedule, list_under_enrolled_classes and
     * suggest_tutors, which check the shape of all of their input themselves.
     */
    static ModelTool definition(AssistantTool tool) {
        return new ModelTool(tool.name, tool.description, tool.inputProperties, new ArrayList<String>(tool.inputProperties.keySet()),
                strict(tool))
    }

    /**
              offerChoices as AssistantTool, refuseWithSteps as AssistantTool, draftMessage as AssistantTool,
              planSchedule as AssistantTool, proposeClassFee as AssistantTool,
              proposeSavedFilter as AssistantTool, proposeAutomation as AssistantTool])
     */
    static boolean strict(AssistantTool tool) {
        return tool.kind != AssistantToolKind.PROPOSE && !(tool instanceof AssistantNonStrictTool)
    }
}
