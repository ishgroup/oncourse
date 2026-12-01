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
import com.google.inject.Injector
import com.google.inject.Provider
import groovy.transform.CompileStatic
import io.bootique.jetty.servlet.DefaultServletEnvironment
import ish.common.types.KeyCode
import ish.common.types.Mask
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.permission.ChainPermission
import ish.oncourse.server.security.api.permission.LazyApiPermission
import ish.oncourse.server.security.api.permission.PermissionCheckingResult
import ish.oncourse.server.security.api.permission.RequiredAccess
import ish.oncourse.server.security.api.permission.ResourcePermission
import ish.oncourse.server.services.ISystemUserService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import javax.ws.rs.HttpMethod

/**
 * hasAccess(path?query) checks a lazy permission against the query of the path, outside a request. The query is
 * kept for this thread only and cleared after the check, even when the check fails.
 */
@CompileStatic
class ReserveQueryPermissionTest {

    private static final String PATH = '/a/v1/test'
    private static final String NO_QUERY_MSG = "Query parameters can't be empty for lazy permission checking."

    /**
     * Fails its first check, like a permission with a bug or a database error.
     */
    static class FailingOncePermission extends ResourcePermission {
        boolean failed

        FailingOncePermission() {
            setPermissionKey(PATH)
            setMethod(HttpMethod.GET)
        }

        @Override
        PermissionCheckingResult check() {
            if (!failed) {
                failed = true
                throw new IllegalStateException('check failed')
            }
            return PermissionCheckingResult.successful()
        }
    }

    private IPermissionService service(ResourcePermission... parts) {
        ChainPermission chain = new ChainPermission(PATH, HttpMethod.GET)
        parts.each { chain.addPermission(it) }

        ISystemUserService users = new AssistantPreferencesPermissionTest.CurrentUserService()
        users.currentUser.setIsAdmin(true)
        IPermissionService[] created = new IPermissionService[1]
        Injector injector = Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ISystemUserService).toInstance(users)
                bind(DefaultServletEnvironment).toInstance(new DefaultServletEnvironment())
                bind(IPermissionService).toProvider(new Provider<IPermissionService>() {
                    @Override
                    IPermissionService get() {
                        return created[0]
                    }
                })
            }
        })
        chain.setInjector(injector)
        created[0] = new DefaultPermissionService([chain as ResourcePermission], users)
        return created[0]
    }

    @Test
    void failedCheckLeavesNoQueryBehind() {
        IPermissionService service = service(new LazyApiPermission(PATH, HttpMethod.GET, 'view', 'LAZY/entity', 'No view'),
                new FailingOncePermission())

        Assertions.assertThrows(IllegalStateException, { service.hasAccess("${PATH}?entity=Room".toString(), HttpMethod.GET) } as Executable)

        // without its own query, a later check on this thread doesn't see the failed check's query
        PermissionCheckingResult later = service.hasAccess(PATH, HttpMethod.GET)
        Assertions.assertFalse(later.successful)
        Assertions.assertEquals(NO_QUERY_MSG, later.errorMessage)
    }

    @Test
    void queryIsKeptPerThread() {
        LazyApiPermission lazy = new LazyApiPermission(PATH, HttpMethod.GET, 'view', 'LAZY/entity', 'No view')
        IPermissionService service = service(lazy)
        lazy.setReserveQueryString('entity=Room')

        Thread other = new Thread({
            Assertions.assertEquals(NO_QUERY_MSG, service.hasAccess(PATH, HttpMethod.GET).errorMessage)
        })
        List<Throwable> failures = []
        other.setUncaughtExceptionHandler({ Thread t, Throwable e -> failures.add(e) } as Thread.UncaughtExceptionHandler)
        other.start()
        other.join()

        Assertions.assertTrue(failures.isEmpty(), String.valueOf(failures))
        lazy.setReserveQueryString(null)
    }

    @Test
    void queryPairWithoutValueGivesNoKeyCode() {
        IPermissionService service = service(new LazyApiPermission(PATH, HttpMethod.GET, 'view', 'LAZY/entity', 'No view'))

        Assertions.assertNull(service.requiredAccess("${PATH}?entity".toString(), HttpMethod.GET))
        Assertions.assertEquals(new RequiredAccess(KeyCode.ROOM, Mask.VIEW), service.requiredAccess("${PATH}?x&entity=Room".toString(), HttpMethod.GET))
    }
}
