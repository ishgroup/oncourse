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

import ish.oncourse.server.cayenne.glue._AssistantFeedback

/**
 * A user's thumbs up or down on a reply of the onCourse Assistant, with an optional comment.
 */
class AssistantFeedback extends _AssistantFeedback {

	@Override
	boolean isAuditAllowed() {
		return false
	}
}
