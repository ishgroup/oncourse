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

package ish.oncourse.server

import groovy.transform.CompileStatic
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.server.cayenne.AccountTransaction
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

@CompileStatic
@DatabaseSetup
class ISHDataContextTest extends TestWithDatabase {

    /**
     * A failed commit must not leave its transaction key behind: a retry or a later commit of the same context
     * would otherwise reuse the key of the failed one.
     */
    @Test
    void testFailedCommitDoesNotKeepTransactionKey() {
        ISHDataContext context = (ISHDataContext) cayenneService.newContext
        // no mandatory fields set, the commit fails validation
        context.newObject(AccountTransaction)

        Assertions.assertThrows(Exception) { context.commitChanges() }
        Assertions.assertNull(context.transactionKey)
    }
}
