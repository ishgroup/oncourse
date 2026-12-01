/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.tool

import groovy.transform.CompileStatic

import javax.ws.rs.HttpMethod

/**
 * A tool for tests that returns a fixed result and counts its runs. By default it reads Rooms like count_records.
 */
@CompileStatic
class FakeTool implements AssistantTool {

    String name = 'fake_tool'
    String description = 'A tool for tests'
    Map<String, Object> inputProperties = [entity: [type: 'string']] as Map<String, Object>
    AssistantToolKind kind = AssistantToolKind.READ
    String apiPath = '/v1/list/count'
    String httpMethod = HttpMethod.GET
    boolean returnsStudentData = false
    boolean pilotAllowed = true
    Object result = [count: 1]
    // thrown by run as an AssistantToolException, if set
    String failure = null
    int runs = 0
    int inputReads = 0

    ToolDataAccess access = ToolDataAccess.NONE

    @Override
    String invalidInput(Map<String, Object> input) {
        return null
    }

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        inputReads++
        return access
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return input.containsKey('entity') ? [entity: input.get('entity') as String] : [:] as Map<String, String>
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        runs++
        if (failure != null) {
            throw new AssistantToolException(failure)
        }
        return result
    }
}
