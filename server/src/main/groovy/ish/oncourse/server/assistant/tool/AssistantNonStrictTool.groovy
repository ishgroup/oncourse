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
 * A tool that isn't a propose tool but isn't strict either: Bedrock doesn't hold its input to its schema, so that its
 * schema doesn't add to the grammar Bedrock compiles from the strict tools, which is near Bedrock's limit (SST-264,
 * F13). It checks all of its input itself in {@link AssistantTool#invalidInput}, as every tool does.
 */
@CompileStatic
interface AssistantNonStrictTool extends AssistantTool {
}
