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
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.tx.BaseTransaction
import org.apache.commons.lang3.exception.ExceptionUtils
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import java.sql.SQLException
import java.sql.SQLTransactionRollbackException
import java.util.concurrent.ThreadLocalRandom

/**
 * Repeats a commit that the database rolled back as a deadlock victim.
 * <p>
 * GL entries are committed from post-persist callbacks. If such a commit fails, Cayenne skips the remaining
 * post-persist callbacks of the outer commit (for example the enrolment's outcomes, attendances and
 * ENROLMENT_SUCCESSFUL event), although the outer commit is already in the database.
 * <p>
 * A deadlock victim's transaction is rolled back as a whole and the context keeps its uncommitted changes,
 * so committing the same context again sends the same changes. That holds only when the commit runs its own
 * transaction: inside an outer transaction the rollback also discards the outer changes, so it is not retried.
 */
@CompileStatic
class DeadlockRetry {

    private static final Logger logger = LogManager.getLogger(DeadlockRetry)

    static final int MAX_ATTEMPTS = 3
    private static final long BASE_DELAY_MS = 50

    static void commit(ObjectContext context) {
        if (BaseTransaction.threadTransaction != null) {
            // joins an outer transaction: a retry would commit these changes without the rolled back outer ones
            context.commitChanges()
        } else {
            run { context.commitChanges() }
        }
    }

    static void run(Runnable action) {
        for (int attempt = 1; ; attempt++) {
            try {
                action.run()
                return
            } catch (RuntimeException e) {
                if (attempt >= MAX_ATTEMPTS || !isDeadlock(e)) {
                    throw e
                }
                logger.warn("Commit failed with a deadlock, retrying (attempt {} of {})", attempt + 1, MAX_ATTEMPTS, e)
                try {
                    Thread.sleep(BASE_DELAY_MS * attempt + ThreadLocalRandom.current().nextLong(BASE_DELAY_MS))
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt()
                    throw e
                }
            }
        }
    }

    /**
     * A deadlock victim: SQLSTATE 40001 or MariaDB error 1213, which the driver reports as
     * {@link SQLTransactionRollbackException}. Lock wait timeouts (1205) are not retried: each one already waited
     * innodb_lock_wait_timeout.
     */
    static boolean isDeadlock(Throwable e) {
        ExceptionUtils.getThrowableList(e).any { Throwable t ->
            t instanceof SQLTransactionRollbackException ||
                    (t instanceof SQLException && (((SQLException) t).SQLState == '40001' || ((SQLException) t).errorCode == 1213))
        }
    }
}
