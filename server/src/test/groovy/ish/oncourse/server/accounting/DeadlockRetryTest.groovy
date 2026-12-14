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

package ish.oncourse.server.accounting

import groovy.transform.CompileStatic
import org.apache.cayenne.CayenneRuntimeException
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.tx.BaseTransaction
import org.apache.cayenne.tx.Transaction
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.mockito.Mockito

import java.sql.SQLException
import java.sql.SQLTransactionRollbackException

@CompileStatic
class DeadlockRetryTest {

    /**
     * The exception chain of a deadlocked GL commit in production, as logged on CS-663.
     */
    private static RuntimeException deadlock() {
        def sql = new SQLTransactionRollbackException("Deadlock found when trying to get lock; try restarting transaction", "40001", 1213)
        def query = new CayenneRuntimeException("Raising from query exception.", sql)
        return new RuntimeException(new CayenneRuntimeException("Transaction was rolledback.", query))
    }

    @Test
    void testRetriesDeadlockedCommit() {
        int calls = 0
        DeadlockRetry.run {
            calls++
            if (calls == 1) {
                throw deadlock()
            }
        }
        Assertions.assertEquals(2, calls)
    }

    @Test
    void testGivesUpAfterMaxAttempts() {
        int calls = 0
        def last = deadlock()
        def thrown = Assertions.assertThrows(RuntimeException) {
            DeadlockRetry.run {
                calls++
                throw calls == DeadlockRetry.MAX_ATTEMPTS ? last : deadlock()
            }
        }
        Assertions.assertEquals(DeadlockRetry.MAX_ATTEMPTS, calls)
        Assertions.assertSame(last, thrown)
    }

    @Test
    void testDoesNotRetryOtherErrors() {
        int calls = 0
        def error = new CayenneRuntimeException("Raising from query exception.", new SQLException("Duplicate entry", "23000", 1062))
        def thrown = Assertions.assertThrows(CayenneRuntimeException) {
            DeadlockRetry.run {
                calls++
                throw error
            }
        }
        Assertions.assertEquals(1, calls)
        Assertions.assertSame(error, thrown)
    }

    @Test
    void testCommitRetriesDeadlockOutsideOuterTransaction() {
        ObjectContext context = Mockito.mock(ObjectContext)
        Mockito.doThrow(deadlock()).doNothing().when(context).commitChanges()

        DeadlockRetry.commit(context)

        Mockito.verify(context, Mockito.times(2)).commitChanges()
    }

    /**
     * Inside an outer transaction the deadlock rolled back the outer changes too, a retry would commit only these.
     */
    @Test
    void testCommitDoesNotRetryInsideOuterTransaction() {
        ObjectContext context = Mockito.mock(ObjectContext)
        def error = deadlock()
        Mockito.doThrow(error).doNothing().when(context).commitChanges()

        BaseTransaction.bindThreadTransaction(Mockito.mock(Transaction))
        try {
            def thrown = Assertions.assertThrows(RuntimeException) { DeadlockRetry.commit(context) }
            Assertions.assertSame(error, thrown)
        } finally {
            BaseTransaction.bindThreadTransaction(null)
        }
        Mockito.verify(context, Mockito.times(1)).commitChanges()
    }

    @Test
    void testIsDeadlock() {
        Assertions.assertTrue(DeadlockRetry.isDeadlock(deadlock()))
        Assertions.assertTrue(DeadlockRetry.isDeadlock(new CayenneRuntimeException("Commit Exception", new SQLException("Deadlock", "40001", 1213))))
        Assertions.assertTrue(DeadlockRetry.isDeadlock(new CayenneRuntimeException("Commit Exception", new SQLException("Deadlock", "HY000", 1213))))
        Assertions.assertFalse(DeadlockRetry.isDeadlock(new CayenneRuntimeException("Commit Exception", new SQLException("Lock wait timeout exceeded", "HY000", 1205))))
        Assertions.assertFalse(DeadlockRetry.isDeadlock(new CayenneRuntimeException("Commit Exception", new SQLException("x"))))
    }
}
