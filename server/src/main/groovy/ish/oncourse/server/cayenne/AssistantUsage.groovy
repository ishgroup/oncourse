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

package ish.oncourse.server.cayenne

import ish.oncourse.server.cayenne.glue._AssistantUsage

/**
 * Usage of the onCourse Assistant's AI model for one message of a user: the model, the tokens and the estimated cost
 * of all model calls of the message, its tool loop included. It is the reply's id for feedback.
 */
class AssistantUsage extends _AssistantUsage {

	@Override
	boolean isAuditAllowed() {
		return false
	}
}
