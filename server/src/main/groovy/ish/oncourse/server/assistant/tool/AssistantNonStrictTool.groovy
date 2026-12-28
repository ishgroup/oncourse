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
 * A tool whose input Bedrock doesn't constrain to its schema ({@link AssistantToolRegistry#strict}): Bedrock compiles
 * the strict schemas of a request into one grammar, which is near its limit (SST-264, F13). Such a tool checks the
 * shape of all of its input itself in {@link #invalidInput}: types, required values and their sizes.
 */
@CompileStatic
interface AssistantNonStrictTool extends AssistantTool {
}
