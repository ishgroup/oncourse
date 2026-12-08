/*
 * Copyright ish group pty ltd 2020.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.accounting

import com.google.inject.Inject
import ish.common.types.AccountTransactionType
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.accounting.builder.JournalTransactionsBuilder
import ish.oncourse.server.accounting.builder.TransactionsBuilder
import ish.oncourse.server.cayenne.Account
import ish.oncourse.server.cayenne.AccountTransaction
import ish.request.AccountTransactionRequest
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect

import java.util.concurrent.locks.ReentrantLock

class AccountTransactionService {

    private ICayenneService cayenneService
    private ReentrantLock lock = new ReentrantLock()

    @Inject
    AccountTransactionService(ICayenneService cayenneService) {
        this.cayenneService = cayenneService
    }

    void createManualTransactions(AccountTransactionRequest request) {
        createTransactions(JournalTransactionsBuilder.valueOf(getAccount(request.primaryAccountId), getAccount(request.secondaryAccountId), request.amount, request.transactionDate))
    }

    void createTransactions(TransactionsBuilder transactionsBuilder) {
        createTransactions(transactionsBuilder, null)
    }

    /**
     * Create account transactions in the provided context so that the resulting QueuedRecords
     * share the same QueuedTransaction as the calling lifecycle listener's business entity.
     * When entityContext is null a fresh context is used (legacy behaviour, creates a separate QueuedTransaction).
     */
    void createTransactions(TransactionsBuilder transactionsBuilder, ObjectContext entityContext) {
        TransactionSettings settings = transactionsBuilder.build()
        boolean ownContext = (entityContext == null)
        def ctx = entityContext ?: cayenneService.newContext
        if (settings.isInitialTransaction) {
            lock.lock()
            try {
                if (hasNoInitialTransactions(settings.details[0].tableName, settings.details[0].foreignRecordId)) {
                    settings.details.each { CreateAccountTransactions.valueOf(ctx, it).create() }
                    DeadlockRetry.commit(ctx)   // always commit inside lock, regardless of ownContext
                }
            } finally {
                lock.unlock()
            }
        } else {
            settings.details.each { CreateAccountTransactions.valueOf(ctx, it).create() }
            if (ownContext) DeadlockRetry.commit(ctx)
        }
    }

    private Account getAccount(Long id) {
        ObjectSelect.query(Account)
                .where(Account.ID.eq(id))
                .selectOne(cayenneService.newContext)
    }

    private boolean hasNoInitialTransactions(AccountTransactionType tableName, Long foreignRecordId) {
        ObjectSelect.query(AccountTransaction)
                .where(AccountTransaction.TABLE_NAME.eq(tableName))
                .and(AccountTransaction.FOREIGN_RECORD_ID.eq(foreignRecordId))
                .select(cayenneService.newContext).empty
    }
}
