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

package ish.oncourse.server.assistant

import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.v1.model.AssistantChangeSetResultDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetStatusDTO
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantProposeTool
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolKind
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.FakeTool
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.services.ISystemUserService
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.access.DataContext
import org.apache.cayenne.configuration.server.ServerRuntime
import org.apache.cayenne.tx.TransactionalOperation
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import javax.ws.rs.ClientErrorException
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

import static org.mockito.ArgumentMatchers.any
import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Requests deciding the same change set go one at a time, and each reads its status only once it is its turn: two
 * Confirms apply it once, and the second is told it is applied. Not statically compiled, for the mocks.
 */
class AssistantChangeSetDecisionTest {

    /**
     * A propose tool whose apply waits until the test lets it go.
     */
    static class SlowProposeTool extends FakeTool implements AssistantProposeTool {
        final CountDownLatch applying = new CountDownLatch(1)
        final CountDownLatch release = new CountDownLatch(1)
        int applies = 0

        SlowProposeTool() {
            name = 'propose_tool'
            kind = AssistantToolKind.PROPOSE
        }

        @Override
        AssistantChangeSet propose(Map<String, Object> input, AssistantRequest request) {
            throw new UnsupportedOperationException()
        }

        @Override
        String refusal(AssistantChangeSet changeSet) {
            return null
        }

        @Override
        boolean apply(AssistantChangeSet changeSet, ObjectContext context) {
            applies++
            applying.countDown()
            Assertions.assertTrue(release.await(30, TimeUnit.SECONDS))
            return true
        }
    }

    private final SlowProposeTool tool = new SlowProposeTool()
    // a clock the tests move
    private long now = System.currentTimeMillis()
    private final AssistantConversationStore store = new AssistantConversationStore() {
        @Override
        protected long currentTimeMillis() {
            return now
        }
    }
    private final ExecutorService requests = Executors.newFixedThreadPool(2)
    private AssistantChangeSet changeSet

    private AssistantChangeSetService service(long waitMillis) {
        return service(waitMillis, new AssistantConfig(dataChanges: true))
    }

    private AssistantChangeSetService service(long waitMillis, AssistantConfig config) {
        SystemUser user = mock(SystemUser)
        when(user.getId()).thenReturn(1L)
        when(user.getIsAdmin()).thenReturn(true)
        ISystemUserService users = mock(ISystemUserService)
        when(users.getCurrentUser()).thenReturn(user)
        when(users.getCurrentSessionId()).thenReturn('s1')
        PreferenceController preferences = mock(PreferenceController)
        when(preferences.isAssistantAvailableTo(true)).thenReturn(true)
        ServerRuntime runtime = mock(ServerRuntime)
        when(runtime.performInTransaction(any(TransactionalOperation))).thenAnswer({ invocation ->
            (invocation.arguments[0] as TransactionalOperation).perform()
        })
        ICayenneService cayenneService = mock(ICayenneService)
        when(cayenneService.getNewContext()).thenReturn(mock(DataContext))
        when(cayenneService.getServerRuntime()).thenReturn(runtime)
        return new AssistantChangeSetService(preferences, users, store,
                new AssistantToolRegistry([tool as AssistantTool]), config, cayenneService) {
            @Override
            protected long decideWaitMillis() {
                return waitMillis
            }
        }
    }

    @BeforeEach
    void propose() {
        changeSet = new AssistantChangeSet('change-set-1', new AssistantRequest(1L, 's1', 'Raise the fee'), 'propose_tool',
                'Change the fee', [], [], [], [], now)
        store.addChangeSet(changeSet)
    }

    @AfterEach
    void stop() {
        tool.release.countDown()
        requests.shutdownNow()
    }

    @Test
    void twoConfirmsApplyItOnceAndTheSecondIsToldItIsApplied() {
        AssistantChangeSetService service = service(30_000)
        Future<AssistantChangeSet> first = requests.submit({ service.confirm(changeSet.id) } as Callable<AssistantChangeSet>)
        Assertions.assertTrue(tool.applying.await(10, TimeUnit.SECONDS))
        // e.g. a double click: it waits for the first one
        Future<AssistantChangeSet> second = requests.submit({ service.confirm(changeSet.id) } as Callable<AssistantChangeSet>)

        tool.release.countDown()

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, first.get(10, TimeUnit.SECONDS).status)
        Exception refused = Assertions.assertThrows(Exception, { second.get(10, TimeUnit.SECONDS) } as Executable)
        ClientErrorException conflict = refused.cause as ClientErrorException
        Assertions.assertEquals(409, conflict.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, (conflict.response.entity as AssistantChangeSetResultDTO).status)
        Assertions.assertEquals(1, tool.applies)
    }

    @Test
    void cancelWaitsForConfirmAndIsToldItIsApplied() {
        AssistantChangeSetService service = service(30_000)
        Future<AssistantChangeSet> confirm = requests.submit({ service.confirm(changeSet.id) } as Callable<AssistantChangeSet>)
        Assertions.assertTrue(tool.applying.await(10, TimeUnit.SECONDS))
        Future<AssistantChangeSet> cancel = requests.submit({ service.cancel(changeSet.id) } as Callable<AssistantChangeSet>)

        tool.release.countDown()

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, confirm.get(10, TimeUnit.SECONDS).status)
        ClientErrorException conflict = Assertions.assertThrows(Exception, { cancel.get(10, TimeUnit.SECONDS) } as Executable).cause as ClientErrorException
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, (conflict.response.entity as AssistantChangeSetResultDTO).status)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, changeSet.status)
    }

    /**
     * Check again waits for a Confirm on its way and returns how it ended, never applying anything itself.
     */
    @Test
    void statusWaitsForTheConfirmAndNeverApplies() {
        AssistantChangeSetService service = service(30_000)
        Future<AssistantChangeSet> confirm = requests.submit({ service.confirm(changeSet.id) } as Callable<AssistantChangeSet>)
        Assertions.assertTrue(tool.applying.await(10, TimeUnit.SECONDS))
        Future<AssistantChangeSet.Status> status = requests.submit({ service.status(changeSet.id) } as Callable<AssistantChangeSet.Status>)

        tool.release.countDown()

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, status.get(10, TimeUnit.SECONDS))
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, confirm.get(10, TimeUnit.SECONDS).status)
        Assertions.assertEquals(1, tool.applies)
    }

    @Test
    void statusOfAChangeSetWaitingForTheUserIsProposedAndAppliesNothing() {
        AssistantChangeSetService service = service(30_000)

        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, service.status(changeSet.id))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
        Assertions.assertEquals(0, tool.applies)
    }

    @Test
    void statusThatWaitsTooLongSaysItIsBeingApplied() {
        AssistantChangeSetService service = service(200)
        Future<AssistantChangeSet> confirm = requests.submit({ service.confirm(changeSet.id) } as Callable<AssistantChangeSet>)
        Assertions.assertTrue(tool.applying.await(10, TimeUnit.SECONDS))

        Assertions.assertEquals(AssistantChangeSet.Status.APPLYING, service.status(changeSet.id))

        tool.release.countDown()
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, confirm.get(10, TimeUnit.SECONDS).status)
        Assertions.assertEquals(1, tool.applies)
    }

    /**
     * An idle change set expires for Check again as for Confirm: it is gone, and its card shows it expired.
     */
    @Test
    void statusOfAnIdleChangeSetIsNotFound() {
        AssistantChangeSetService service = service(30_000)
        now += AssistantConversationStore.MAX_IDLE_MILLIS + 1

        ClientErrorException gone = Assertions.assertThrows(ClientErrorException, { service.status(changeSet.id) } as Executable)

        Assertions.assertEquals(404, gone.response.status)
        Assertions.assertEquals(AssistantChangeSet.Status.EXPIRED, changeSet.status)
        Assertions.assertEquals(0, tool.applies)
    }

    /**
     * Only a request that waits too long is told it is still being applied; the card then offers Check again.
     */
    @Test
    void requestThatWaitsTooLongIsToldItIsBeingApplied() {
        AssistantChangeSetService service = service(200)
        Future<AssistantChangeSet> first = requests.submit({ service.confirm(changeSet.id) } as Callable<AssistantChangeSet>)
        Assertions.assertTrue(tool.applying.await(10, TimeUnit.SECONDS))

        ClientErrorException conflict = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(409, conflict.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLYING, (conflict.response.entity as AssistantChangeSetResultDTO).status)
        tool.release.countDown()
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, first.get(10, TimeUnit.SECONDS).status)
        // asked again, it is told how it ended
        ClientErrorException again = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, (again.response.entity as AssistantChangeSetResultDTO).status)
    }

    /**
     * Confirm checks the limit of records again, so it never writes more than the server allows, whatever proposed
     * the change set: nothing is applied, and it still waits for the user.
     */
    @Test
    void confirmRefusesAChangeSetOverTheLimitOfRecords() {
        AssistantChangeSet.Change fee = new AssistantChangeSet.Change('CourseClass', 1L, 'ATT1-1', 'Fee (inc tax)', '$200.00',
                '$250.00', [:], [:], null, ['CourseClass 1', 'ClassCost 11'])
        AssistantChangeSet large = new AssistantChangeSet('change-set-2', new AssistantRequest(1L, 's1', 'Raise the fee'),
                'propose_tool', 'Change the fee', [fee], [], [], [], now)
        store.addChangeSet(large)
        AssistantChangeSetService service = service(30_000, new AssistantConfig(dataChanges: true, maxRecordsPerChangeSet: 1))

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(large.id) } as Executable)

        Assertions.assertEquals(403, refused.response.status)
        Assertions.assertEquals(String.format(AssistantChangeSetService.TOO_MANY_RECORDS_MSG, 2, 1),
                (refused.response.entity as ish.oncourse.server.api.v1.model.ValidationErrorDTO).errorMessage)
        Assertions.assertEquals(0, tool.applies)
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, large.status)
    }
}
