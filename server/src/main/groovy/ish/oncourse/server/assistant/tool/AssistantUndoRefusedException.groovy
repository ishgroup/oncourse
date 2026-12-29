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
 * Thrown by {@link AssistantUndoableTool#undo} to refuse an undo, changing nothing, with the reason for the user, e.g.
 * the automation the change saved was enabled since. Undo's transaction rolls back, and the change set can't be undone
 * any more.
 */
@CompileStatic
class AssistantUndoRefusedException extends RuntimeException {

    AssistantUndoRefusedException(String reason) {
        super(reason, null, false, false)
    }
}
