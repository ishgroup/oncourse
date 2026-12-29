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
import ish.common.types.Mask
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.preference.AssistantPreferencesTest
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import static ish.oncourse.server.assistant.AssistantAccess.Level.EDIT
import static ish.oncourse.server.assistant.AssistantAccess.Level.NONE
import static ish.oncourse.server.assistant.AssistantAccess.Level.VIEW

/**
 * The college turns the onCourse Assistant on and opens it to admins only or to all users; open to all users, the
 * user's role sets their level in Security > User roles. Admins always have Edit.
 */
@CompileStatic
class AssistantAccessTest {

    private AssistantPreferencesTest.InMemoryPreferenceController preferences = new AssistantPreferencesTest.InMemoryPreferenceController()
    private AssistantRolePermissions roles = new AssistantRolePermissions()
    private AssistantAccess access = new AssistantAccess(preferences, roles)

    @BeforeEach
    void turnOn() {
        preferences.setAssistantEnabled(true)
        preferences.setAssistantAdminOnly(false)
    }

    @Test
    void accessKeyHasHideViewAndEditWithEditByDefault() {
        Assertions.assertEquals(116, KeyCode.ASSISTANT.databaseValue)
        Assertions.assertEquals('onCourse Assistant', KeyCode.ASSISTANT.displayName)
        Assertions.assertEquals(Mask.NONE, KeyCode.ASSISTANT.alwaysAllowedMask)
        Assertions.assertEquals(Mask.PRINT | Mask.CREATE | Mask.DELETE, KeyCode.ASSISTANT.neverAllowedMask)
        // roles saved before the setting existed keep what all users had: proposals too
        Assertions.assertEquals(Mask.VIEW | Mask.EDIT, KeyCode.ASSISTANT.defaultValueMask)
    }

    @Test
    void roleSetsTheLevelWhenOpenToAllUsers() {
        Assertions.assertEquals(EDIT, access.levelOf(user(false)))

        roles.mask = Mask.VIEW
        Assertions.assertEquals(VIEW, access.levelOf(user(false)))
        Assertions.assertTrue(access.isAvailableTo(user(false)))
        Assertions.assertFalse(access.levelOf(user(false)).mayPropose)

        roles.mask = Mask.NONE
        Assertions.assertEquals(NONE, access.levelOf(user(false)))
        Assertions.assertFalse(access.isAvailableTo(user(false)))
    }

    @Test
    void adminsAlwaysHaveEdit() {
        roles.mask = Mask.NONE

        Assertions.assertEquals(EDIT, access.levelOf(user(true)))
        preferences.setAssistantAdminOnly(true)
        Assertions.assertEquals(EDIT, access.levelOf(user(true)))
    }

    @Test
    void adminsOnlyOverridesTheRoles() {
        preferences.setAssistantAdminOnly(true)

        [Mask.NONE, Mask.VIEW, Mask.VIEW | Mask.EDIT].each { int mask ->
            roles.mask = mask
            Assertions.assertEquals(NONE, access.levelOf(user(false)))
        }
    }

    @Test
    void nobodyHasItWhenTurnedOff() {
        preferences.setAssistantEnabled(false)

        Assertions.assertEquals(NONE, access.levelOf(user(true)))
        Assertions.assertEquals(NONE, access.levelOf(user(false)))
    }

    @Test
    void noUserHasNone() {
        Assertions.assertEquals(NONE, access.levelOf(null))
        Assertions.assertFalse(access.isAvailableTo(null))
    }

    @Test
    void withDefaultRolesEveryRoleHasTheDefaultLevel() {
        AssistantAccess byDefault = AssistantAccess.withDefaultRoles(preferences)

        Assertions.assertEquals(EDIT, byDefault.levelOf(user(false)))
        preferences.setAssistantAdminOnly(true)
        Assertions.assertEquals(NONE, byDefault.levelOf(user(false)))
        Assertions.assertEquals(EDIT, byDefault.levelOf(user(true)))
    }

    private static SystemUser user(boolean isAdmin) {
        SystemUser user = new SystemUser()
        user.setIsAdmin(isAdmin)
        return user
    }
}
