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
import ish.common.types.KeyCode
import ish.common.types.Mask
import ish.common.types.SystemEventType
import ish.math.Money
import ish.oncourse.common.SystemEvent
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.api.v1.model.AssistantChangeSetResultDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetStatusDTO
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantProposeTool
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.ProposeClassFeeTool
import ish.oncourse.server.cayenne.ACLAccessKey
import ish.oncourse.server.cayenne.ACLRole
import ish.oncourse.server.cayenne.Audit
import ish.oncourse.server.cayenne.ClassCost
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.CourseClassPaymentPlanLine
import ish.oncourse.server.cayenne.Tax
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.integration.EventService
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.AuditService
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.types.AuditAction
import ish.oncourse.types.AuditSource
import org.apache.cayenne.CayenneRuntimeException
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.validation.SimpleValidationFailure
import org.apache.cayenne.validation.ValidationException
import org.apache.cayenne.validation.ValidationResult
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
import java.sql.SQLException
import java.util.concurrent.CountDownLatch
import java.sql.PreparedStatement
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Proposing and confirming a change on a review card, with class fees: the proposal changes no records, Confirm applies
 * every change or none, refuses a stale proposal, checks the permissions again and audits the changes as the
 * assistant's. Change sets expire with the session, and nothing is proposed while the server doesn't allow data
 * changes or with Guidance only on. Users, roles and classes: see assistantChangeSetDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantChangeSetDataSet.xml')
class AssistantChangeSetServiceTest extends TestWithDatabase {

    private static final Long BELLA_ID = 2L
    private static final Long VIC_ID = 3L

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
                // the permission of the assistant's routes reads the settings and the store, as on the server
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
        registry = new AssistantToolRegistry([new ProposeClassFeeTool(cayenneService, permissionService, config) as AssistantTool])
        executor = new AssistantToolExecutor(permissionService, preferences, cayenneService, registry, store, config)
        service = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService)
    }

    @Test
    void proposalShowsBeforeAndAfterAndChangesNoRecords() {
        List<AssistantCard> cards = []

        ModelToolResult result = propose(BELLA_ID, CLASSES, '250.00', false, cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertTrue(result.content.contains(AssistantToolExecutor.PROPOSED_MESSAGE), result.content)
        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertTrue(card.reviewCard)
        AssistantChangeSet changeSet = card.changeSet
        Assertions.assertEquals('Change the fee of 2 classes to 250.00', card.title)
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
        Assertions.assertTrue(changeSet.confirmable, changeSet.problems.toString())
        Assertions.assertEquals(REQUEST, changeSet.requestText)
        Assertions.assertEquals(['ATT1-123 Basic computer skills', 'ATT1-124 Basic computer skills'], changeSet.changes*.record)
        Assertions.assertEquals([ProposeClassFeeTool.FIELD, ProposeClassFeeTool.FIELD], changeSet.changes*.field)
        Assertions.assertEquals(['220.00', '220.00'], changeSet.changes*.before)
        Assertions.assertEquals(['250.00', '250.00'], changeSet.changes*.after)
        Assertions.assertEquals([1L, 2L], changeSet.changes*.entityId)
        // what the change doesn't touch: the budget's other items and the course's other class
        Assertions.assertTrue(changeSet.notAffected.contains('Discounts and the other budget items of the classes.'), changeSet.notAffected.toString())
        Assertions.assertTrue(changeSet.notAffected.contains('The 1 other class of the same course.'), changeSet.notAffected.toString())
        Assertions.assertEquals([], changeSet.warnings)
        // kept for the user and the session
        Assertions.assertSame(changeSet, store.findChangeSet(changeSet.id, BELLA_ID, SESSION))

        // nothing is saved and nothing is audited until the user confirms
        assertFees('220.00', '220.00', '220.00')
        Assertions.assertTrue(auditsOf('CourseClass', [1L, 2L]).empty)
        Assertions.assertTrue(auditsOf('ClassCost', [11L, 12L]).empty)
    }

    @Test
    void confirmAppliesEveryChangeAndAuditsItAsTheAssistant() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')

        AssistantChangeSet confirmed = service.confirm(changeSet.id)

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, confirmed.status)
        // both classes, and only them
        assertFees('250.00', '250.00', '220.00')
        CourseClass first = courseClass(1L)
        Assertions.assertEquals(Money.of(new BigDecimal('227.27')), first.feeExGst)

        Audit cost = lastAudit('ClassCost', 11L)
        Assertions.assertEquals(AuditSource.ASSISTANT, cost.source)
        Assertions.assertEquals(REQUEST, cost.requestText)
        Assertions.assertEquals(changeSet.id, cost.changeSetRef)
        assertAmount('200.00', cost.before['perUnitAmountExTax'])
        assertAmount('227.27', cost.after['perUnitAmountExTax'])

        // the class's own fee, worked out again from the cost, is audited with the same change set
        Audit courseClass = lastAudit('CourseClass', 2L)
        Assertions.assertEquals(AuditSource.ASSISTANT, courseClass.source)
        Assertions.assertEquals(REQUEST, courseClass.requestText)
        Assertions.assertEquals(changeSet.id, courseClass.changeSetRef)
        assertAmount('200.00', courseClass.before['feeExGst'])
        assertAmount('227.27', courseClass.after['feeExGst'])
        Assertions.assertTrue(auditsOf('CourseClass', [3L]).empty)

        // applied once: a second Confirm, e.g. a double click, is refused, saying it is applied
        ClientErrorException again = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(409, again.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, conflictOf(again).status)
        Assertions.assertEquals(AssistantChangeSetService.APPLIED_MSG, conflictOf(again).errorMessage)
        ClientErrorException cancel = Assertions.assertThrows(ClientErrorException, { service.cancel(changeSet.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, conflictOf(cancel).status)
    }

    @Test
    void staleProposalIsRefusedAndNothingIsChanged() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        // someone changes one of the classes meanwhile
        ObjectContext other = cayenneService.newContext
        CourseClass changed = SelectById.query(CourseClass, 2L).selectOne(other)
        changed.maximumPlaces = 50
        other.commitChanges()

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(AssistantChangeSetService.STALE_MSG, conflictOf(refused).errorMessage)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.STALE, conflictOf(refused).status)
        Assertions.assertEquals(changeSet.id, conflictOf(refused).changeSetId)
        Assertions.assertEquals(AssistantChangeSet.Status.STALE, changeSet.status)
        // not even the class that didn't change
        assertFees('220.00', '220.00', '220.00')
        Assertions.assertEquals(50, courseClass(2L).maximumPlaces)
        Assertions.assertTrue(auditsOf('ClassCost', [11L, 12L]).empty)
        ClientErrorException again = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(409, again.response.status)
    }

    /**
     * The check and the commit are one transaction, with the records locked from the check on: a change saved
     * meanwhile waits for the commit and is saved after it, so neither change is lost and Confirm never applies over it.
     */
    @Test
    void changeSavedWhileConfirmingWaitsForTheCommit() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        ExecutorService other = Executors.newSingleThreadExecutor()
        // the other user's thread starts before the Confirm: a thread started in it would inherit its transaction
        other.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        List<Future<Integer>> edits = []
        AssistantChangeSetService racing = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService) {
            @Override
            protected void commit(ObjectContext context) {
                // someone saves class 2 after the check, before the commit
                edits.add(other.submit({ updateMaximumPlaces(2L, 50) } as Callable<Integer>))
                // it waits for the lock the check took
                Assertions.assertThrows(TimeoutException, { edits[0].get(1, TimeUnit.SECONDS) } as Executable)
                context.commitChanges()
            }
        }

        try {
            AssistantChangeSet confirmed = racing.confirm(changeSet.id)

            Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, confirmed.status)
            // saved after the commit, on top of it
            Assertions.assertEquals(1, edits[0].get(30, TimeUnit.SECONDS))
            assertFees('250.00', '250.00', '220.00')
            Assertions.assertEquals(50, courseClass(2L).maximumPlaces)
        } finally {
            other.shutdownNow()
        }
    }

    /**
     * Confirms of different classes lock the tax rate and the income account they share in the same order as everything
     * else, so they wait for each other rather than deadlock: both complete.
     */
    @Test
    void confirmsOfClassesSharingATaxAndAnAccountBothComplete() {
        AssistantChangeSet first = proposed(BELLA_ID, ['ATT1-123'], '250.00')
        AssistantChangeSet second = proposed(BELLA_ID, ['ATT1-124'], '260.00')
        // the request threads start before the Confirms: a thread started in one would inherit its transaction
        ExecutorService one = Executors.newSingleThreadExecutor()
        ExecutorService two = Executors.newSingleThreadExecutor()
        one.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        two.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        CountDownLatch start = new CountDownLatch(1)
        // holds its locks a while, so that the two overlap
        AssistantChangeSetService slow = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService) {
            @Override
            protected void commit(ObjectContext context) {
                Thread.sleep(300)
                context.commitChanges()
            }
        }

        try {
            Future<AssistantChangeSet> firstConfirm = one.submit({
                start.await(10, TimeUnit.SECONDS)
                return slow.confirm(first.id)
            } as Callable<AssistantChangeSet>)
            Future<AssistantChangeSet> secondConfirm = two.submit({
                start.await(10, TimeUnit.SECONDS)
                return slow.confirm(second.id)
            } as Callable<AssistantChangeSet>)
            start.countDown()

            Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, firstConfirm.get(60, TimeUnit.SECONDS).status)
            Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, secondConfirm.get(60, TimeUnit.SECONDS).status)
            assertFees('250.00', '260.00', '220.00')
        } finally {
            one.shutdownNow()
            two.shutdownNow()
        }
    }

    @Test
    void deadlockIsFoundInTheCauses() {
        SQLException deadlock = new SQLException('Deadlock found when trying to get lock', '40001', 1213)

        Assertions.assertTrue(AssistantChangeSetService.deadlock(new RuntimeException('commit failed', deadlock)))
        Assertions.assertTrue(AssistantChangeSetService.deadlock(new SQLException('deadlock', 'HY000', 1213)))
        Assertions.assertFalse(AssistantChangeSetService.deadlock(new RuntimeException('other', new SQLException('duplicate', '23000', 1062))))
    }

    @Test
    void replacedProposalCantBeConfirmed() {
        List<AssistantCard> cards = []
        propose(BELLA_ID, CLASSES, '250.00', false, cards)
        AssistantChangeSet first = cards[0].changeSet

        // the model proposes again in the same reply: its card replaces the first one
        propose(BELLA_ID, CLASSES, '260.00', false, cards)

        Assertions.assertEquals(1, cards.size())
        Assertions.assertEquals(AssistantChangeSet.Status.CANCELLED, first.status)
        Assertions.assertNull(store.findChangeSet(first.id, BELLA_ID, SESSION))
        Assertions.assertEquals(1, store.changeSetCount(BELLA_ID))
        ClientErrorException gone = Assertions.assertThrows(ClientErrorException, { service.confirm(first.id) } as Executable)
        Assertions.assertEquals(404, gone.response.status)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.confirm(cards[0].changeSet.id).status)
        assertFees('260.00', '260.00', '220.00')
    }

    @Test
    void validationFailureIsFoundWhenWrapped() {
        ValidationResult result = new ValidationResult()
        result.addFailure(new SimpleValidationFailure(null, 'Class cost type is required\nsecond line'))
        ValidationException invalid = new ValidationException(result)

        Assertions.assertSame(invalid, AssistantChangeSetService.validationCause(new CayenneRuntimeException('commit failed', invalid)))
        Assertions.assertNull(AssistantChangeSetService.validationCause(new CayenneRuntimeException('deadlock')))
        Assertions.assertEquals('Class cost type is required second line.', AssistantChangeSetService.describe(result))
    }

    @Test
    void executorWithoutTheStoreProposesNothing() {
        AssistantToolExecutor withoutStore = new AssistantToolExecutor(permissionService, preferences, cayenneService, registry)
        loginAs(BELLA_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = withoutStore.execute(call(CLASSES, '250.00'), false, new AssistantToolExecutor.RoleCache(), cards,
                new AssistantRequest(BELLA_ID, SESSION, REQUEST))

        Assertions.assertTrue(result.error)
        Assertions.assertEquals(AssistantToolExecutor.NO_REQUEST_REFUSED, result.content)
        Assertions.assertTrue(cards.empty)
    }

    @Test
    void permissionsAreCheckedAgainAtConfirm() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        // Bella's role can no longer edit budgets
        ObjectContext other = cayenneService.newContext
        ACLAccessKey budget = SelectById.query(ACLAccessKey, 101L).selectOne(other)
        budget.mask = 1
        other.commitChanges()
        loginAs(BELLA_ID)

        ForbiddenException refused = Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(403, refused.response.status)
        assertFees('220.00', '220.00', '220.00')
        // it still waits: it can be confirmed once the role allows it again
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
    }

    @Test
    void cardOffersNoConfirmWhenTheRoleCantMakeTheChange() {
        List<AssistantCard> cards = []

        ModelToolResult result = propose(VIC_ID, CLASSES, '250.00', false, cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertTrue(result.content.contains(AssistantToolExecutor.NOT_CONFIRMABLE_MESSAGE), result.content)
        AssistantChangeSet changeSet = cards[0].changeSet
        Assertions.assertFalse(changeSet.confirmable)
        Assertions.assertEquals([ProposeClassFeeTool.NOT_ALLOWED], changeSet.problems)

        Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)
        assertFees('220.00', '220.00', '220.00')
    }

    @Test
    void failedSaveChangesNothing() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        // the second class's fee can't be saved
        AssistantChangeSetService failing = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService) {
            @Override
            protected void commit(ObjectContext context) {
                ClassCost broken = ObjectSelect.query(ClassCost).where(ClassCost.ID.eq(12L)).selectOne(context)
                broken.flowType = null
                context.commitChanges()
            }
        }

        ClientErrorException failed = Assertions.assertThrows(ClientErrorException, { failing.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(400, failed.response.status)
        // the user is told why
        Assertions.assertTrue(message(failed).startsWith(AssistantChangeSetService.NOT_VALID_MSG), message(failed))
        Assertions.assertTrue(message(failed).length() > AssistantChangeSetService.NOT_VALID_MSG.length() + 2, message(failed))
        // all or nothing: the first class keeps its fee too
        assertFees('220.00', '220.00', '220.00')
        Assertions.assertTrue(auditsOf('ClassCost', [11L, 12L]).empty)
        Assertions.assertTrue(auditsOf('CourseClass', [1L, 2L]).empty)
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
    }

    /**
     * Check again on a card reads the status only: after a Confirm that failed before its commit it says proposed, and
     * it never applies the change set.
     */
    @Test
    void statusIsReadOnlyAndProposedAfterAFailedConfirm() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        AssistantChangeSetService failing = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService) {
            @Override
            protected void commit(ObjectContext context) {
                ClassCost broken = ObjectSelect.query(ClassCost).where(ClassCost.ID.eq(12L)).selectOne(context)
                broken.flowType = null
                context.commitChanges()
            }
        }
        Assertions.assertThrows(ClientErrorException, { failing.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, service.status(changeSet.id))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, service.status(changeSet.id))

        // nothing was applied by asking
        assertFees('220.00', '220.00', '220.00')
        Assertions.assertTrue(auditsOf('ClassCost', [11L, 12L]).empty)
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)

        // the user confirms it again, and the status says so
        service.confirm(changeSet.id)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.status(changeSet.id))

        // only the user's own, in this session
        when(users.getCurrentSessionId()).thenReturn('session-2')
        ClientErrorException otherSession = Assertions.assertThrows(ClientErrorException, { service.status(changeSet.id) } as Executable)
        Assertions.assertEquals(404, otherSession.response.status)
    }

    /**
     * The REST API's permissions resolve the routes the client calls, with the change set's id in the path.
     */
    @Test
    void changeSetRoutesAreConfigured() {
        loginAs(BELLA_ID)

        Assertions.assertTrue(permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/assistant/changeSet/0b9c2a7e-1d4f-4c1a-9e2b-3f5d6a7b8c9d', HttpMethod.GET).successful)
        Assertions.assertTrue(permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/assistant/changeSet/confirm', HttpMethod.POST).successful)
        Assertions.assertTrue(permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/assistant/changeSet/cancel', HttpMethod.POST).successful)
        // not a route: a status without the change set
        Assertions.assertFalse(permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/assistant/changeSet', HttpMethod.GET).successful)
    }

    @Test
    void changeSetsExpireWithTheSession() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')

        // never found in another session of the user, nor by another user
        Assertions.assertNull(store.findChangeSet(changeSet.id, BELLA_ID, 'session-2'))
        Assertions.assertNull(store.findChangeSet(changeSet.id, VIC_ID, SESSION))
        when(users.getCurrentSessionId()).thenReturn('session-2')
        ClientErrorException otherSession = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(404, otherSession.response.status)
        when(users.getCurrentSessionId()).thenReturn(SESSION)

        // the session ends: logout, kicked out or expired
        EventService events = new EventService()
        new AssistantLogoutListener(events, store)
        events.postEvent(SystemEvent.valueOf(SystemEventType.USER_LOGGED_OUT, new ObjectId(SystemUser.simpleName, SystemUser.ID_PK_COLUMN, BELLA_ID)))

        Assertions.assertEquals(AssistantChangeSet.Status.EXPIRED, changeSet.status)
        Assertions.assertNull(store.findChangeSet(changeSet.id, BELLA_ID, SESSION))
        ClientErrorException expired = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(404, expired.response.status)
        assertFees('220.00', '220.00', '220.00')
    }

    /**
     * Bella's role was lowered to View on the onCourse Assistant after the proposal: she can't confirm it or undo a
     * change any more, and nothing changes, but she can still cancel it.
     */
    @Test
    void roleWithViewOnTheAssistantCantConfirmOrUndo() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        AssistantAccess access = new AssistantAccess(preferences, permissionService)
        // her role has no setting for the assistant, so the default: Edit
        Assertions.assertEquals(AssistantAccess.Level.EDIT, access.levelOf(users.currentUser))

        ObjectContext context = cayenneService.newContext
        ACLAccessKey assistant = context.newObject(ACLAccessKey)
        assistant.role = SelectById.query(ACLRole, 10L).selectOne(context)
        assistant.keycode = KeyCode.ASSISTANT
        assistant.mask = Mask.VIEW
        context.commitChanges()
        loginAs(BELLA_ID)
        AssistantChangeSetService byRole = new AssistantChangeSetService(access, users, store, registry, config, cayenneService)

        [{ byRole.confirm(changeSet.id) }, { byRole.undo(changeSet.id) }].each { Closure decide ->
            ClientErrorException refused = Assertions.assertThrows(ClientErrorException, decide as Executable)
            Assertions.assertEquals(403, refused.response.status)
            Assertions.assertEquals(AssistantAccess.VIEW_ONLY_MSG, message(refused))
        }
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
        assertFees('220.00', '220.00', '220.00')

        Assertions.assertEquals(AssistantChangeSet.Status.CANCELLED, byRole.cancel(changeSet.id).status)
    }

    @Test
    void cancelledChangeSetCantBeConfirmed() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')

        Assertions.assertEquals(AssistantChangeSet.Status.CANCELLED, service.cancel(changeSet.id).status)

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.CANCELLED, conflictOf(refused).status)
        assertFees('220.00', '220.00', '220.00')
    }

    /**
     * The card's amounts come from the tax rate too: a rate changed since the proposal makes it stale.
     */
    @Test
    void taxRateChangedAfterTheProposalIsStale() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        ObjectContext other = cayenneService.newContext
        Tax gst = SelectById.query(Tax, 3L).selectOne(other)
        gst.rate = new BigDecimal('0.15')
        other.commitChanges()

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.STALE, conflictOf(refused).status)
        Assertions.assertEquals(AssistantChangeSet.Status.STALE, changeSet.status)
        Assertions.assertEquals(Money.of(new BigDecimal('200.00')), courseClass(1L).feeExGst)
        Assertions.assertEquals(Money.of(new BigDecimal('200.00')), courseClass(2L).feeExGst)
        Assertions.assertTrue(auditsOf('ClassCost', [11L, 12L]).empty)
    }

    @Test
    void paymentPlanAddedAfterTheProposalIsStale() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        ObjectContext other = cayenneService.newContext
        CourseClassPaymentPlanLine line = other.newObject(CourseClassPaymentPlanLine)
        line.courseClass = SelectById.query(CourseClass, 1L).selectOne(other)
        line.amount = Money.of(new BigDecimal('220.00'))
        line.dayOffset = 0
        other.commitChanges()

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(AssistantChangeSetStatusDTO.STALE, conflictOf(refused).status)
        Assertions.assertEquals(Money.of(new BigDecimal('200.00')), courseClass(1L).feeExGst)
    }

    /**
     * Once committed, a change set is applied whatever fails after: it is never offered for Confirm again.
     */
    @Test
    void failureAfterTheCommitLeavesItApplied() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        AssistantChangeSetService failingAfter = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService) {
            @Override
            protected void afterCommit(AssistantProposeTool tool, AssistantChangeSet applied) {
                throw new IllegalStateException('after the commit')
            }
        }

        AssistantChangeSet confirmed = failingAfter.confirm(changeSet.id)

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, confirmed.status)
        assertFees('250.00', '250.00', '220.00')
        ClientErrorException again = Assertions.assertThrows(ClientErrorException, { failingAfter.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(409, again.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, conflictOf(again).status)
        assertFees('250.00', '250.00', '220.00')
    }

    @Test
    void nothingIsProposedOrConfirmedWhileDataChangesAreOff() {
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        config.dataChanges = false

        // the model isn't offered the tool, and a call of it is refused
        Assertions.assertTrue(registry.definitions(false, true).empty)
        ModelToolResult result = propose(BELLA_ID, CLASSES, '260.00', false, [])
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.startsWith('There is no such tool'), result.content)
        Assertions.assertEquals(1, store.changeSetCount(BELLA_ID))

        // nor can a change set proposed before be confirmed
        ForbiddenException refused = Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetService.DATA_CHANGES_OFF_MSG,
                (refused.response.entity as ish.oncourse.server.api.v1.model.ValidationErrorDTO).errorMessage)
        assertFees('220.00', '220.00', '220.00')
    }

    @Test
    void guidanceOnlyIsEnforcedOnTheServer() {
        // the model isn't offered the tool with Guidance only on
        Assertions.assertEquals([ProposeClassFeeTool.NAME], registry.definitions(false, true)*.name)
        Assertions.assertTrue(registry.definitions(true, true).empty)

        // and a call of it is refused, whatever the client sends
        List<AssistantCard> cards = []
        ModelToolResult result = propose(BELLA_ID, CLASSES, '250.00', true, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertEquals(AssistantToolExecutor.GUIDANCE_ONLY_REFUSED, result.content)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals(0, store.changeSetCount(BELLA_ID))
    }

    @Test
    void proposalNeedsTheUsersMessage() {
        loginAs(BELLA_ID)

        ModelToolResult result = executor.execute(call(CLASSES, '250.00'), false, new AssistantToolExecutor.RoleCache(), [])

        Assertions.assertTrue(result.error)
        Assertions.assertEquals(AssistantToolExecutor.NO_REQUEST_REFUSED, result.content)
        Assertions.assertEquals(0, store.changeSetCount(BELLA_ID))
    }

    /**
     * A list of more classes than the batches of a proposal hold is refused before any class is read. By default a
     * card changes at most 50 records, and each class changes 2: the class and its fee, so 25 classes a batch, and
     * at most 10 batches (L-10).
     */
    @Test
    void moreClassesThanTheBatchesHoldAreRefusedBeforeTheyAreRead() {
        Assertions.assertEquals(50, config.maxRecordsPerChangeSet)
        List<String> many = (1..251).collect { int it -> "ATT1-${it}".toString() }

        ModelToolResult result = propose(BELLA_ID, many, '250.00', false, [])

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('Give at most 250 classes'), result.content)
        Assertions.assertTrue(result.content.contains('at most 50 records'), result.content)
        Assertions.assertEquals(0, store.changeSetCount(BELLA_ID))
    }

    /**
     * The records of a class fee are counted, the class and its ClassCost, against the configured limit: two classes
     * are four records, more than a card may change, so they are split into batches of one class (L-10), a card each
     * with its summary, which the user confirms one at a time, in order.
     */
    @Test
    void proposalOverTheConfiguredLimitIsSplitIntoBatches() {
        config.maxRecordsPerChangeSet = 3
        List<AssistantCard> cards = []

        ModelToolResult result = propose(BELLA_ID, CLASSES, '250.00', false, cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertTrue(result.content.contains(AssistantToolExecutor.BATCHES_MESSAGE), result.content)
        Assertions.assertEquals(2, cards.size())
        AssistantChangeSet first = cards[0].changeSet
        AssistantChangeSet second = cards[1].changeSet
        Assertions.assertEquals(['ATT1-123 Basic computer skills'], first.changes*.record)
        Assertions.assertEquals(['ATT1-124 Basic computer skills'], second.changes*.record)
        Assertions.assertEquals('Change the fee of ATT1-123 Basic computer skills to 250.00 (batch 1 of 2)', first.title)
        Assertions.assertEquals([1, 2], [first.batchNumber, second.batchNumber])
        Assertions.assertEquals([2, 2], [first.batchCount, second.batchCount])
        Assertions.assertTrue(second.batchSummary.startsWith('Batch 2 of 2: classes 2 to 2 of the 2 whose fee changes to 250.00.'),
                second.batchSummary)
        Assertions.assertNull(first.previousBatch)
        Assertions.assertSame(first, second.previousBatch)
        Assertions.assertEquals([2, 2], [first.recordCount, second.recordCount])
        // each batch's own figures: the other batch is no other class of the course
        Assertions.assertTrue(first.notAffected.contains('The 1 other class of the same course.'), first.notAffected.toString())
        Assertions.assertEquals(2, store.changeSetCount(BELLA_ID))

        // one at a time, in order: the second waits for the first
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(second.id) } as Executable)
        Assertions.assertEquals(403, refused.response.status)
        Assertions.assertEquals(String.format(AssistantChangeSetService.EARLIER_BATCH_MSG, 1), message(refused))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, second.status)
        assertFees('220.00', '220.00', '220.00')

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.confirm(first.id).status)
        assertFees('250.00', '220.00', '220.00')
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.confirm(second.id).status)
        assertFees('250.00', '250.00', '220.00')
    }

    /**
     * A batch after a cancelled one may be confirmed: the user decided the one before it.
     */
    @Test
    void batchAfterACancelledOneMayBeConfirmed() {
        config.maxRecordsPerChangeSet = 3
        List<AssistantCard> cards = []
        Assertions.assertFalse(propose(BELLA_ID, CLASSES, '250.00', false, cards).error)

        service.cancel(cards[0].changeSet.id)

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.confirm(cards[1].changeSet.id).status)
        assertFees('220.00', '250.00', '220.00')
    }

    /**
     * Every batch before it is decided first: a cancelled batch doesn't let a later one past an earlier one still
     * waiting.
     */
    @Test
    void batchWaitsForEveryBatchBeforeIt() {
        config.maxRecordsPerChangeSet = 3
        List<AssistantCard> cards = []
        Assertions.assertFalse(propose(BELLA_ID, CLASSES + ['ATT1-125'], '250.00', false, cards).error)
        Assertions.assertEquals(3, cards.size())

        service.cancel(cards[1].changeSet.id)
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(cards[2].changeSet.id) } as Executable)

        Assertions.assertEquals(String.format(AssistantChangeSetService.EARLIER_BATCH_MSG, 1), message(refused))
        assertFees('220.00', '220.00', '220.00')
    }

    /**
     * A job split into batches is kept only if all its batches fit next to the proposals the user has waiting: keeping
     * it must never drop one of its own batches. Otherwise the whole proposal is refused, and nothing is kept.
     */
    @Test
    void batchesThatDontFitNextToTheWaitingProposalsAreRefused() {
        config.maxRecordsPerChangeSet = 3
        List<AssistantChangeSet> waiting = (1..19).collect { int it ->
            new AssistantChangeSet("waiting-${it}".toString(), new AssistantRequest(BELLA_ID, SESSION, REQUEST),
                    ProposeClassFeeTool.NAME, 'Change the fee', [], [], [], [], System.currentTimeMillis())
        }
        waiting.each { AssistantChangeSet it -> store.addChangeSet(it) }
        List<AssistantCard> cards = []

        ModelToolResult result = propose(BELLA_ID, CLASSES, '250.00', false, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains(String.format(AssistantToolExecutor.TOO_MANY_WAITING_MESSAGE, 19, 2,
                AssistantConversationStore.MAX_CHANGE_SETS_PER_USER)), result.content)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals(19, store.changeSetCount(BELLA_ID))
        Assertions.assertTrue(waiting.every { AssistantChangeSet it -> it.status == AssistantChangeSet.Status.PROPOSED })

        // once one is cancelled, both batches fit: none of the waiting ones is dropped
        waiting[0].moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.CANCELLED)
        Assertions.assertFalse(propose(BELLA_ID, CLASSES, '250.00', false, cards).error)
        Assertions.assertEquals(2, cards.size())
        Assertions.assertTrue(waiting.drop(1).every { AssistantChangeSet it -> it.status == AssistantChangeSet.Status.PROPOSED })
        Assertions.assertTrue(cards.every { AssistantCard it -> it.changeSet.status == AssistantChangeSet.Status.PROPOSED })

        // proposed again in the same reply: the 2 batches it replaces make room for the new ones, and the user's other
        // 18 proposals all stay
        List<AssistantChangeSet> replaced = cards*.changeSet
        Assertions.assertFalse(propose(BELLA_ID, CLASSES, '260.00', false, cards).error)
        Assertions.assertEquals(2, cards.size())
        Assertions.assertTrue(replaced.every { AssistantChangeSet it -> it.status == AssistantChangeSet.Status.CANCELLED })
        Assertions.assertTrue(waiting.drop(1).every { AssistantChangeSet it -> it.status == AssistantChangeSet.Status.PROPOSED })
        Assertions.assertTrue(cards.every { AssistantCard it -> it.changeSet.status == AssistantChangeSet.Status.PROPOSED })
        Assertions.assertEquals(20, store.changeSetCount(BELLA_ID))
    }

    /**
     * Proposals waiting in the user's other conversations count too, up to the most that may wait together: with 20
     * waiting, a job of 2 batches is refused, changing nothing.
     */
    @Test
    void batchesAreRefusedWithTheMostProposalsWaitingInAnyConversation() {
        config.maxRecordsPerChangeSet = 3
        List<AssistantChangeSet> waiting = waitingProposals(AssistantConversationStore.MAX_CHANGE_SETS_PER_USER, 'other-conversation')
        List<AssistantCard> cards = []

        ModelToolResult result = propose(BELLA_ID, CLASSES, '250.00', false, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('the user has 20 proposals waiting'), result.content)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals(20, store.changeSetCount(BELLA_ID))
        Assertions.assertTrue(waiting.every { AssistantChangeSet it -> it.status == AssistantChangeSet.Status.PROPOSED })
    }

    /**
     * A proposal card of the reply whose change set the store no longer holds, e.g. dropped as idle, makes no room:
     * only replaced change sets the store holds are left out of the count. The card stays when refused.
     */
    @Test
    void aReplacedProposalTheStoreNoLongerHoldsMakesNoRoom() {
        config.maxRecordsPerChangeSet = 3
        waitingProposals(19, null)
        AssistantChangeSet dropped = new AssistantChangeSet('dropped', new AssistantRequest(BELLA_ID, SESSION, REQUEST),
                ProposeClassFeeTool.NAME, 'Change the fee', [], [], [], [], System.currentTimeMillis())
        List<AssistantCard> cards = [AssistantCard.forReview(dropped)]

        ModelToolResult result = propose(BELLA_ID, CLASSES, '250.00', false, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('the user has 19 proposals waiting'), result.content)
        Assertions.assertEquals([dropped], cards*.changeSet)
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, dropped.status)
        Assertions.assertEquals(19, store.changeSetCount(BELLA_ID))
    }

    private List<AssistantChangeSet> waitingProposals(int count, String conversationId) {
        List<AssistantChangeSet> waiting = (1..count).collect { int it ->
            new AssistantChangeSet("waiting-${it}".toString(), new AssistantRequest(BELLA_ID, SESSION, REQUEST, conversationId),
                    ProposeClassFeeTool.NAME, 'Change the fee', [], [], [], [], System.currentTimeMillis())
        }
        waiting.each { AssistantChangeSet it -> store.addChangeSet(it) }
        return waiting
    }

    /**
     * An earlier batch that expired, e.g. dropped as the user had too many proposals waiting, was never decided: the
     * batch after it isn't confirmed past it, it expires too, and nothing is changed.
     */
    @Test
    void batchAfterAnExpiredOneExpiresToo() {
        config.maxRecordsPerChangeSet = 3
        List<AssistantCard> cards = []
        Assertions.assertFalse(propose(BELLA_ID, CLASSES, '250.00', false, cards).error)
        AssistantChangeSet first = cards[0].changeSet
        AssistantChangeSet second = cards[1].changeSet

        first.expire()
        store.removeChangeSet(first)
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(second.id) } as Executable)

        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.EXPIRED, conflictOf(refused).status)
        Assertions.assertEquals(String.format(AssistantChangeSetService.EARLIER_BATCH_EXPIRED_MSG, 1), conflictOf(refused).errorMessage)
        Assertions.assertTrue(conflictOf(refused).errorMessage.startsWith('Batch 1 of this change expired before it was confirmed, ' +
                'so this batch has expired too and nothing was changed.'), conflictOf(refused).errorMessage)
        Assertions.assertEquals(AssistantChangeSet.Status.EXPIRED, second.status)
        Assertions.assertNull(store.findChangeSet(second.id, BELLA_ID, SESSION))
        assertFees('220.00', '220.00', '220.00')
    }

    /**
     * An earlier batch the user confirmed stays decided once it leaves the store, e.g. it may no longer be undone: the
     * batch after it is confirmed.
     */
    @Test
    void batchAfterAnAppliedOneDroppedFromTheStoreIsConfirmed() {
        config.maxRecordsPerChangeSet = 3
        List<AssistantCard> cards = []
        Assertions.assertFalse(propose(BELLA_ID, CLASSES, '250.00', false, cards).error)
        AssistantChangeSet first = cards[0].changeSet
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.confirm(first.id).status)

        first.expire()
        store.removeChangeSet(first)

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.confirm(cards[1].changeSet.id).status)
        assertFees('250.00', '250.00', '220.00')
    }

    /**
     * A class whose own records are more than a card may change is refused, as batches of one class are too.
     */
    @Test
    void proposalOverTheConfiguredLimitForOneClassIsRefused() {
        config.maxRecordsPerChangeSet = 1
        List<AssistantCard> cards = []

        ModelToolResult result = propose(BELLA_ID, CLASSES, '250.00', false, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('This change would write 2 records'), result.content)
        Assertions.assertTrue(result.content.contains('at most 1 records') || result.content.contains('at most 1 record'), result.content)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals(0, store.changeSetCount(BELLA_ID))
    }

    @Test
    void proposalAtTheLimitIsShown() {
        config.maxRecordsPerChangeSet = 4

        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')

        Assertions.assertEquals(4, changeSet.recordCount)
        Assertions.assertEquals(['CourseClass 1', 'ClassCost 11'], changeSet.changes[0].writtenRecords)
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
    }

    /**
     * Confirm checks the limit again, so it never writes more records than the server allows.
     */
    @Test
    void confirmChecksTheLimitAgain() {
        config.maxRecordsPerChangeSet = 4
        AssistantChangeSet changeSet = proposed(BELLA_ID, CLASSES, '250.00')
        config.maxRecordsPerChangeSet = 3

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(403, refused.response.status)
        Assertions.assertEquals(String.format(AssistantChangeSetService.TOO_MANY_RECORDS_MSG, 4, 3), message(refused))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
        assertFees('220.00', '220.00', '220.00')
    }

    private ModelToolResult propose(Long userId, List<String> classes, String fee, boolean guidanceOnly, List<AssistantCard> cards) {
        loginAs(userId)
        return executor.execute(call(classes, fee), guidanceOnly, new AssistantToolExecutor.RoleCache(), cards,
                new AssistantRequest(userId, SESSION, REQUEST))
    }

    private AssistantChangeSet proposed(Long userId, List<String> classes, String fee) {
        List<AssistantCard> cards = []
        ModelToolResult result = propose(userId, classes, fee, false, cards)
        Assertions.assertFalse(result.error, result.content)
        return cards[0].changeSet
    }

    private static AssistantChangeSetResultDTO conflictOf(ClientErrorException e) {
        return e.response.entity as AssistantChangeSetResultDTO
    }

    private static String message(ClientErrorException e) {
        return (e.response.entity as ish.oncourse.server.api.v1.model.ValidationErrorDTO).errorMessage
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

    private static ModelToolCall call(List<String> classes, String fee) {
        return new ModelToolCall('call-1', ProposeClassFeeTool.NAME, [classes: classes, fee: fee] as Map<String, Object>)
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

    private Audit lastAudit(String entityName, Long entityId) {
        flushAudits()
        Audit audit = ObjectSelect.query(Audit)
                .where(Audit.ENTITY_IDENTIFIER.eq(entityName))
                .and(Audit.ENTITY_ID.eq(entityId))
                .and(Audit.ACTION.eq(AuditAction.UPDATE))
                .orderBy(Audit.ID.desc())
                .selectFirst(cayenneService.newContext)
        Assertions.assertNotNull(audit, "No update audit for $entityName $entityId".toString())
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
