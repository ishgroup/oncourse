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
import ish.oncourse.aql.AqlService
import ish.oncourse.server.AuditListener
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.v1.model.AssistantChangeSetResultDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetStatusDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantLink
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.CountRecordsTool
import ish.oncourse.server.assistant.tool.FilterListTool
import ish.oncourse.server.assistant.tool.ProposeSavedFilterTool
import ish.oncourse.server.assistant.tool.UndoLastChangeTool
import ish.oncourse.server.cayenne.ACLAccessKey
import ish.oncourse.server.cayenne.ACLRole
import ish.oncourse.server.cayenne.Audit
import ish.oncourse.server.cayenne.SavedFind
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.AuditService
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.types.AuditAction
import ish.oncourse.types.AuditSource
import org.apache.cayenne.Cayenne
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import javax.ws.rs.ClientErrorException
import javax.ws.rs.ForbiddenException
import java.sql.Connection
import java.sql.PreparedStatement
import java.util.concurrent.TimeUnit

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Saving an AQL search as a filter of a list through a review card: nothing is saved before the user confirms, an
 * invalid search is never proposed nor saved, the user's permission to save filters of the list is checked at the
 * proposal and again at Confirm, and the saved filter is audited as the assistant's. Users, roles and the saved filter
 * already there: see assistantSavedFilterDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantSavedFilterDataSet.xml')
class AssistantSavedFilterTest extends TestWithDatabase {

    private static final Long FIONA_ID = 2L
    private static final Long NORA_ID = 3L
    private static final Long GARY_ID = 4L

    private static final String SESSION = 'session-1'
    private static final String REQUEST = 'Save this search as a filter of the Classes list (CourseClass): isCancelled is true'
    private static final String AQL = 'isCancelled is true'
    private static final String NAME = 'Cancelled classes'

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private AssistantConfig config
    private AssistantConversationStore store
    private AssistantToolRegistry registry
    private AssistantToolExecutor executor
    private AssistantChangeSetService service
    private ProposeSavedFilterTool tool
    private AqlService aqlService
    private CountRecordsTool countRecords

    @BeforeAll
    void registerAuditListener() {
        // TestModule binds a mock AuditListener, register the real one the way CayenneListenersService does: it audits
        // created records
        getCayenneService().addListener(new AuditListener(injector.getInstance(AuditService)))
    }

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
        aqlService = injector.getInstance(AqlService)
        countRecords = new CountRecordsTool(cayenneService, aqlService)
        tool = new ProposeSavedFilterTool(cayenneService, aqlService, permissionService, countRecords, config)
        registry = new AssistantToolRegistry([tool as AssistantTool])
        executor = new AssistantToolExecutor(permissionService, preferences, cayenneService, registry, store)
        service = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService)
    }

    @Test
    void proposalShowsTheFilterAndSavesNothing() {
        List<AssistantCard> cards = []

        ModelToolResult result = propose(FIONA_ID, AQL, NAME, false, false, cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertTrue(result.content.contains(AssistantToolExecutor.PROPOSED_MESSAGE), result.content)
        Assertions.assertEquals(1, cards.size())
        Assertions.assertTrue(cards[0].reviewCard)
        AssistantChangeSet changeSet = cards[0].changeSet
        Assertions.assertEquals('Save the filter "Cancelled classes" of the Classes list', changeSet.title)
        Assertions.assertTrue(changeSet.confirmable, changeSet.problems.toString())
        Assertions.assertEquals(REQUEST, changeSet.requestText)
        Assertions.assertEquals(1, changeSet.changes.size())
        AssistantChangeSet.Change change = changeSet.changes[0]
        Assertions.assertEquals('SavedFind', change.entity)
        Assertions.assertNull(change.entityId)
        Assertions.assertEquals('Filter "Cancelled classes" of the Classes list', change.record)
        Assertions.assertEquals(ProposeSavedFilterTool.FIELD, change.field)
        Assertions.assertNull(change.before)
        Assertions.assertEquals(AQL, change.after)
        Assertions.assertTrue(changeSet.notAffected.contains('Other users: the filter is shown only to you.'), changeSet.notAffected.toString())
        // no classes in the dataset
        Assertions.assertEquals([ProposeSavedFilterTool.NO_RECORDS], changeSet.warnings)
        Assertions.assertSame(changeSet, store.findChangeSet(changeSet.id, FIONA_ID, SESSION))

        // nothing is saved and nothing is audited until the user confirms
        Assertions.assertNull(savedFilter(NAME))
        Assertions.assertTrue(createAudits().empty)
    }

    @Test
    void confirmSavesTheFilterForTheUserAndAuditsItAsTheAssistant() {
        AssistantChangeSet changeSet = proposed(FIONA_ID, AQL, NAME, false)

        AssistantChangeSet confirmed = service.confirm(changeSet.id)

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, confirmed.status)
        SavedFind saved = savedFilter(NAME)
        Assertions.assertNotNull(saved)
        Assertions.assertEquals(AQL, saved.aqlExpressionString)
        Assertions.assertEquals('CourseClass', saved.tableName)
        // shown only to Fiona, as the list's Save filter does for "only me"
        Assertions.assertEquals(FIONA_ID, saved.systemUser?.id)

        List<Audit> audits = createAudits()
        Assertions.assertEquals(1, audits.size())
        Audit audit = audits[0]
        Assertions.assertEquals(Cayenne.longPKForObject(saved), audit.entityId)
        Assertions.assertEquals(AuditSource.ASSISTANT, audit.source)
        Assertions.assertEquals(REQUEST, audit.requestText)
        Assertions.assertEquals(changeSet.id, audit.changeSetRef)
        // the audit's user comes from the server's user service, which this test doesn't replace: not checked here
        Assertions.assertEquals(AQL, audit.after['aqlExpressionString'])

        // once only
        ClientErrorException again = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(409, again.response.status)
        // the dataset's filter and this one
        Assertions.assertEquals(2, filterCount())
    }

    /**
     * Undo (A-21) deletes the filter the assistant saved, while it is as saved, audited as a delete by the assistant.
     * Nothing is ever restored: a proposal never replaces a filter, as a name the list has is refused.
     */
    @Test
    void undoDeletesTheSavedFilter() {
        AssistantChangeSet changeSet = proposed(FIONA_ID, AQL, NAME, false)
        service.confirm(changeSet.id)
        Long id = Cayenne.longPKForObject(savedFilter(NAME))
        Assertions.assertTrue(changeSet.undoable)

        AssistantChangeSet undone = service.undo(changeSet.id)

        Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, undone.status)
        Assertions.assertNull(savedFilter(NAME))
        // the dataset's filter only
        Assertions.assertEquals(1, filterCount())
        injector.getInstance(AuditService).executorService.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        Audit deleted = ObjectSelect.query(Audit)
                .where(Audit.ENTITY_IDENTIFIER.eq('SavedFind'))
                .and(Audit.ENTITY_ID.eq(id))
                .and(Audit.ACTION.eq(AuditAction.DELETE))
                .selectOne(cayenneService.newContext)
        Assertions.assertEquals(AuditSource.ASSISTANT, deleted.source)
        Assertions.assertEquals(changeSet.id, deleted.changeSetRef)
    }

    /**
     * A filter shown only to another user since it was saved is theirs: Undo says so, rather than that it changed, and
     * deletes nothing.
     */
    @Test
    void undoIsRefusedOnceTheFilterIsAnotherUsers() {
        AssistantChangeSet changeSet = proposed(FIONA_ID, AQL, NAME, false)
        service.confirm(changeSet.id)
        ObjectContext other = cayenneService.newContext
        SavedFind saved = ObjectSelect.query(SavedFind).where(SavedFind.NAME.eq(NAME)).selectOne(other)
        saved.systemUser = SelectById.query(SystemUser, NORA_ID).selectOne(other)
        other.commitChanges()

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)

        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(ProposeSavedFilterTool.UNDO_OTHERS, (refused.response.entity as AssistantChangeSetResultDTO).errorMessage)
        Assertions.assertFalse(changeSet.undoable)
        Assertions.assertNotNull(savedFilter(NAME))
    }

    /**
     * A filter changed since it was saved is someone's work: Undo is refused, saying why, and deletes nothing.
     */
    @Test
    void undoIsRefusedOnceTheFilterChanged() {
        AssistantChangeSet changeSet = proposed(FIONA_ID, AQL, NAME, false)
        service.confirm(changeSet.id)
        ObjectContext other = cayenneService.newContext
        SavedFind saved = ObjectSelect.query(SavedFind).where(SavedFind.NAME.eq(NAME)).selectOne(other)
        saved.aqlExpressionString = 'isCancelled is false'
        other.commitChanges()

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)

        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(ProposeSavedFilterTool.UNDO_CHANGED, (refused.response.entity as AssistantChangeSetResultDTO).errorMessage)
        Assertions.assertFalse(changeSet.undoable)
        Assertions.assertNotNull(savedFilter(NAME))
    }

    /**
     * "Undo that": the model's tool shows the review card of the latest change of the conversation again, with its
     * Undo, and undoes nothing; once it can't be undone, there is no card and the model is told why.
     */
    @Test
    void undoThatShowsTheCardOfTheLatestChangeAndUndoesNothing() {
        UndoLastChangeTool undoTool = new UndoLastChangeTool(config)
        registry = new AssistantToolRegistry([tool as AssistantTool, undoTool as AssistantTool])
        executor = new AssistantToolExecutor(permissionService, preferences, cayenneService, registry, store)
        service = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService)
        loginAs(FIONA_ID)
        AssistantConversationStore.Conversation conversation = store.start(FIONA_ID, SESSION)
        store.save(conversation)
        AssistantRequest request = new AssistantRequest(FIONA_ID, SESSION, 'Undo that', conversation.id)
        ModelToolCall undoCall = new ModelToolCall('call-2', UndoLastChangeTool.NAME, [:] as Map<String, Object>)

        // nothing confirmed in the conversation yet
        List<AssistantCard> none = []
        ModelToolResult nothing = executor.execute(undoCall, false, new AssistantToolExecutor.RoleCache(), none, request)
        Assertions.assertFalse(nothing.error, nothing.content)
        Assertions.assertTrue(nothing.content.contains('Nothing to undo'), nothing.content)
        Assertions.assertTrue(none.empty)

        List<AssistantCard> proposal = []
        executor.execute(call(AQL, NAME, false), false, new AssistantToolExecutor.RoleCache(), proposal,
                new AssistantRequest(FIONA_ID, SESSION, REQUEST, conversation.id))
        AssistantChangeSet changeSet = proposal[0].changeSet
        service.confirm(changeSet.id)

        List<AssistantCard> cards = []
        ModelToolResult offered = executor.execute(undoCall, false, new AssistantToolExecutor.RoleCache(), cards, request)

        Assertions.assertFalse(offered.error, offered.content)
        Assertions.assertTrue(offered.content.contains(AssistantToolExecutor.UNDO_OFFERED), offered.content)
        Assertions.assertEquals(1, cards.size())
        Assertions.assertTrue(cards[0].reviewCard)
        Assertions.assertTrue(cards[0].undoOffer)
        Assertions.assertSame(changeSet, cards[0].changeSet)
        // nothing undone: only the user's click on Undo does it
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, changeSet.status)
        Assertions.assertNotNull(savedFilter(NAME))
        // dropping the reply's proposals leaves the change it offers to undo as it is
        executor.discardProposals(cards)
        Assertions.assertSame(changeSet, store.findChangeSet(changeSet.id, FIONA_ID, SESSION))

        // the input is checked: the tool takes none
        ModelToolResult withInput = executor.execute(new ModelToolCall('call-3', UndoLastChangeTool.NAME, [id: changeSet.id] as Map<String, Object>),
                false, new AssistantToolExecutor.RoleCache(), [], request)
        Assertions.assertTrue(withInput.error)

        // once undone, saying so, without a card
        service.undo(changeSet.id)
        List<AssistantCard> after = []
        ModelToolResult undone = executor.execute(undoCall, false, new AssistantToolExecutor.RoleCache(), after, request)
        Assertions.assertTrue(undone.content.contains(AssistantChangeSetService.UNDONE_MSG), undone.content)
        Assertions.assertTrue(after.empty)

        // another conversation has nothing to undo
        ModelToolResult other = executor.execute(undoCall, false, new AssistantToolExecutor.RoleCache(), [],
                new AssistantRequest(FIONA_ID, SESSION, 'Undo that', 'another-conversation'))
        Assertions.assertTrue(other.content.contains('Nothing to undo'), other.content)
    }

    @Test
    void sharedFilterIsShownToAllUsers() {
        AssistantChangeSet changeSet = proposed(FIONA_ID, AQL, NAME, true)
        // who else sees it is counted from the users as they are now (G-07): the other active users
        long others = ObjectSelect.query(SystemUser).where(SystemUser.IS_ACTIVE.isTrue()).and(SystemUser.ID.ne(FIONA_ID))
                .selectCount(cayenneService.newContext)
        Assertions.assertTrue(others > 0L)
        Assertions.assertTrue(changeSet.warnings.contains("All users who can view Classes will see this filter: onCourse has ${others} other active user${others == 1L ? "" : "s"} now.".toString()),
                changeSet.warnings.toString())

        service.confirm(changeSet.id)

        SavedFind saved = savedFilter(NAME)
        Assertions.assertNotNull(saved)
        Assertions.assertNull(saved.systemUser)
    }

    @Test
    void invalidSearchIsNeverProposed() {
        List<AssistantCard> cards = []

        ModelToolResult result = propose(FIONA_ID, 'isCancelled is maybe and', NAME, false, false, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('AQL errors'), result.content)
        Assertions.assertTrue(result.content.contains('nothing was proposed'), result.content)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals(0, store.changeSetCount(FIONA_ID))
        Assertions.assertNull(savedFilter(NAME))
    }

    /**
     * A search that became invalid since the proposal, e.g. as a custom field it reads was removed, is refused at
     * Confirm with the compiler errors, and nothing is saved.
     */
    @Test
    void invalidSearchIsRefusedAtConfirm() {
        loginAs(FIONA_ID)
        AssistantChangeSet changeSet = new AssistantChangeSet(UUID.randomUUID().toString(),
                new AssistantRequest(FIONA_ID, SESSION, REQUEST), ProposeSavedFilterTool.NAME, 'Save the filter', [
                new AssistantChangeSet.Change('SavedFind', null, 'Filter', ProposeSavedFilterTool.FIELD, null, 'customField.gone is 1',
                        [entity: 'CourseClass', aql: 'customField.gone is 1', name: NAME, shared: false] as Map<String, Object>,
                        Collections.<String, Map<String, Object>>emptyMap())],
                [], [], [], System.currentTimeMillis())
        store.addChangeSet(changeSet)

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(400, refused.response.status)
        String message = (refused.response.entity as ValidationErrorDTO).errorMessage
        Assertions.assertTrue(message.startsWith(AssistantChangeSetService.NOT_VALID_MSG), message)
        Assertions.assertTrue(message.contains('The search is no longer valid'), message)
        Assertions.assertNull(savedFilter(NAME))
        Assertions.assertTrue(createAudits().empty)
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
    }

    @Test
    void userWhoCantViewTheListCantProposeIt() {
        List<AssistantCard> cards = []

        ModelToolResult result = propose(NORA_ID, AQL, NAME, false, false, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.startsWith('Refused'), result.content)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals(0, store.changeSetCount(NORA_ID))
    }

    @Test
    void permissionsAreCheckedAgainAtConfirm() {
        AssistantChangeSet changeSet = proposed(FIONA_ID, AQL, NAME, false)
        // Fiona's role can no longer view classes, nor save their filters
        ObjectContext other = cayenneService.newContext
        other.deleteObject(SelectById.query(ACLAccessKey, 100L).selectOne(other))
        other.commitChanges()
        loginAs(FIONA_ID)

        ForbiddenException refused = Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(ProposeSavedFilterTool.NOT_ALLOWED, (refused.response.entity as ValidationErrorDTO).errorMessage)
        Assertions.assertNull(savedFilter(NAME))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
    }

    @Test
    void nameOfAFilterTheListHasIsRefused() {
        // at the proposal: the model is told to choose another name
        ModelToolResult result = propose(FIONA_ID, AQL, 'Not cancelled', false, false, [])
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('Choose another name'), result.content)
        Assertions.assertEquals(0, store.changeSetCount(FIONA_ID))

        // saved by someone else since the proposal: the change set is stale, and nothing more is saved
        AssistantChangeSet changeSet = proposed(FIONA_ID, AQL, NAME, false)
        ObjectContext other = cayenneService.newContext
        SavedFind theirs = other.newObject(SavedFind)
        theirs.name = NAME
        theirs.tableName = 'CourseClass'
        theirs.aqlExpressionString = 'isCancelled is false'
        other.commitChanges()

        ClientErrorException stale = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(409, stale.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.STALE, (stale.response.entity as AssistantChangeSetResultDTO).status)
        Assertions.assertEquals(1, ObjectSelect.query(SavedFind).where(SavedFind.NAME.eq(NAME)).selectCount(cayenneService.newContext))
    }

    /**
     * A filter shown only to its user is never saved without that user, as it would be shown to every user: without
     * the user, the card offers no Confirm.
     */
    @Test
    void privateFilterWithoutItsUserIsNotConfirmable() {
        loginAs(GARY_ID)
        deleteUser(GARY_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = executor.execute(call(AQL, NAME, false), false, new AssistantToolExecutor.RoleCache(), cards,
                new AssistantRequest(GARY_ID, SESSION, REQUEST))

        Assertions.assertFalse(result.error, result.content)
        AssistantChangeSet changeSet = cards[0].changeSet
        Assertions.assertFalse(changeSet.confirmable)
        Assertions.assertTrue(changeSet.problems.contains(ProposeSavedFilterTool.NO_OWNER), changeSet.problems.toString())
        Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertNull(savedFilter(NAME))
    }

    /**
     * The user is gone between the proposal and Confirm: refused, and nothing is saved.
     */
    @Test
    void privateFilterWithoutItsUserIsRefusedAtConfirm() {
        loginAs(GARY_ID)
        List<AssistantCard> cards = []
        ModelToolResult result = executor.execute(call(AQL, NAME, false), false, new AssistantToolExecutor.RoleCache(), cards,
                new AssistantRequest(GARY_ID, SESSION, REQUEST))
        Assertions.assertFalse(result.error, result.content)
        AssistantChangeSet changeSet = cards[0].changeSet
        Assertions.assertTrue(changeSet.confirmable, changeSet.problems.toString())
        deleteUser(GARY_ID)

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(400, refused.response.status)
        String message = (refused.response.entity as ValidationErrorDTO).errorMessage
        Assertions.assertTrue(message.contains(ProposeSavedFilterTool.NO_OWNER), message)
        Assertions.assertNull(savedFilter(NAME))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
    }

    @Test
    void invalidNamesAreRefused() {
        ModelToolResult result = propose(FIONA_ID, AQL, 'Cancelled <script>', false, false, [])

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.startsWith('Give a name'), result.content)
        Assertions.assertEquals(0, store.changeSetCount(FIONA_ID))
    }

    @Test
    void nothingIsProposedOrConfirmedWhileDataChangesAreOff() {
        AssistantChangeSet changeSet = proposed(FIONA_ID, AQL, NAME, false)
        config.dataChanges = false

        Assertions.assertTrue(registry.definitions(false, true).empty)
        ModelToolResult result = propose(FIONA_ID, AQL, 'Another name', false, false, [])
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.startsWith('There is no such tool'), result.content)

        ForbiddenException refused = Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetService.DATA_CHANGES_OFF_MSG, (refused.response.entity as ValidationErrorDTO).errorMessage)
        Assertions.assertNull(savedFilter(NAME))
    }

    @Test
    void guidanceOnlyIsEnforcedOnTheServer() {
        Assertions.assertTrue(registry.definitions(true, true).empty)
        List<AssistantCard> cards = []

        ModelToolResult result = propose(FIONA_ID, AQL, NAME, false, true, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals(0, store.changeSetCount(FIONA_ID))
    }

    /**
     * Through the tool loop, as the model asks for it: the reply carries the review card, and nothing is saved.
     */
    @Test
    void modelProposesTheFilterAndOnlyTheUserSavesIt() {
        loginAs(FIONA_ID)
        ScriptedModelProvider fake = new ScriptedModelProvider([
                'tool:propose_saved_filter {"entity": "CourseClass", "aql": "isCancelled is true", "name": "Cancelled classes", "shared": false}',
                'The card proposes saving the filter Cancelled classes.'])
        List<AssistantCard> cards = []

        ModelReply reply = new AssistantToolLoop(config, registry, executor).reply(fake, 'system',
                [ModelMessage.user(REQUEST)], false, cards, new AssistantRequest(FIONA_ID, SESSION, REQUEST))

        Assertions.assertEquals('The card proposes saving the filter Cancelled classes.', reply.text)
        Assertions.assertEquals(1, cards.size())
        Assertions.assertTrue(cards[0].reviewCard)
        Assertions.assertNull(savedFilter(NAME))

        service.confirm(cards[0].changeSet.id)
        Assertions.assertNotNull(savedFilter(NAME))
    }

    /**
     * The filter card offers Save as filter only when the assistant may propose it: data changes on and the user's role
     * may save filters of the list.
     */
    @Test
    void filterCardOffersSaveOnlyWhenItCanBeProposed() {
        FilterListTool filterList = new FilterListTool(cayenneService, aqlService, countRecords, tool)
        Map<String, Object> input = [entity: 'CourseClass', aql: AQL, explanation: 'Cancelled classes'] as Map<String, Object>

        loginAs(FIONA_ID)
        Assertions.assertTrue((filterList.run(input) as AssistantLink).card.canSave)

        config.dataChanges = false
        Assertions.assertFalse((filterList.run(input) as AssistantLink).card.canSave)

        config.dataChanges = true
        loginAs(NORA_ID)
        Assertions.assertFalse((filterList.run(input) as AssistantLink).card.canSave)

        // Fiona's role lets her use the assistant only to look things up
        ObjectContext context = cayenneService.newContext
        ACLAccessKey assistant = context.newObject(ACLAccessKey)
        assistant.role = SelectById.query(ACLRole, 10L).selectOne(context)
        assistant.keycode = KeyCode.ASSISTANT
        assistant.mask = Mask.VIEW
        context.commitChanges()
        loginAs(FIONA_ID)
        Assertions.assertFalse((filterList.run(input) as AssistantLink).card.canSave)
        Assertions.assertFalse(tool.maySave('CourseClass'))
    }

    private ModelToolResult propose(Long userId, String aql, String name, boolean shared, boolean guidanceOnly,
                                    List<AssistantCard> cards) {
        loginAs(userId)
        return executor.execute(call(aql, name, shared), guidanceOnly, new AssistantToolExecutor.RoleCache(), cards,
                new AssistantRequest(userId, SESSION, REQUEST))
    }

    private static ModelToolCall call(String aql, String name, boolean shared) {
        return new ModelToolCall('call-1', ProposeSavedFilterTool.NAME,
                [entity: 'CourseClass', aql: aql, name: name, shared: shared] as Map<String, Object>)
    }

    /**
     * Deletes the user on a connection of its own, while the session still has them as the current user.
     */
    private void deleteUser(Long id) {
        Connection connection = cayenneService.dataSource.connection
        try {
            connection.autoCommit = true
            PreparedStatement statement = connection.prepareStatement('DELETE FROM SystemUser WHERE id = ?')
            statement.setLong(1, id)
            Assertions.assertEquals(1, statement.executeUpdate())
        } finally {
            connection.close()
        }
    }

    private AssistantChangeSet proposed(Long userId, String aql, String name, boolean shared) {
        List<AssistantCard> cards = []
        ModelToolResult result = propose(userId, aql, name, shared, false, cards)
        Assertions.assertFalse(result.error, result.content)
        return cards[0].changeSet
    }

    /**
     * Logs the user in with their roles as they are now in the database.
     */
    private void loginAs(Long id) {
        SystemUser user = SelectById.query(SystemUser, id).selectOne(cayenneService.newContext)
        when(users.getCurrentUser()).thenReturn(user)
    }

    private SavedFind savedFilter(String name) {
        return ObjectSelect.query(SavedFind).where(SavedFind.NAME.eq(name)).selectFirst(cayenneService.newContext)
    }

    private long filterCount() {
        return ObjectSelect.query(SavedFind).selectCount(cayenneService.newContext)
    }

    private List<Audit> createAudits() {
        // audit entries are inserted by a single thread executor: once a task submitted now has run, all earlier ones have too
        injector.getInstance(AuditService).executorService.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        return ObjectSelect.query(Audit)
                .where(Audit.ENTITY_IDENTIFIER.eq('SavedFind'))
                .and(Audit.ACTION.eq(AuditAction.CREATE))
                .select(cayenneService.newContext)
    }
}
