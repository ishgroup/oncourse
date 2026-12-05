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
 * A tool can't do the call, e.g. its input is invalid. The message goes back to the AI model, so the model can
 * correct the call: it is written by onCourse and must not quote record data.
 */
@CompileStatic
class AssistantToolException extends Exception {

    AssistantToolException(String message) {
        super(message)
    }
}
