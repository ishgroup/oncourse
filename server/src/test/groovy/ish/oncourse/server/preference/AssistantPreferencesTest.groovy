/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.preference

import com.google.inject.AbstractModule
import com.google.inject.Guice
import groovy.transform.CompileStatic
import ish.common.types.Mask
import ish.math.context.MoneyContext
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.v1.function.PreferenceFunctions
import ish.oncourse.server.api.v1.model.PreferenceEnumDTO
import ish.oncourse.server.api.v1.model.SystemPreferenceDTO
import ish.oncourse.server.api.v1.model.UserPreferenceDTO
import ish.oncourse.server.api.v1.service.impl.PreferenceApiImpl
import ish.oncourse.server.api.v1.service.impl.UserPreferenceApiImpl
import ish.oncourse.server.assistant.AssistantRolePermissions
import ish.oncourse.server.cayenne.Preference
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.integration.EventService
import ish.oncourse.server.integration.PluginsPrefsService
import ish.oncourse.server.license.LicenseService
import ish.oncourse.server.localization.logo.LogoService
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.services.ISchedulerService
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.server.services.TransactionLockedService
import org.apache.cayenne.CayenneRuntimeException
import org.apache.cayenne.configuration.server.ServerRuntime
import org.apache.cayenne.tx.TransactionalOperation
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable
import org.mockito.invocation.InvocationOnMock
import org.mockito.stubbing.Answer

import javax.ws.rs.ClientErrorException

import static ish.persistence.Preferences.ASSISTANT_ADMIN_ONLY
import static ish.persistence.Preferences.ASSISTANT_ENABLED
import static ish.persistence.Preferences.ASSISTANT_STUDENT_DATA_ALLOWED
import static org.mockito.ArgumentMatchers.any
import static org.mockito.Mockito.mock
import static org.mockito.Mockito.verifyZeroInteractions
import static org.mockito.Mockito.when

@CompileStatic
class AssistantPreferencesTest {

    private static final String AVAILABLE = PreferenceEnumDTO.ONCOURSE_ASSISTANT_AVAILABLE.toString()

    /**
     * Keeps college preferences in a map instead of the Preference table. A missing key reads as null, like a missing row.
     */
    static class InMemoryPreferenceController extends PreferenceController {

        final Map<String, String> values = [:]

        InMemoryPreferenceController() {
            this(new EventService())
        }

        InMemoryPreferenceController(EventService events) {
            super(mock(ICayenneService), mock(ISystemUserService), mock(LicenseService), mock(PluginsPrefsService), mock(ISchedulerService), events)
        }

        @Override
        protected String getValue(String key, boolean isUserPref) {
            return values[key]
        }

        @Override
        protected void setValue(String key, boolean isUserPref, String value) {
            values[key] = value
        }

        @Override
        Preference getPreference(String key, boolean isUserPref) {
            return null
        }

        @Override
        void rollbackChanges() {
            // values are stored straight away, nothing to roll back
        }
    }

    private InMemoryPreferenceController controller = new InMemoryPreferenceController()

    // the users' roles, for the assistant's access key
    private AssistantRolePermissions roles = new AssistantRolePermissions()

    @Test
    void missingPreferencesReadAsDefaults() {
        Assertions.assertFalse(controller.assistantEnabled)
        Assertions.assertTrue(controller.assistantAdminOnly)
        Assertions.assertFalse(controller.assistantStudentDataAllowed)

        // values returned by GET /preference
        Assertions.assertEquals('false', PreferenceFunctions.toString(ASSISTANT_ENABLED, controller))
        Assertions.assertEquals('true', PreferenceFunctions.toString(ASSISTANT_ADMIN_ONLY, controller))
        Assertions.assertEquals('false', PreferenceFunctions.toString(ASSISTANT_STUDENT_DATA_ALLOWED, controller))
    }

    @Test
    void preferencesWithoutValueReadAsDefaults() {
        controller.values[ASSISTANT_ENABLED] = (String) null
        controller.values[ASSISTANT_ADMIN_ONLY] = ''
        controller.values[ASSISTANT_STUDENT_DATA_ALLOWED] = (String) null

        Assertions.assertFalse(controller.assistantEnabled)
        Assertions.assertTrue(controller.assistantAdminOnly)
        Assertions.assertFalse(controller.assistantStudentDataAllowed)
    }

    @Test
    void preferenceApiSavesSettingsAsBooleans() {
        PreferenceApiImpl api = preferenceApi()

        [ASSISTANT_ENABLED, ASSISTANT_ADMIN_ONLY, ASSISTANT_STUDENT_DATA_ALLOWED].each { String key ->
            ['true': 'true', 'FALSE': 'false', ' false ': 'false', ' TRUE ': 'true'].each { String valueString, String stored ->
                api.update([new SystemPreferenceDTO(uniqueKey: key, valueString: valueString)])
                Assertions.assertEquals(stored, controller.values[key])
                Assertions.assertEquals([stored], api.get(key)*.valueString)
            }
        }
    }

    @Test
    void preferenceApiRejectsOtherValues() {
        PreferenceApiImpl api = preferenceApi()

        [ASSISTANT_ENABLED, ASSISTANT_ADMIN_ONLY, ASSISTANT_STUDENT_DATA_ALLOWED].each { String key ->
            ['yes', '1', 'on'].each { String valueString ->
                ClientErrorException e = Assertions.assertThrows(ClientErrorException, {
                    api.update([new SystemPreferenceDTO(uniqueKey: key, valueString: valueString)])
                } as Executable)
                Assertions.assertEquals(400, e.response.status)
                Assertions.assertFalse(controller.values.containsKey(key))
            }
        }

        // a saved value stays as it was
        api.update([new SystemPreferenceDTO(uniqueKey: ASSISTANT_ENABLED, valueString: 'true')])
        Assertions.assertThrows(ClientErrorException, {
            api.update([new SystemPreferenceDTO(uniqueKey: ASSISTANT_ENABLED, valueString: 'yes')])
        } as Executable)
        Assertions.assertEquals('true', controller.values[ASSISTANT_ENABLED])
        Assertions.assertEquals(['true'], api.get(ASSISTANT_ENABLED)*.valueString)
    }

    @Test
    void preferenceApiRejectsOtherValuesWrappedMoreThanOnce() {
        ClientErrorException e = Assertions.assertThrows(ClientErrorException, {
            preferenceApi(3).update([new SystemPreferenceDTO(uniqueKey: ASSISTANT_ENABLED, valueString: 'yes')])
        } as Executable)

        Assertions.assertEquals(400, e.response.status)
        Assertions.assertFalse(controller.values.containsKey(ASSISTANT_ENABLED))
    }

    @Test
    void preferenceApiStoresNoValueForBlankSettings() {
        PreferenceApiImpl api = preferenceApi()

        ['', '  ', null].each { String valueString ->
            api.update([new SystemPreferenceDTO(uniqueKey: ASSISTANT_ADMIN_ONLY, valueString: 'false')])
            Assertions.assertFalse(controller.assistantAdminOnly)

            // a blank value removes the saved one, so the assistant stays restricted to admins by default
            api.update([new SystemPreferenceDTO(uniqueKey: ASSISTANT_ADMIN_ONLY, valueString: valueString)])
            Assertions.assertNull(controller.values[ASSISTANT_ADMIN_ONLY])
            Assertions.assertTrue(controller.assistantAdminOnly)
            Assertions.assertEquals(['true'], api.get(ASSISTANT_ADMIN_ONLY)*.valueString)
        }
    }

    @Test
    void settingsAcceptBooleansAndStrings() {
        [ASSISTANT_ENABLED, ASSISTANT_ADMIN_ONLY, ASSISTANT_STUDENT_DATA_ALLOWED].each { String key ->
            controller.setValueForKey(key, Boolean.TRUE)
            Assertions.assertEquals('true', controller.values[key])

            controller.setValueForKey(key, 'false')
            Assertions.assertEquals('false', controller.values[key])

            controller.setValueForKey(key, ' TRUE ')
            Assertions.assertEquals('true', controller.values[key])
        }
    }

    @Test
    void settingsWithoutValueReadAsDefaults() {
        controller.setAssistantEnabled(true)
        controller.setAssistantAdminOnly(false)
        controller.setAssistantStudentDataAllowed(true)

        controller.setValueForKey(ASSISTANT_ENABLED, null)
        controller.setValueForKey(ASSISTANT_ADMIN_ONLY, null)
        controller.setValueForKey(ASSISTANT_STUDENT_DATA_ALLOWED, '')

        Assertions.assertFalse(controller.assistantEnabled)
        Assertions.assertTrue(controller.assistantAdminOnly)
        Assertions.assertFalse(controller.assistantStudentDataAllowed)
    }

    @Test
    void settingsRejectOtherValues() {
        [ASSISTANT_ENABLED, ASSISTANT_ADMIN_ONLY, ASSISTANT_STUDENT_DATA_ALLOWED].each { String key ->
            [(Object) 'yes', (Object) 1].each { Object value ->
                Assertions.assertThrows(IllegalArgumentException, {
                    controller.setValueForKey(key, value)
                } as Executable)
            }
            Assertions.assertFalse(controller.values.containsKey(key))
        }
    }

    @Test
    void disabledAssistantIsNotAvailable() {
        controller.setAssistantAdminOnly(false)

        Assertions.assertFalse(controller.isAssistantAvailableTo(true))
        Assertions.assertFalse(controller.isAssistantAvailableTo(false))
    }

    @Test
    void adminOnlyAssistantIsAvailableToAdminsOnly() {
        controller.setAssistantEnabled(true)

        Assertions.assertTrue(controller.isAssistantAvailableTo(true))
        Assertions.assertFalse(controller.isAssistantAvailableTo(false))
    }

    @Test
    void assistantForAllUsersIsAvailableToEveryone() {
        controller.setAssistantEnabled(true)
        controller.setAssistantAdminOnly(false)

        Assertions.assertTrue(controller.isAssistantAvailableTo(true))
        Assertions.assertTrue(controller.isAssistantAvailableTo(false))
    }

    @Test
    void userPreferenceApiReturnsAvailabilityForCurrentUser() {
        controller.setAssistantEnabled(true)

        Assertions.assertEquals([(AVAILABLE): 'false'], userPreferenceApi(user(false)).get(AVAILABLE))
        Assertions.assertEquals([(AVAILABLE): 'true'], userPreferenceApi(user(true)).get(AVAILABLE))

        controller.setAssistantAdminOnly(false)
        Assertions.assertEquals([(AVAILABLE): 'true'], userPreferenceApi(user(false)).get(AVAILABLE))

        controller.setAssistantEnabled(false)
        Assertions.assertEquals([(AVAILABLE): 'false'], userPreferenceApi(user(true)).get(AVAILABLE))
    }

    /**
     * Open to all users, the button shows to a user whose role has View or Edit on the assistant, not Hide.
     */
    @Test
    void userPreferenceApiReturnsAvailabilityForTheUsersRole() {
        controller.setAssistantEnabled(true)
        controller.setAssistantAdminOnly(false)

        roles.mask = Mask.VIEW
        Assertions.assertEquals([(AVAILABLE): 'true'], userPreferenceApi(user(false)).get(AVAILABLE))

        roles.mask = Mask.NONE
        Assertions.assertEquals([(AVAILABLE): 'false'], userPreferenceApi(user(false)).get(AVAILABLE))
        Assertions.assertEquals([(AVAILABLE): 'true'], userPreferenceApi(user(true)).get(AVAILABLE))
    }

    @Test
    void userPreferenceApiDoesNotChangeAvailability() {
        ICayenneService cayenneService = mock(ICayenneService)
        UserPreferenceApiImpl api = userPreferenceApi(user(false), cayenneService)

        ClientErrorException e = Assertions.assertThrows(ClientErrorException, {
            api.set(new UserPreferenceDTO(key: PreferenceEnumDTO.ONCOURSE_ASSISTANT_AVAILABLE, value: 'true'))
        } as Executable)

        Assertions.assertEquals(400, e.response.status)
        verifyZeroInteractions(cayenneService)
        Assertions.assertTrue(controller.values.isEmpty())
        Assertions.assertEquals([(AVAILABLE): 'false'], api.get(AVAILABLE))
    }

    private static SystemUser user(boolean isAdmin) {
        SystemUser user = new SystemUser()
        user.setIsAdmin(isAdmin)
        return user
    }

    /**
     * @param wraps how many times the transaction wraps an exception
     */
    private PreferenceApiImpl preferenceApi(int wraps = 1) {
        // POST /preference saves the settings in a transaction, which wraps exceptions the way Cayenne does
        ServerRuntime serverRuntime = mock(ServerRuntime)
        when(serverRuntime.performInTransaction(any(TransactionalOperation))).thenAnswer({ InvocationOnMock invocation ->
            try {
                return ((TransactionalOperation) invocation.getArgument(0)).perform()
            } catch (CayenneRuntimeException e) {
                throw e
            } catch (Exception e) {
                Throwable wrapped = e
                wraps.times { wrapped = new CayenneRuntimeException(wrapped) }
                throw wrapped
            }
        } as Answer)
        ICayenneService cayenneService = mock(ICayenneService)
        when(cayenneService.getServerRuntime()).thenReturn(serverRuntime)

        return Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(PreferenceController).toInstance(controller)
                bind(ICayenneService).toInstance(cayenneService)
                bind(ISystemUserService).toInstance(mock(ISystemUserService))
                bind(TransactionLockedService).toInstance(mock(TransactionLockedService))
                bind(MoneyContext).toInstance(mock(MoneyContext))
                bind(LogoService).toInstance(mock(LogoService))
            }
        }).getInstance(PreferenceApiImpl)
    }

    private UserPreferenceApiImpl userPreferenceApi(SystemUser currentUser, ICayenneService cayenneService = mock(ICayenneService)) {
        ISystemUserService userService = mock(ISystemUserService)
        when(userService.getCurrentUser()).thenReturn(currentUser)

        return Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(PreferenceController).toInstance(controller)
                bind(ISystemUserService).toInstance(userService)
                bind(ICayenneService).toInstance(cayenneService)
                bind(LicenseService).toInstance(mock(LicenseService))
                bind(IPermissionService).toInstance(roles)
            }
        }).getInstance(UserPreferenceApiImpl)
    }
}
