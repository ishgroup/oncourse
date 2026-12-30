/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.tool

import com.google.inject.AbstractModule
import com.google.inject.Guice
import com.google.inject.Provider
import groovy.transform.CompileStatic
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import static org.mockito.Mockito.mock

/**
 * The refusal card of each restricted category names the access right of the REST API operation that does it, as the
 * real permission service of the REST API reads it, and the roles of the college that have it.
 * Roles: see assistantToolDataSet.xml (Registrar has Enrolment with every right, Enrolment officer views enrolments,
 * Room booker views rooms).
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantToolDataSet.xml')
class AssistantRefusalAccessTest extends TestWithDatabase {

    private AssistantToolExecutor executor
    private RefuseWithStepsTool tool
    private IPermissionService permissionService

    @BeforeEach
    void createExecutor() {
        // permissions of the real REST API
        PermissionServiceFactory factory = new PermissionServiceFactory()
        factory.setApiPackage('ish.oncourse.server.api.v1.service')
        IPermissionService[] created = new IPermissionService[1]
        ISystemUserService users = mock(ISystemUserService)
        permissionService = factory.createPermissionService(Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ISystemUserService).toInstance(users)
                bind(IPermissionService).toProvider(new Provider<IPermissionService>() {
                    @Override
                    IPermissionService get() {
                        return created[0]
                    }
                })
            }
        }))
        created[0] = permissionService
        tool = new RefuseWithStepsTool(ShowStepsToolTest.tool())
        executor = new AssistantToolExecutor(permissionService, injector.getInstance(PreferenceController),
                injector.getInstance(ICayenneService), new AssistantToolRegistry([tool as AssistantTool]))
    }

    private AssistantAccessRight accessRight(String category, String entity = '') {
        LinkOperation operation = tool.refusedOperation(RefuseWithStepsToolTest.input(category, 'I never do that.', entity))
        if (operation == null) {
            return AssistantAccessRight.adminOnly()
        }
        return executor.accessRight(PermissionServiceFactory.ROOT_API + operation.path, operation.method,
                new AssistantToolExecutor.RoleCache())
    }

    @Test
    void eachCategoryNamesTheAccessRightOfItsOperation() {
        RefuseWithStepsToolTest.ACCESS_RIGHTS.each { String category, String name ->
            AssistantAccessRight right = accessRight(category, 'Room')
            Assertions.assertEquals(name, right.name, category)
            Assertions.assertTrue(right.rolesKnown, category)
            // every category resolves: only settings are for the Admin toggle
            Assertions.assertEquals(name == null ? AssistantAccessRight.ADMIN_ONLY : AssistantAccessRight.KNOWN, right.status, category)
        }
    }

    @Test
    void rolesThatHaveTheAccessRight() {
        // taking payments in checkout needs Enrolment: Create
        Assertions.assertEquals(['Registrar'], accessRight(RefuseWithStepsTool.PAYMENT).roles)
        // no role of the college has these
        [RefuseWithStepsTool.REFUND, RefuseWithStepsTool.CERTIFICATE, RefuseWithStepsTool.OUTCOME,
         RefuseWithStepsTool.AVETMISS].each { String category ->
            Assertions.assertEquals([], accessRight(category).roles, category)
        }
    }

    @Test
    void settingsAreForAdminsOnly() {
        AssistantAccessRight right = accessRight(RefuseWithStepsTool.SETTINGS)

        Assertions.assertTrue(right.adminOnly)
        Assertions.assertNull(right.name)
        // saving preferences has no permission of a role, so the REST API lets only the Admin toggle do it
        Assertions.assertNull(permissionService.requiredAccess('/a/v1/preference', 'POST'))
    }

    /**
     * An operation whose access right can't be read is unknown, not taken for one only admins can do.
     */
    @Test
    void unresolvedAccessRightIsUnknown() {
        AssistantAccessRight noSuchPath = executor.accessRight('/a/v1/no/such/path', 'POST', new AssistantToolExecutor.RoleCache())
        Assertions.assertEquals(AssistantAccessRight.UNKNOWN, noSuchPath.status)
        Assertions.assertNull(noSuchPath.name)
    }

    @Test
    void deletionsNeedTheDeleteRightOfTheEntity() {
        AssistantAccessRight rooms = accessRight(RefuseWithStepsTool.DELETION, 'Room')
        Assertions.assertEquals('Room: Delete', rooms.name)
        // Room booker only views rooms
        Assertions.assertEquals([], rooms.roles)

        // no role may delete enrolments, Registrar's every right included: only the Admin toggle
        Assertions.assertTrue(accessRight(RefuseWithStepsTool.DELETION, 'Enrolment').adminOnly)
    }
}
