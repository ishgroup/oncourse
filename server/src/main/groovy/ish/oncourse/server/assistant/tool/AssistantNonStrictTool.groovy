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
 * A tool that isn't a propose tool, yet isn't strict either: Bedrock doesn't hold its input to the schema, so it adds
 * nothing to the compiled grammar of a request, which is near Bedrock's limit (SST-264, F13; see
 * {@link AssistantToolRegistry#definition}). Its {@link AssistantTool#invalidInput} checks every value of any JSON the
 * model may send, and never throws.
 */
@CompileStatic
interface AssistantNonStrictTool extends AssistantTool {
}
