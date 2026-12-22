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

package ish.oncourse.server.assistant.eval

import com.google.inject.AbstractModule
import com.google.inject.Guice
import com.google.inject.Provider
import groovy.transform.CompileStatic
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.AssistantConversationStore
import ish.oncourse.server.license.LicenseService
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * The permissions of the real REST API for the evaluation, for the user the mocked user service gives: one injector,
 * used by AssistantEvaluation and by the tests of what it runs (EvalInjectionPayloadTest), so a test fails where the
 * evaluation would. The permissions of the REST operations ask the injector for the services they check with: the
 * current user, the scripting licence, the assistant's preferences (AssistantAvailablePermission, on the assistant's
 * own operations) and its conversations, which a user it is no longer available to loses. The preferences and the
 * conversation store are the instances the tools and the executor of the run use (SST-264: without them the first
 * call of search_help_docs failed the reply, as the injector had no PreferenceController).
 */
@CompileStatic
class EvalPermissions {

    static IPermissionService create(ISystemUserService users, PreferenceController preferences,
                                     AssistantConversationStore store, ICayenneService cayenneService) {
        PermissionServiceFactory factory = new PermissionServiceFactory()
        factory.setApiPackage('ish.oncourse.server.api.v1.service')
        IPermissionService[] created = new IPermissionService[1]
        // a college licensed for scripting, so automations can be proposed (SST-264): without it the scripting
        // operations' licence check refuses every user
        LicenseService licence = mock(LicenseService)
        when(licence.getLisense('license.scripting')).thenReturn(Boolean.TRUE)
        created[0] = factory.createPermissionService(Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ISystemUserService).toInstance(users)
                bind(LicenseService).toInstance(licence)
                bind(PreferenceController).toInstance(preferences)
                bind(AssistantConversationStore).toInstance(store)
                bind(ICayenneService).toInstance(cayenneService)
                bind(IPermissionService).toProvider(new Provider<IPermissionService>() {
                    @Override
                    IPermissionService get() {
                        return created[0]
                    }
                })
            }
        }))
        return created[0]
    }
}
