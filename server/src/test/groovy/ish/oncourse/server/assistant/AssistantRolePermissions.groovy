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

package ish.oncourse.server.assistant

import groovy.transform.CompileStatic
import ish.common.types.KeyCode
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.permission.PermissionCheckingResult
import ish.oncourse.server.security.api.permission.RequiredAccess

import javax.servlet.http.HttpServletRequest
import javax.servlet.http.HttpServletResponse

/**
 * A permission service for tests that knows only the onCourse Assistant's access key: every user's role has
 * {@link #mask} for it, the default of the key until a test changes it. Admins can do anything, as on the server.
 */
@CompileStatic
class AssistantRolePermissions implements IPermissionService {

    int mask = KeyCode.ASSISTANT.defaultValueMask

    @Override
    boolean authorize(HttpServletRequest servletRequest, HttpServletResponse servletResponse) {
        throw new UnsupportedOperationException()
    }

    @Override
    PermissionCheckingResult hasAccess(String path, String method) {
        throw new UnsupportedOperationException()
    }

    @Override
    RequiredAccess requiredAccess(String path, String method) {
        throw new UnsupportedOperationException()
    }

    @Override
    boolean currentUserCan(KeyCode keyCode, int mask) {
        throw new UnsupportedOperationException()
    }

    @Override
    boolean userCan(SystemUser user, KeyCode keyCode, int wanted) {
        if (user == null || keyCode != KeyCode.ASSISTANT) {
            return false
        }
        return Boolean.TRUE == user.isAdmin || (mask & wanted) == wanted
    }
}
