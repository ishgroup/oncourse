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
import ish.common.types.KeyCode
import ish.common.types.Mask
import ish.oncourse.server.security.api.permission.RequiredAccess

/**
 * Who can do what the onCourse Assistant refused: the access right of the REST API operation, named as in
 * Preferences > Security > User roles, and the roles of the college that have it. Users with the Admin toggle on can
 * always do it.
 */
@CompileStatic
final class AssistantAccessRight {

    // the rights a role sets for an access key
    private static final int RIGHTS = Mask.VIEW | Mask.PRINT | Mask.EDIT | Mask.CREATE | Mask.DELETE

    private static final Map<Integer, String> RIGHT_NAMES = [
            (Mask.VIEW)  : 'View',
            (Mask.PRINT) : 'Print',
            (Mask.EDIT)  : 'Edit',
            (Mask.CREATE): 'Create',
            (Mask.DELETE): 'Delete',
    ] as Map<Integer, String>

    /**
     * The access right as the user roles screen names it, e.g. "Payment out: Create" or "Export AVETMISS", or null
     * when no access right allows it: only users with the Admin toggle on can do it
     */
    final String name

    /**
     * Names of the roles that have the access right, in alphabetical order; empty when none has it or they couldn't
     * be read
     */
    final List<String> roles

    /**
     * False when the access right or the roles couldn't be read
     */
    final boolean rolesKnown

    AssistantAccessRight(String name, List<String> roles, boolean rolesKnown) {
        this.name = name
        this.roles = Collections.unmodifiableList(roles == null ? new ArrayList<String>() : new ArrayList<String>(roles))
        this.rolesKnown = rolesKnown
    }

    /**
     * @return what only users with the Admin toggle on can do
     */
    static AssistantAccessRight adminOnly() {
        return new AssistantAccessRight(null, [], true)
    }

    /**
     * @return who can do it when the access right couldn't be read
     */
    static AssistantAccessRight unknown() {
        return new AssistantAccessRight(null, [], false)
    }

    boolean isAdminOnly() {
        return name == null && rolesKnown
    }

    static final String KNOWN = 'known'
    static final String ROLES_UNKNOWN = 'roles_unknown'
    static final String ADMIN_ONLY = 'admin_only'
    static final String UNKNOWN = 'unknown'

    /**
     * @return what is known about who can do it: {@link #KNOWN}, {@link #ROLES_UNKNOWN}, {@link #ADMIN_ONLY} or
     * {@link #UNKNOWN}
     */
    String getStatus() {
        if (name == null) {
            return rolesKnown ? ADMIN_ONLY : UNKNOWN
        }
        return rolesKnown ? KNOWN : ROLES_UNKNOWN
    }

    /**
     * @return a sentence for the model naming the access right and the roles that have it
     */
    String describe() {
        if (adminOnly) {
            return 'No access right of a role allows it: only users with the Admin toggle on can do it.'
        }
        if (name == null) {
            return 'An administrator can tell which roles can do it. Users with the Admin toggle on can do it.'
        }
        if (!rolesKnown) {
            return "It needs the ${name} access right in the user's role; an administrator can tell which roles have it. " +
                    'Users with the Admin toggle on can do it too.'
        }
        if (roles.empty) {
            return "It needs the ${name} access right, which no role has yet: an administrator can add it to a role " +
                    'in Preferences > Security > User roles. Users with the Admin toggle on can do it too.'
        }
        return "It needs the ${name} access right. Roles that have it: ${roles.join(', ')}. Users with the Admin " +
                'toggle on can do it too.'
    }

    /**
     * Names the access right as the user roles screen shows it: the access key, with the right ticked for it. A key
     * whose other rights are always allowed shows as one checkbox, named by the key alone, e.g. "Export AVETMISS".
     */
    static String name(RequiredAccess access) {
        KeyCode key = access.keyCode
        int always = key.alwaysAllowedMask & RIGHTS
        boolean checkbox = (always & access.mask) == 0 && ((always | access.mask) & RIGHTS) == RIGHTS
        if (checkbox) {
            return key.displayName
        }
        List<String> rights = RIGHT_NAMES.findAll { Integer bit, String right -> (access.mask & bit) != 0 }.values().toList()
        return rights ? "${key.displayName}: ${rights.join(', ')}".toString() : key.displayName
    }
}
