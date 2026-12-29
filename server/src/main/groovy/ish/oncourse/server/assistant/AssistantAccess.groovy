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

import com.google.inject.Inject
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.common.types.KeyCode
import ish.common.types.Mask
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService

/**
 * What a user may do with the onCourse Assistant. The college turns it on or off and opens it to admins only or to
 * all users in Preferences > onCourse Assistant. Open to all users, each user's role sets their level in
 * Security > User roles ({@link KeyCode#ASSISTANT}): Hide, View or Edit. Users with the Admin toggle on always have
 * Edit. Whatever the level, the assistant acts only within the user's other access rights.
 */
@Singleton
@CompileStatic
class AssistantAccess {

    static final String VIEW_ONLY_MSG = 'Your role lets you use the onCourse Assistant to look things up, not to make ' +
            'changes. An administrator can give your role Edit on onCourse Assistant in Security > User roles.'

    /**
     * The level of a user.
     */
    static enum Level {
        /**
         * No assistant: no button, and its API refuses the user.
         */
        NONE,
        /**
         * Lookups, links and guidance: the assistant proposes no changes, and the user can't confirm or undo one.
         */
        VIEW,
        /**
         * Also proposals of changes to confirm on a review card, while the server allows data changes
         * (onCourse.yml assistant.dataChanges).
         */
        EDIT

        boolean isAvailable() {
            return this != NONE
        }

        boolean isMayPropose() {
            return this == EDIT
        }
    }

    private final PreferenceController preferenceController
    // null: every role has the default level of the access key
    private final IPermissionService permissionService

    @Inject
    AssistantAccess(PreferenceController preferenceController, IPermissionService permissionService) {
        this.preferenceController = preferenceController
        this.permissionService = permissionService
    }

    /**
     * The access of the college's settings and the Admin toggle, with every role at the default level of the access
     * key, as if no role had changed it: for services built by hand, e.g. in tests. The server's own services check
     * the roles.
     */
    static AssistantAccess withDefaultRoles(PreferenceController preferenceController) {
        return new AssistantAccess(preferenceController, null)
    }

    /**
     * @return the user's level, none for no user
     */
    Level levelOf(SystemUser user) {
        if (user == null) {
            return Level.NONE
        }
        boolean admin = Boolean.TRUE == user.isAdmin
        if (!preferenceController.isAssistantAvailableTo(admin)) {
            return Level.NONE
        }
        if (admin) {
            return Level.EDIT
        }
        if (roleCan(user, Mask.EDIT)) {
            return Level.EDIT
        }
        return roleCan(user, Mask.VIEW) ? Level.VIEW : Level.NONE
    }

    /**
     * @return true if the assistant is available to the user
     */
    boolean isAvailableTo(SystemUser user) {
        return levelOf(user).available
    }

    private boolean roleCan(SystemUser user, int mask) {
        if (permissionService == null) {
            return (KeyCode.ASSISTANT.defaultValueMask & mask) == mask
        }
        return permissionService.userCan(user, KeyCode.ASSISTANT, mask)
    }
}
