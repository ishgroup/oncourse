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

import com.google.inject.AbstractModule
import com.google.inject.Guice
import com.google.inject.Provider
import groovy.transform.CompileStatic
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.common.types.SystemEventType
import ish.oncourse.common.SystemEvent
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.v1.model.AssistantChangeSetResultDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetStatusDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.ProposeClassFeeTool
import ish.oncourse.server.cayenne.ACLAccessKey
import ish.oncourse.server.cayenne.Audit
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.integration.EventService
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.AuditContext
import ish.oncourse.server.services.AuditService
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.types.AuditAction
import ish.oncourse.types.AuditSource
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.ObjectId
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import javax.ws.rs.ClientErrorException
import javax.ws.rs.ForbiddenException
import javax.ws.rs.HttpMethod
import java.sql.Connection
import java.sql.PreparedStatement
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Undoing a change confirmed on a review card, with class fees: Undo writes the fees back if the records haven't
 * changed since, refuses otherwise changing nothing, checks the permissions again, runs once whatever comes, and is
 * audited as Undo. Users, roles and classes: see assistantChangeSetDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantChangeSetDataSet.xml')
class AssistantChangeSetUndoTest extends TestWithDatabase {

    private static final Long BELLA_ID = 2L

    private static final String SESSION = 'session-1'
    private static final String REQUEST = 'Raise the fees of ATT1-123 and ATT1-124 to $250'
    private static final List<String> CLASSES = ['ATT1-123', 'ATT1-124']

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private AssistantConfig config
    private AssistantConversationStore store
    private AssistantToolRegistry registry
    private AssistantToolExecutor executor
    private AssistantChangeSetService service

    @BeforeEach
    void createServices() {
        users = mock(ISystemUserService)
        when(users.getCurrentSessionId()).thenReturn(SESSION)
        preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantEnabled(true)
        preferences.setAssistantAdminOnly(false)

        // permissions of the real REST API, as configured in application.yml
        PermissionServiceFactory factory = new PermissionServiceFactory()
        factory.setApiPackage('ish.oncourse.server.api.v1.service')
        IPermissionService[] created = new IPermissionService[1]
        ISystemUserService currentUsers = users
        PreferenceController currentPreferences = preferences
        store = new AssistantConversationStore()
        AssistantConversationStore currentStore = store
        permissionService = factory.createPermissionService(Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ISystemUserService).toInstance(currentUsers)
                bind(PreferenceController).toInstance(currentPreferences)
                bind(AssistantConversationStore).toInstance(currentStore)
                bind(IPermissionService).toProvider(new Provider<IPermissionService>() {
                    @Override
                    IPermissionService get() {
                        return created[0]
                    }
                })
            }
        }))
        created[0] = permissionService

        config = new AssistantConfig(dataChanges: true)
        useTool(new ProposeClassFeeTool(cayenneService, permissionService, config))
    }

    /**
     * Proposes, confirms and undoes with this class fee tool from now on.
     */
    private void useTool(ProposeClassFeeTool tool) {
        registry = new AssistantToolRegistry([tool as AssistantTool])
        executor = new AssistantToolExecutor(permissionService, preferences, cayenneService, registry, store)
        service = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService)
    }

    @Test
    void undoWritesTheFeesBackAndIsAuditedAsUndo() {
        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')
        // the card offers Undo, and says what it can't reverse, before Confirm already. The classes are shown on the
        // web but their course isn't: the website doesn't list them, so nothing about it
        Assertions.assertTrue(changeSet.undoable)
        Assertions.assertEquals([ProposeClassFeeTool.NOT_UNDONE_ENROLMENTS], changeSet.notUndoable)
        assertFees('250.00', '250.00', '220.00')

        AssistantChangeSet undone = service.undo(changeSet.id)

        Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, undone.status)
        Assertions.assertFalse(undone.undoable)
        assertFees('220.00', '220.00', '220.00')
        Assertions.assertEquals(new BigDecimal('200.00'), courseClass(1L).feeExGst.toBigDecimal().setScale(2))

        // audited as Undo, with the values before and after it, the source, the user's message and the change set
        Audit cost = lastAudit('ClassCost', 11L, AuditAction.UNDO)
        Assertions.assertEquals(AuditSource.ASSISTANT, cost.source)
        Assertions.assertEquals(REQUEST, cost.requestText)
        Assertions.assertEquals(changeSet.id, cost.changeSetRef)
        assertAmount('227.27', cost.before['perUnitAmountExTax'])
        assertAmount('200.00', cost.after['perUnitAmountExTax'])
        Audit courseClass = lastAudit('CourseClass', 2L, AuditAction.UNDO)
        Assertions.assertEquals(changeSet.id, courseClass.changeSetRef)
        assertAmount('227.27', courseClass.before['feeExGst'])
        assertAmount('200.00', courseClass.after['feeExGst'])
        // the change itself stays audited as an update
        Assertions.assertEquals(changeSet.id, lastAudit('ClassCost', 11L, AuditAction.UPDATE).changeSetRef)
        Assertions.assertTrue(auditsOf('CourseClass', [3L]).empty)

        // undone once: a second Undo, e.g. a double click, is refused, saying so; nor can it be confirmed again
        ClientErrorException again = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)
        Assertions.assertEquals(409, again.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.UNDONE, conflictOf(again).status)
        Assertions.assertEquals(AssistantChangeSetService.UNDONE_MSG, conflictOf(again).errorMessage)
        Assertions.assertFalse(conflictOf(again).canUndo)
        ClientErrorException confirm = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.UNDONE, conflictOf(confirm).status)
        Assertions.assertEquals(1, auditsOf('ClassCost', [11L]).count { Audit it -> it.action == AuditAction.UNDO })
    }

    @Test
    void undoIsRefusedWhenARecordChangedSinceAndNothingIsChanged() {
        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')
        // someone changes one of the classes after the change
        ObjectContext other = cayenneService.newContext
        CourseClass changed = SelectById.query(CourseClass, 2L).selectOne(other)
        changed.maximumPlaces = 50
        other.commitChanges()

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)

        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, conflictOf(refused).status)
        Assertions.assertEquals(AssistantChangeSetService.UNDO_STALE_MSG, conflictOf(refused).errorMessage)
        Assertions.assertFalse(conflictOf(refused).canUndo)
        // the change stays made, for both classes, and their edit stays
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, changeSet.status)
        Assertions.assertFalse(changeSet.undoable)
        assertFees('250.00', '250.00', '220.00')
        Assertions.assertEquals(50, courseClass(2L).maximumPlaces)
        Assertions.assertTrue(auditsOf('ClassCost', [11L, 12L]).every { Audit it -> it.action != AuditAction.UNDO })

        // it can't be undone any more
        ClientErrorException again = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetService.UNDO_STALE_MSG, conflictOf(again).errorMessage)
    }

    @Test
    void feeChangedByHandSinceIsNotOverwritten() {
        AssistantChangeSet changeSet = confirmed(['ATT1-123'], '250.00')
        // someone sets the fee again in the budget of the class
        Connection connection = cayenneService.dataSource.connection
        try {
            connection.autoCommit = true
            PreparedStatement statement = connection.prepareStatement('UPDATE ClassCost SET perUnitAmountExTax = 300.00 WHERE id = 11')
            Assertions.assertEquals(1, statement.executeUpdate())
        } finally {
            connection.close()
        }

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)

        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(AssistantChangeSetService.UNDO_STALE_MSG, conflictOf(refused).errorMessage)
        Assertions.assertEquals(new BigDecimal('300.00'), cost(11L))
    }

    /**
     * Undo takes the locks of Confirm before its check: a change saved meanwhile waits for its commit and is saved after
     * it, so neither is lost and Undo never writes over it.
     */
    @Test
    void changeSavedWhileUndoingWaitsForTheCommit() {
        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')
        ExecutorService other = Executors.newSingleThreadExecutor()
        // the other user's thread starts before the Undo: a thread started in it would inherit its transaction
        other.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        List<Future<Integer>> edits = []
        AssistantChangeSetService racing = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService) {
            @Override
            protected void commit(ObjectContext context) {
                if (AuditContext.current()?.undo) {
                    // someone saves class 2 after the check, before the commit
                    edits.add(other.submit({ updateMaximumPlaces(2L, 50) } as Callable<Integer>))
                    // it waits for the lock the check took
                    Assertions.assertThrows(TimeoutException, { edits[0].get(1, TimeUnit.SECONDS) } as Executable)
                }
                context.commitChanges()
            }
        }

        try {
            AssistantChangeSet undone = racing.undo(changeSet.id)

            Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, undone.status)
            Assertions.assertEquals(1, edits[0].get(30, TimeUnit.SECONDS))
            assertFees('220.00', '220.00', '220.00')
            Assertions.assertEquals(50, courseClass(2L).maximumPlaces)
        } finally {
            other.shutdownNow()
        }
    }

    /**
     * Two Undos at once, e.g. in two tabs: they go one at a time, the first undoes it, the second is refused as undone.
     */
    @Test
    void concurrentUndosUndoItOnce() {
        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')
        ExecutorService one = Executors.newSingleThreadExecutor()
        ExecutorService two = Executors.newSingleThreadExecutor()
        one.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        two.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        CountDownLatch start = new CountDownLatch(1)
        // holds the change set a while, so that the two overlap
        AssistantChangeSetService slow = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService) {
            @Override
            protected void commit(ObjectContext context) {
                Thread.sleep(300)
                context.commitChanges()
            }
        }

        try {
            List<Future<AssistantChangeSet>> undos = [one, two].collect { ExecutorService thread ->
                thread.submit({
                    start.await(10, TimeUnit.SECONDS)
                    return slow.undo(changeSet.id)
                } as Callable<AssistantChangeSet>)
            }
            start.countDown()

            int undone = 0
            int refused = 0
            undos.each { Future<AssistantChangeSet> undo ->
                try {
                    Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, undo.get(60, TimeUnit.SECONDS).status)
                    undone++
                } catch (ExecutionException e) {
                    ClientErrorException conflict = e.cause as ClientErrorException
                    Assertions.assertEquals(409, conflict.response.status)
                    Assertions.assertEquals(AssistantChangeSetStatusDTO.UNDONE, conflictOf(conflict).status)
                    refused++
                }
            }
            Assertions.assertEquals(1, undone)
            Assertions.assertEquals(1, refused)
            assertFees('220.00', '220.00', '220.00')
            Assertions.assertEquals(1, auditsOf('ClassCost', [11L]).count { Audit it -> it.action == AuditAction.UNDO })
        } finally {
            one.shutdownNow()
            two.shutdownNow()
        }
    }

    @Test
    void onlyAnAppliedChangeCanBeUndone() {
        AssistantChangeSet proposed = proposed(CLASSES, '250.00')

        ClientErrorException notApplied = Assertions.assertThrows(ClientErrorException, { service.undo(proposed.id) } as Executable)

        Assertions.assertEquals(409, notApplied.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.PROPOSED, conflictOf(notApplied).status)
        Assertions.assertEquals(AssistantChangeSetService.NOT_APPLIED_MSG, conflictOf(notApplied).errorMessage)
        // it still waits for the user
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, proposed.status)
        Assertions.assertFalse(proposed.undoable)

        service.cancel(proposed.id)
        ClientErrorException cancelled = Assertions.assertThrows(ClientErrorException, { service.undo(proposed.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.CANCELLED, conflictOf(cancelled).status)
        assertFees('220.00', '220.00', '220.00')
    }

    @Test
    void permissionsAreCheckedAgainAtUndo() {
        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')
        // Bella's role can no longer edit budgets
        ObjectContext other = cayenneService.newContext
        ACLAccessKey budget = SelectById.query(ACLAccessKey, 101L).selectOne(other)
        budget.mask = 1
        other.commitChanges()
        loginAs(BELLA_ID)

        ForbiddenException refused = Assertions.assertThrows(ForbiddenException, { service.undo(changeSet.id) } as Executable)

        Assertions.assertEquals(ProposeClassFeeTool.NOT_ALLOWED, (refused.response.entity as ValidationErrorDTO).errorMessage)
        assertFees('250.00', '250.00', '220.00')
        // it can be undone once the role allows it again
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, changeSet.status)
        Assertions.assertTrue(changeSet.undoable)
    }

    @Test
    void nothingIsUndoneWhileDataChangesAreOff() {
        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')
        config.dataChanges = false

        ForbiddenException refused = Assertions.assertThrows(ForbiddenException, { service.undo(changeSet.id) } as Executable)

        Assertions.assertEquals(AssistantChangeSetService.DATA_CHANGES_OFF_MSG, (refused.response.entity as ValidationErrorDTO).errorMessage)
        assertFees('250.00', '250.00', '220.00')
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, changeSet.status)
    }

    @Test
    void undoStillWorksAfterTheNextProposal() {
        AssistantChangeSet changeSet = confirmed(['ATT1-123'], '250.00')
        // the user goes on: the assistant proposes another change, which drops the decided change sets
        AssistantChangeSet next = proposed(['ATT1-125'], '260.00')
        service.cancel(next.id)
        proposed(['ATT1-124'], '270.00')

        AssistantChangeSet undone = service.undo(changeSet.id)

        Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, undone.status)
        assertFees('220.00', '220.00', '220.00')
        // and once undone, it is dropped with the next one
        proposed(['ATT1-125'], '280.00')
        Assertions.assertNull(store.findChangeSet(changeSet.id, BELLA_ID, SESSION))
    }

    @Test
    void undoExpiresWithTheSession() {
        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')

        // never from another session of the user
        when(users.getCurrentSessionId()).thenReturn('session-2')
        ClientErrorException otherSession = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)
        Assertions.assertEquals(404, otherSession.response.status)
        when(users.getCurrentSessionId()).thenReturn(SESSION)

        // the session ends: logout, kicked out or expired
        EventService events = new EventService()
        new AssistantLogoutListener(events, store)
        events.postEvent(SystemEvent.valueOf(SystemEventType.USER_LOGGED_OUT, new ObjectId(SystemUser.simpleName, SystemUser.ID_PK_COLUMN, BELLA_ID)))

        // the change stays made, and can't be undone any more
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, changeSet.status)
        Assertions.assertFalse(changeSet.undoable)
        ClientErrorException expired = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)
        Assertions.assertEquals(404, expired.response.status)
        assertFees('250.00', '250.00', '220.00')
    }

    /**
     * The records read after Confirm's commit are what Undo checks: when they can't be read, Confirm still saves the
     * change, but it can't be undone, rather than be undone against records that were never read.
     */
    @Test
    void changeWhoseRecordsCantBeReadAfterTheCommitIsAppliedButCantBeUndone() {
        useTool(new ProposeClassFeeTool(cayenneService, permissionService, config) {
            @Override
            List<Map<String, Map<String, Object>>> appliedRecords(AssistantChangeSet changeSet, ObjectContext context) {
                throw new IllegalStateException('database gone')
            }
        })

        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')

        assertFees('250.00', '250.00', '220.00')
        Assertions.assertFalse(changeSet.undoable)
        Assertions.assertNull(changeSet.appliedRecords)
        Assertions.assertFalse(service.lookUp(changeSet.id).canUndo)
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)
        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(AssistantChangeSetService.NOT_UNDOABLE_MSG, conflictOf(refused).errorMessage)
        assertFees('250.00', '250.00', '220.00')
    }

    @Test
    void incompleteRecordsAfterTheCommitAreNeverTrusted() {
        useTool(new ProposeClassFeeTool(cayenneService, permissionService, config) {
            @Override
            List<Map<String, Map<String, Object>>> appliedRecords(AssistantChangeSet changeSet, ObjectContext context) {
                // the first class only, and that one without its fee
                Map<String, Map<String, Object>> first = new LinkedHashMap<>(super.appliedRecords(changeSet, context)[0])
                first.remove('ClassCost 11')
                List<Map<String, Map<String, Object>>> records = []
                records.add(first)
                return records
            }
        })

        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, changeSet.status)
        Assertions.assertFalse(changeSet.undoable)
        Assertions.assertNull(changeSet.appliedRecords)
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetService.NOT_UNDOABLE_MSG, conflictOf(refused).errorMessage)
        assertFees('250.00', '250.00', '220.00')
    }

    /**
     * The session ends while Undo writes the records back: expiry doesn't wait for the change set, so Undo checks again
     * just before its commit and rolls back whole.
     */
    @Test
    void sessionEndingDuringUndoUndoesNothing() {
        AssistantConversationStore currentStore = store
        useTool(new ProposeClassFeeTool(cayenneService, permissionService, config) {
            @Override
            boolean undo(AssistantChangeSet changeSet, ObjectContext context) {
                boolean undone = super.undo(changeSet, context)
                // logout, after the records were written back in the context, before the commit
                currentStore.clearForUser(BELLA_ID)
                return undone
            }
        })
        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)

        Assertions.assertEquals(404, refused.response.status)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, changeSet.status)
        Assertions.assertFalse(changeSet.undoable)
        assertFees('250.00', '250.00', '220.00')
        Assertions.assertTrue(auditsOf('ClassCost', [11L, 12L]).every { Audit it -> it.action != AuditAction.UNDO })
    }

    @Test
    void everyRecordOfAChangeSetOfSeveralClassesIsKeptAndUndone() {
        List<String> all = ['ATT1-123', 'ATT1-124', 'ATT1-125']

        AssistantChangeSet changeSet = confirmed(all, '250.00')

        assertFees('250.00', '250.00', '250.00')
        Assertions.assertTrue(changeSet.undoable)
        // the records of every change, each with every record it was proposed with
        Assertions.assertEquals(3, changeSet.appliedRecords.size())
        changeSet.changes.eachWithIndex { AssistantChangeSet.Change change, int i ->
            Assertions.assertEquals(change.proposedRecords.keySet(), changeSet.appliedRecords[i].keySet())
            Assertions.assertTrue(changeSet.appliedRecords[i].containsKey("ClassCost ${change.target.classCostId}".toString()))
        }

        Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, service.undo(changeSet.id).status)

        assertFees('220.00', '220.00', '220.00')
        Assertions.assertEquals(3, auditsOf('ClassCost', [11L, 12L, 13L]).count { Audit it -> it.action == AuditAction.UNDO })
    }

    @Test
    void aChangeSetIsNotUndoableWhenTheRecordsOfOneOfItsChangesAreIncomplete() {
        useTool(new ProposeClassFeeTool(cayenneService, permissionService, config) {
            @Override
            List<Map<String, Map<String, Object>>> appliedRecords(AssistantChangeSet changeSet, ObjectContext context) {
                List<Map<String, Map<String, Object>>> records = new ArrayList<>(super.appliedRecords(changeSet, context))
                // the last class without its fee: the others are complete
                Map<String, Map<String, Object>> last = new LinkedHashMap<>(records[-1])
                last.remove('ClassCost 13')
                records[-1] = last
                return records
            }
        })

        AssistantChangeSet changeSet = confirmed(['ATT1-123', 'ATT1-124', 'ATT1-125'], '250.00')

        assertFees('250.00', '250.00', '250.00')
        Assertions.assertFalse(changeSet.undoable)
        Assertions.assertNull(changeSet.appliedRecords)
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetService.NOT_UNDOABLE_MSG, conflictOf(refused).errorMessage)
        assertFees('250.00', '250.00', '250.00')
    }

    @Test
    void lookUpReadsTheStatusAndUndoOnce() {
        AssistantChangeSet changeSet = confirmed(CLASSES, '250.00')

        AssistantChangeSetService.Lookup applied = service.lookUp(changeSet.id)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, applied.status)
        Assertions.assertTrue(applied.canUndo)

        service.undo(changeSet.id)
        AssistantChangeSetService.Lookup undone = service.lookUp(changeSet.id)
        Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, undone.status)
        Assertions.assertFalse(undone.canUndo)
        Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, service.status(changeSet.id))
    }

    @Test
    void undoRouteIsConfigured() {
        loginAs(BELLA_ID)

        Assertions.assertTrue(permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/assistant/changeSet/undo', HttpMethod.POST).successful)
    }

    private AssistantChangeSet proposed(List<String> classes, String fee) {
        loginAs(BELLA_ID)
        List<AssistantCard> cards = []
        ModelToolResult result = executor.execute(new ModelToolCall('call-1', ProposeClassFeeTool.NAME,
                [classes: classes, fee: fee] as Map<String, Object>), false, new AssistantToolExecutor.RoleCache(), cards,
                new AssistantRequest(BELLA_ID, SESSION, REQUEST))
        Assertions.assertFalse(result.error, result.content)
        return cards[0].changeSet
    }

    private AssistantChangeSet confirmed(List<String> classes, String fee) {
        AssistantChangeSet changeSet = proposed(classes, fee)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.confirm(changeSet.id).status)
        return changeSet
    }

    private static AssistantChangeSetResultDTO conflictOf(ClientErrorException e) {
        return e.response.entity as AssistantChangeSetResultDTO
    }

    /**
     * Saves the class's places on a connection of its own, as another user's request would.
     */
    private int updateMaximumPlaces(Long id, int places) {
        Connection connection = cayenneService.dataSource.connection
        try {
            connection.autoCommit = true
            PreparedStatement statement = connection.prepareStatement('UPDATE CourseClass SET maximumPlaces = ? WHERE id = ?')
            statement.setInt(1, places)
            statement.setLong(2, id)
            return statement.executeUpdate()
        } finally {
            connection.close()
        }
    }

    /**
     * Logs the user in with their roles as they are now in the database.
     */
    private void loginAs(Long id) {
        SystemUser user = SelectById.query(SystemUser, id).selectOne(cayenneService.newContext)
        when(users.getCurrentUser()).thenReturn(user)
    }

    private CourseClass courseClass(Long id) {
        return SelectById.query(CourseClass, id).selectOne(cayenneService.newContext)
    }

    private BigDecimal cost(Long id) {
        return SelectById.query(ish.oncourse.server.cayenne.ClassCost, id).selectOne(cayenneService.newContext)
                .perUnitAmountExTax.toBigDecimal().setScale(2)
    }

    /**
     * Checks the fees of classes 1, 2 and 3 including tax, as saved.
     */
    private void assertFees(String first, String second, String third) {
        Assertions.assertEquals([first, second, third], [1L, 2L, 3L].collect { Long id ->
            courseClass(id).feeIncGst.toBigDecimal().setScale(2).toPlainString()
        })
    }

    private static void assertAmount(String expected, Object actual) {
        Assertions.assertNotNull(actual)
        Assertions.assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(actual.toString())), "${actual}".toString())
    }

    private Audit lastAudit(String entityName, Long entityId, AuditAction action) {
        flushAudits()
        Audit audit = ObjectSelect.query(Audit)
                .where(Audit.ENTITY_IDENTIFIER.eq(entityName))
                .and(Audit.ENTITY_ID.eq(entityId))
                .and(Audit.ACTION.eq(action))
                .orderBy(Audit.ID.desc())
                .selectFirst(cayenneService.newContext)
        Assertions.assertNotNull(audit, "No ${action} audit for $entityName $entityId".toString())
        return audit
    }

    private List<Audit> auditsOf(String entityName, List<Long> entityIds) {
        flushAudits()
        return ObjectSelect.query(Audit)
                .where(Audit.ENTITY_IDENTIFIER.eq(entityName))
                .and(Audit.ENTITY_ID.in(entityIds))
                .select(cayenneService.newContext)
    }

    /**
     * Audit entries are inserted by a single thread executor: once a task submitted now has run, all earlier ones have too.
     */
    private void flushAudits() {
        injector.getInstance(AuditService).executorService.submit({} as Runnable).get(10, TimeUnit.SECONDS)
    }
}
