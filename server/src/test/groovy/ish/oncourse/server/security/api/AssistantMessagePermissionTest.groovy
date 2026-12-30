/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.security.api

import com.google.inject.AbstractModule
import com.google.inject.Guice
import groovy.transform.CompileStatic
import ish.common.types.KeyCode
import ish.common.types.Mask
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.AssistantConversationStore
import ish.oncourse.server.assistant.AssistantRolePermissions
import ish.oncourse.server.preference.AssistantPreferencesTest
import ish.oncourse.server.services.ISystemUserService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

import javax.servlet.http.HttpServletRequest
import javax.servlet.http.HttpServletResponse
import javax.ws.rs.HttpMethod

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.never
import static org.mockito.Mockito.verify
import static org.mockito.Mockito.when

/**
 * The assistant message and conversation APIs are open to every logged-in user the onCourse Assistant is available to,
 * and the permission filter refuses everyone else with a JSON 403.
 */
@CompileStatic
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AssistantMessagePermissionTest {

    private static final String MESSAGE_PATH = '/a/v1/assistant/message'
    private static final String CONVERSATION_PATH = '/a/v1/assistant/conversation'
    private static final String FEEDBACK_PATH = '/a/v1/assistant/feedback'
    private static final String USAGE_PATH = '/a/v1/assistant/usage'
    // every request of the assistant API
    private static final List<List<String>> REQUESTS = [[MESSAGE_PATH, HttpMethod.POST],
                                                        [CONVERSATION_PATH, HttpMethod.GET],
                                                        [CONVERSATION_PATH, HttpMethod.DELETE],
                                                        [FEEDBACK_PATH, HttpMethod.POST]]

    private AssistantPreferencesPermissionTest.CurrentUserService userService = new AssistantPreferencesPermissionTest.CurrentUserService()

    private AssistantPreferencesTest.InMemoryPreferenceController preferences = new AssistantPreferencesTest.InMemoryPreferenceController()

    private AssistantConversationStore conversations = new AssistantConversationStore()

    // the users' roles, for the assistant's access key
    private AssistantRolePermissions roles = new AssistantRolePermissions()

    private IPermissionService permissionService

    @BeforeAll
    void createPermissionService() {
        // permissions of the real REST API, as configured in application.yml
        PermissionServiceFactory factory = new PermissionServiceFactory()
        factory.setApiPackage('ish.oncourse.server.api.v1.service')

        ISystemUserService users = userService
        PreferenceController controller = preferences
        AssistantConversationStore store = conversations
        IPermissionService rolePermissions = roles
        permissionService = factory.createPermissionService(Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ISystemUserService).toInstance(users)
                bind(PreferenceController).toInstance(controller)
                bind(AssistantConversationStore).toInstance(store)
                bind(IPermissionService).toInstance(rolePermissions)
            }
        }))
    }

    @BeforeEach
    void resetPreferences() {
        preferences.values.clear()
        roles.mask = KeyCode.ASSISTANT.defaultValueMask
    }

    @Test
    void adminCanSendWhenAssistantIsEnabled() {
        preferences.setAssistantEnabled(true)
        userService.currentUser.setIsAdmin(true)

        assertAllowed()
    }

    @Test
    void nonAdminCanSendWhenAssistantIsForAllUsers() {
        preferences.setAssistantEnabled(true)
        preferences.setAssistantAdminOnly(false)
        userService.currentUser.setIsAdmin(false)

        assertAllowed()
    }

    @Test
    void roleWithViewCanSendAndRoleWithHideCannot() {
        preferences.setAssistantEnabled(true)
        preferences.setAssistantAdminOnly(false)
        userService.currentUser.setIsAdmin(false)

        roles.mask = Mask.VIEW
        assertAllowed()

        roles.mask = Mask.NONE
        assertRefused()

        // admins whatever their role
        userService.currentUser.setIsAdmin(true)
        assertAllowed()
    }

    @Test
    void nonAdminCannotSendWhenAssistantIsForAdminsOnly() {
        preferences.setAssistantEnabled(true)
        userService.currentUser.setIsAdmin(false)

        assertRefused()
    }

    @Test
    void nobodyCanSendWhenAssistantIsDisabled() {
        preferences.setAssistantAdminOnly(false)

        [true, false].each { boolean isAdmin ->
            userService.currentUser.setIsAdmin(isAdmin)

            assertRefused()
        }
    }

    @Test
    void refusalDropsTheUsersConversations() {
        preferences.setAssistantEnabled(true)
        userService.currentUser.setIsAdmin(true)
        userService.currentUser.setId(7L)
        AssistantConversationStore.Conversation own = conversations.start(7L)
        conversations.save(own)
        AssistantConversationStore.Conversation other = conversations.start(8L)
        conversations.save(other)

        Assertions.assertTrue(permissionService.hasAccess(MESSAGE_PATH, HttpMethod.POST).isSuccessful())
        Assertions.assertSame(own, conversations.find(own.id, 7L))

        // the Admin toggle was turned off
        userService.currentUser.setIsAdmin(false)
        Assertions.assertFalse(permissionService.hasAccess(MESSAGE_PATH, HttpMethod.POST).isSuccessful())
        Assertions.assertNull(conversations.find(own.id, 7L))
        Assertions.assertSame(other, conversations.find(other.id, 8L))
    }

    @Test
    void usageAndFeedbackListAreForAdminsOnly() {
        // also when the assistant is off or open to all users
        [true, false].each { boolean enabled ->
            preferences.setAssistantEnabled(enabled)
            preferences.setAssistantAdminOnly(false)

            userService.currentUser.setIsAdmin(true)
            Assertions.assertTrue(permissionService.hasAccess(USAGE_PATH, HttpMethod.GET).isSuccessful())
            Assertions.assertTrue(permissionService.hasAccess(FEEDBACK_PATH, HttpMethod.GET).isSuccessful())

            userService.currentUser.setIsAdmin(false)
            Assertions.assertFalse(permissionService.hasAccess(USAGE_PATH, HttpMethod.GET).isSuccessful())
            Assertions.assertFalse(permissionService.hasAccess(FEEDBACK_PATH, HttpMethod.GET).isSuccessful())
        }
    }

    private void assertAllowed() {
        REQUESTS.each { List<String> it ->
            Assertions.assertTrue(permissionService.hasAccess(it[0], it[1]).isSuccessful(), it.toString())
            Assertions.assertTrue(authorize(it[0], it[1]), it.toString())
        }
    }

    private void assertRefused() {
        REQUESTS.each { List<String> it ->
            Assertions.assertFalse(permissionService.hasAccess(it[0], it[1]).isSuccessful(), it.toString())
            Assertions.assertFalse(authorize(it[0], it[1]), it.toString())
        }
    }

    private boolean authorize(String path, String method) {
        HttpServletRequest request = mock(HttpServletRequest)
        when(request.getRequestURI()).thenReturn(path)
        when(request.getMethod()).thenReturn(method)
        HttpServletResponse response = mock(HttpServletResponse)
        StringWriter body = new StringWriter()
        when(response.getWriter()).thenReturn(new PrintWriter(body))

        boolean authorized = permissionService.authorize(request, response)

        if (authorized) {
            verify(response, never()).setStatus(HttpServletResponse.SC_FORBIDDEN)
            Assertions.assertEquals('', body.toString())
        } else {
            // a JSON error the client shows, rather than the Jetty 403 page
            verify(response).setStatus(HttpServletResponse.SC_FORBIDDEN)
            verify(response).setContentType('application/json')
            Assertions.assertTrue(body.toString().contains('The onCourse Assistant is not available to you'), body.toString())
        }
        return authorized
    }
}
