package ish.oncourse.server

import groovy.transform.CompileStatic
import ish.common.types.SystemEventType
import ish.oncourse.common.SystemEvent
import ish.oncourse.server.cayenne.Preference
import ish.oncourse.server.integration.EventService
import ish.oncourse.server.integration.PluginsPrefsService
import ish.oncourse.server.license.LicenseService
import ish.oncourse.server.services.ISchedulerService
import ish.oncourse.server.services.ISystemUserService
import org.apache.cayenne.access.DataContext
import org.apache.cayenne.query.Select
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito

import java.util.function.Supplier

import static org.mockito.Matchers.any
import static org.mockito.Mockito.when

@CompileStatic
class PreferenceControllerTest {

    @Test
    void testSetValue() throws Exception {
        Preference preference = new Preference()
        PreferenceController preferenceController = initPreferenceController(preference)

        preferenceController.setValue("testKey", false, "testValue")
        Assertions.assertEquals("testValue", preference.getValueString())
    }

    @Test
    void testSetNotTrimmedValue() throws Exception {
        Preference preference = new Preference()
        PreferenceController preferenceController = initPreferenceController(preference)

        preferenceController.setValue("testKey", false, "  testValue  ")
        Assertions.assertEquals("testValue", preference.getValueString())
    }

    @Test
    void assistantSettingsEventWaitsForTheSaveToReturn() {
        EventService eventService = Mockito.mock(EventService)
        PreferenceController preferenceController = initPreferenceController(new Preference(), eventService)

        preferenceController.postingAssistantEventAfter({
            preferenceController.setAssistantEnabled(false)
            Mockito.verify(eventService, Mockito.never()).postEvent(any(SystemEvent))
            preferenceController.setAssistantAdminOnly(true)
            return null
        } as Supplier<Object>)

        ArgumentCaptor<SystemEvent> event = ArgumentCaptor.forClass(SystemEvent)
        Mockito.verify(eventService, Mockito.times(1)).postEvent(event.capture())
        Assertions.assertEquals(SystemEventType.ASSISTANT_SETTINGS_CHANGED, event.value.eventType)
    }

    @Test
    void failedSaveSendsNoAssistantSettingsEvent() {
        EventService eventService = Mockito.mock(EventService)
        PreferenceController preferenceController = initPreferenceController(new Preference(), eventService)

        Assertions.assertThrows(IllegalArgumentException) {
            preferenceController.postingAssistantEventAfter({
                preferenceController.setAssistantEnabled(false)
                throw new IllegalArgumentException('a later preference is invalid')
            } as Supplier<Object>)
        }
        Mockito.verify(eventService, Mockito.never()).postEvent(any(SystemEvent))

        // outside a save the event goes out at once, as before
        preferenceController.setAssistantEnabled(false)
        Mockito.verify(eventService, Mockito.times(1)).postEvent(any(SystemEvent))
    }

    private PreferenceController initPreferenceController(Preference preference) {
        return initPreferenceController(preference, new EventService())
    }

    private PreferenceController initPreferenceController(Preference preference, EventService eventService) {
        ICayenneService iCayenneService = Mockito.mock(ICayenneService.class)

        DataContext dataContext = Mockito.mock(DataContext.class)
        when(iCayenneService.getNewContext()).thenReturn(dataContext)

        when(dataContext.selectFirst(any(Select))).thenReturn(preference)
        when(dataContext.localObject(any(Preference))).thenReturn(preference)

        ISystemUserService systemUserService = Mockito.mock(ISystemUserService.class)
        LicenseService licenseService = Mockito.mock(LicenseService.class)
        PluginsPrefsService pluginsService = Mockito.mock(PluginsPrefsService.class)
        ISchedulerService schedulerService = Mockito.mock(ISchedulerService.class)

        return new PreferenceController(iCayenneService, systemUserService, licenseService, pluginsService,  schedulerService, eventService)
    }
}