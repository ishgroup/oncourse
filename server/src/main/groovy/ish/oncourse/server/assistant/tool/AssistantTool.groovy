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

import groovy.transform.CompileStatic

/**
 * A tool the onCourse Assistant's AI model can call. A tool does what one REST API operation does, as the current
 * user: {@link AssistantToolExecutor} runs it only when the user's permissions allow that operation and the
 * assistant's deny-list doesn't refuse it.
 */
@CompileStatic
interface AssistantTool {

    /**
     * @return name the model calls the tool by, e.g. count_records
     */
    String getName()

    /**
     * @return what the tool does and how to use it, for the model
     */
    String getDescription()

    /**
     * @return JSON schemas of the input properties by name. The model must give all of them, and no others
     */
    Map<String, Object> getInputProperties()

    AssistantToolKind getKind()

    /**
     * @return path of the REST API operation the tool does, without /a, e.g. /v1/list/count
     */
    String getApiPath()

    /**
     * @return HTTP method of the REST API operation, e.g. GET
     */
    String getHttpMethod()

    /**
     * @return true if the result holds personal data of students or other contacts. Such results go to the model
     * only when the college allows the assistant to read student data
     */
    boolean isReturnsStudentData()

    /**
     * Tells what data this valid input reads beyond the API operation, e.g. the records an AQL search goes through,
     * so the executor can refuse deny-listed data, data it can't check, and student data the college doesn't allow.
     * Called only after the permission check of the API operation, as reading the input may look up records, e.g. the
     * tags and custom fields an AQL search names.
     *
     * @return the data the call reads, or {@link ToolDataAccess#NONE}
     */
    ToolDataAccess dataAccess(Map<String, Object> input)

    /**
     * @return true if the tool is available in the pilot
     */
    boolean isPilotAllowed()

    /**
     * Checks the input before the permission checks, so the model can correct a wrong call (e.g. an unknown entity)
     * rather than take it for a refusal.
     *
     * @return what is wrong with the input, for the model, or null if it is valid. It goes to the model as it is, so it
     * must not quote the input
     */
    String invalidInput(Map<String, Object> input)

    /**
     * @return query parameters of the REST API operation for this valid input that its permission depends on,
     * e.g. entity=CourseClass
     */
    Map<String, String> apiQuery(Map<String, Object> input)

    /**
     * Does the operation as the current user. Called only after the permission checks.
     *
     * @return result for the model, made of maps, lists, strings, numbers and booleans
     * @throws AssistantToolException if the input is invalid
     */
    Object run(Map<String, Object> input) throws AssistantToolException
}
