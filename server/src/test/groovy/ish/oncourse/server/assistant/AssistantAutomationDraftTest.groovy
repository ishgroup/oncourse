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
import ish.common.types.AutomationStatus
import ish.common.types.KeyCode
import ish.common.types.MessageType
import ish.common.types.TriggerType
import ish.oncourse.aql.AqlService
import ish.oncourse.server.AuditListener
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.function.EntityFunctions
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
import ish.oncourse.server.assistant.tool.AssistantDenyList
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.AutomationBlocks
import ish.oncourse.server.assistant.tool.CheckConflictsTool
import ish.oncourse.server.assistant.tool.CountRecordsTool
import ish.oncourse.server.assistant.tool.DraftMessageTool
import ish.oncourse.server.assistant.tool.FilterListTool
import ish.oncourse.server.assistant.tool.FindAvailableTutorsTool
import ish.oncourse.server.assistant.tool.FindFreeRoomsTool
import ish.oncourse.server.assistant.tool.LinkToRecordTool
import ish.oncourse.server.assistant.tool.PrefillScreenTool
import ish.oncourse.server.assistant.tool.OfferChoicesTool
import ish.oncourse.server.assistant.tool.PrefillDuplicateClassesTool
import ish.oncourse.server.assistant.tool.PrefillNewCourseTool
import ish.oncourse.server.assistant.tool.PrefillNewEmailTemplateTool
import ish.oncourse.server.assistant.tool.ProposeAutomationTool
import ish.oncourse.server.assistant.tool.PlanScheduleTool
import ish.oncourse.server.assistant.tool.ProposeClassFeeTool
import ish.oncourse.server.assistant.tool.ProposeSavedFilterTool
import ish.oncourse.server.assistant.tool.RefuseWithStepsTool
import ish.oncourse.server.assistant.tool.ReportFiguresTool
import ish.oncourse.server.assistant.tool.SearchAuditLogTool
import ish.oncourse.server.assistant.tool.SearchHelpDocsTool
import ish.oncourse.server.assistant.tool.ShowStepsTool
import ish.oncourse.server.assistant.tool.StudentLookupTool
import ish.oncourse.server.assistant.tool.CheckSideEffectsTool
import ish.oncourse.server.assistant.tool.SuggestTutorsTool
import ish.oncourse.server.assistant.tool.UnderEnrolledClassesTool
import ish.oncourse.server.assistant.tool.UndoLastChangeTool
import ish.oncourse.server.cayenne.ACLAccessKey
import ish.oncourse.server.cayenne.ACLRole
import ish.oncourse.server.cayenne.Audit
import ish.oncourse.server.cayenne.Report
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.cayenne.Preference
import ish.oncourse.server.cayenne.EmailTemplate
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.license.LicenseService
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.AuditService
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.types.AuditAction
import ish.oncourse.types.AuditSource
import ish.persistence.Preferences
import ish.scripting.CronExpressionType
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
import javax.ws.rs.HttpMethod
import java.util.concurrent.TimeUnit

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Automations the assistant drafts through a review card (SST-263): only for users whose role may create automations,
 * built only from the approved blocks (free-form Groovy is refused), saved disabled once the user confirms, audited
 * with the automation as saved, undone by deleting it only while it is as saved, and never run by any tool. Users, roles, the email template and the
 * automation already there: see assistantAutomationDraftDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantAutomationDraftDataSet.xml')
class AssistantAutomationDraftTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long SAM_ID = 2L
    private static final Long VERA_ID = 3L

    private static final String SESSION = 'session-1'
    private static final String REQUEST = 'Every Monday morning, email the enrolment confirmation to the students who enrolled last week'
    private static final String NAME = 'Weekly enrolment confirmations'

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private AssistantConfig config
    private AssistantConversationStore store
    private AssistantToolRegistry registry
    private AssistantToolExecutor executor
    private AssistantChangeSetService service
    private ProposeAutomationTool tool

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
        // the college has the scripting licence, which creating an automation needs
        LicenseService licence = mock(LicenseService)
        when(licence.getLisense('license.scripting')).thenReturn(Boolean.TRUE)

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
                bind(LicenseService).toInstance(licence)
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
        AqlService aqlService = injector.getInstance(AqlService)
        tool = new ProposeAutomationTool(cayenneService, aqlService, permissionService, new CountRecordsTool(cayenneService, aqlService), config)
        tool.preferenceController = preferences
        registry = new AssistantToolRegistry([tool as AssistantTool])
        executor = new AssistantToolExecutor(permissionService, preferences, cayenneService, registry, store)
        service = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService)
    }

    @Test
    void proposalShowsTheAutomationAndSavesNothing() {
        preferences.setAssistantStudentDataAllowed(true)
        List<AssistantCard> cards = []

        ModelToolResult result = propose(SAM_ID, input(), false, cards)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertTrue(result.content.contains(AssistantToolExecutor.PROPOSED_MESSAGE), result.content)
        Assertions.assertEquals(1, cards.size())
        Assertions.assertTrue(cards[0].reviewCard)
        AssistantChangeSet changeSet = cards[0].changeSet
        Assertions.assertEquals('Save the automation "Weekly enrolment confirmations", disabled', changeSet.title)
        Assertions.assertTrue(changeSet.confirmable, changeSet.problems.toString())
        Assertions.assertEquals(REQUEST, changeSet.requestText)
        // the card: name, trigger, a summary of each block and the status it is saved with, all new
        Assertions.assertEquals(['Name', 'Description', 'Trigger', 'Block 1: Query', 'Block 2: Message', 'Status'],
                changeSet.changes*.field)
        Assertions.assertEquals([NAME, 'Confirms the enrolments of the past week.', 'Schedule: Weekly (Monday about 7am)',
                                 'Enrolment records where createdOn last week',
                                 'Email template ish.email.enrolmentConfirmation to the records, from office@example.edu',
                                 ProposeAutomationTool.SAVED_STATUS], changeSet.changes*.after)
        changeSet.changes.each { AssistantChangeSet.Change it ->
            Assertions.assertEquals('Script', it.entity)
            Assertions.assertNull(it.entityId)
            Assertions.assertNull(it.before)
            Assertions.assertEquals('Automation "Weekly enrolment confirmations"', it.record)
        }
        Assertions.assertTrue(changeSet.notAffected.contains(ProposeAutomationTool.SAVED_DISABLED), changeSet.notAffected.toString())
        Assertions.assertEquals([ProposeAutomationTool.NOT_UNDOABLE], changeSet.notUndoable)
        Assertions.assertTrue(changeSet.warnings.any { String it -> it.contains('sends emails') }, changeSet.warnings.toString())
        Assertions.assertTrue(changeSet.warnings.contains('Once enabled, it runs weekly (monday about 7am).'), changeSet.warnings.toString())
        // who the template goes to is counted from the records as they are now (G-07), as the query block finds them
        long found = EntityFunctions.validateAndCount('Enrolment', 'createdOn last week', cayenneService.newContext,
                injector.getInstance(AqlService)).count
        Assertions.assertTrue(changeSet.warnings.contains(('Once enabled, block 2 sends the template "ish.email.enrolmentConfirmation" ' +
                "for each record its query finds: run now, that is ${found} Enrolment record${found == 1L ? '' : 's'}.").toString()),
                changeSet.warnings.toString())
        // a count of enrolments is student data, as count_records gives it: none while the college doesn't allow it
        preferences.setAssistantStudentDataAllowed(false)
        Assertions.assertFalse(proposed(SAM_ID, input() + ([name: 'Another name'] as Map<String, Object>)).warnings
                .any { String it -> it.contains('run now') })
        Assertions.assertSame(changeSet, store.findChangeSet(changeSet.id, SAM_ID, SESSION))

        // nothing is saved and nothing is audited until the user confirms
        Assertions.assertNull(automation(NAME))
        Assertions.assertTrue(createAudits().empty)
    }

    @Test
    void confirmSavesTheAutomationDisabledAndAuditsItAsTheAssistant() {
        AssistantChangeSet changeSet = proposed(SAM_ID, input())

        AssistantChangeSet confirmed = service.confirm(changeSet.id)

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, confirmed.status)
        Script saved = automation(NAME)
        Assertions.assertNotNull(saved)
        // saved disabled: enabling it stays a human action on the Automations screen
        Assertions.assertEquals(AutomationStatus.INSTALLED_DISABLED, saved.automationStatus)
        Assertions.assertFalse(saved.enabled)
        Assertions.assertEquals(TriggerType.CRON, saved.triggerType)
        Assertions.assertEquals(CronExpressionType.WEEKLY_MONDAY.databaseValue, saved.cronSchedule)
        Assertions.assertEquals('assistant.weekly-enrolment-confirmations', saved.keyCode)
        Assertions.assertEquals('Confirms the enrolments of the past week.', saved.description)
        // the body is the approved blocks, as the Automations screen renders their cards, and nothing else
        String body = '\nrecords = query {\n    entity "Enrolment"\n    query "createdOn last week"\n  }\n\n' +
                '\nmessage {\n    template "ish.email.enrolmentConfirmation"\n\t\tfrom "office@example.edu"\n\t\trecord records\n    attachment file\n  }\n\n'
        Assertions.assertEquals(body, saved.script)
        Assertions.assertNotNull(AutomationBlocks.parse(saved.script))

        // before/after in the audit log: a new automation, so no values before and the automation as saved after
        List<Audit> audits = createAudits()
        Assertions.assertEquals(1, audits.size())
        Audit audit = audits[0]
        Assertions.assertEquals(Cayenne.longPKForObject(saved), audit.entityId)
        Assertions.assertEquals(AuditSource.ASSISTANT, audit.source)
        Assertions.assertEquals(REQUEST, audit.requestText)
        Assertions.assertEquals(changeSet.id, audit.changeSetRef)
        Assertions.assertTrue(audit.before.isEmpty(), audit.before.toString())
        Assertions.assertEquals(NAME, audit.after['name'])
        Assertions.assertEquals(body, audit.after['script'])
        Assertions.assertEquals(AutomationStatus.INSTALLED_DISABLED.name(), audit.after['automationStatus'])
        Assertions.assertEquals(TriggerType.CRON.name(), audit.after['triggerType'])

        // once only
        ClientErrorException again = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(409, again.response.status)
        Assertions.assertEquals(2, ObjectSelect.query(Script).selectCount(cayenneService.newContext))
    }

    /**
     * Undo (A-21) deletes the automation while it is as it was saved, disabled and not edited: audited as a delete by
     * the assistant, with the user's message and the change set.
     */
    @Test
    void undoDeletesTheAutomationWhileItIsAsSaved() {
        AssistantChangeSet changeSet = proposed(ADMIN_ID, input())
        service.confirm(changeSet.id)
        Long id = Cayenne.longPKForObject(automation(NAME))

        Assertions.assertTrue(changeSet.undoable)
        AssistantChangeSet undone = service.undo(changeSet.id)

        Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, undone.status)
        Assertions.assertNull(automation(NAME))
        injector.getInstance(AuditService).executorService.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        Audit deleted = ObjectSelect.query(Audit)
                .where(Audit.ENTITY_IDENTIFIER.eq('Script'))
                .and(Audit.ENTITY_ID.eq(id))
                .and(Audit.ACTION.eq(AuditAction.DELETE))
                .selectOne(cayenneService.newContext)
        Assertions.assertEquals(AuditSource.ASSISTANT, deleted.source)
        Assertions.assertEquals(REQUEST, deleted.requestText)
        Assertions.assertEquals(changeSet.id, deleted.changeSetRef)
    }

    /**
     * Undo deletes the automation, so it needs Scripts delete: Sam's role may create automations but not delete them.
     * Refused with nothing deleted; it may still be undone once the role allows it.
     */
    @Test
    void undoNeedsThePermissionToDeleteAutomations() {
        AssistantChangeSet changeSet = proposed(SAM_ID, input())
        service.confirm(changeSet.id)

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(changeSet.id) } as Executable)

        Assertions.assertEquals(403, refused.response.status)
        Assertions.assertEquals(ProposeAutomationTool.NOT_ALLOWED_TO_DELETE, (refused.response.entity as ValidationErrorDTO).errorMessage)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, changeSet.status)
        Assertions.assertTrue(changeSet.undoable)
        Assertions.assertNotNull(automation(NAME))
    }

    /**
     * An automation enabled since it was saved may have run, and one edited since is someone's work: Undo is refused,
     * saying why, nothing is deleted, and it can't be undone any more.
     */
    @Test
    void undoIsRefusedOnceTheAutomationIsEnabledOrEdited() {
        Map<String, Object> onDemand = input()
        onDemand.put('trigger', [type: 'On demand', entity: '', schedule: ''])
        AssistantChangeSet enabled = proposed(ADMIN_ID, onDemand)
        service.confirm(enabled.id)
        ObjectContext other = cayenneService.newContext
        Script script = ObjectSelect.query(Script).where(Script.NAME.eq(NAME)).selectOne(other)
        script.automationStatus = AutomationStatus.ENABLED
        other.commitChanges()

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.undo(enabled.id) } as Executable)

        Assertions.assertEquals(409, refused.response.status)
        Assertions.assertEquals(ProposeAutomationTool.UNDO_ENABLED, (refused.response.entity as AssistantChangeSetResultDTO).errorMessage)
        Assertions.assertFalse((refused.response.entity as AssistantChangeSetResultDTO).canUndo)
        Assertions.assertFalse(enabled.undoable)
        Assertions.assertNotNull(automation(NAME))

        // edited: its description changed, still disabled
        Map<String, Object> second = input()
        second.put('name', 'Weekly enrolment confirmations 2')
        AssistantChangeSet edited = proposed(ADMIN_ID, second)
        service.confirm(edited.id)
        Script saved = ObjectSelect.query(Script).where(Script.NAME.eq('Weekly enrolment confirmations 2')).selectOne(other)
        saved.description = 'Changed by hand'
        other.commitChanges()

        ClientErrorException editedRefused = Assertions.assertThrows(ClientErrorException, { service.undo(edited.id) } as Executable)

        Assertions.assertEquals(409, editedRefused.response.status)
        Assertions.assertEquals(ProposeAutomationTool.UNDO_EDITED, (editedRefused.response.entity as AssistantChangeSetResultDTO).errorMessage)
        Assertions.assertNotNull(automation('Weekly enrolment confirmations 2'))
    }

    @Test
    void userWithoutScriptsEditRightsIsRefused() {
        List<AssistantCard> cards = []

        ModelToolResult result = propose(VERA_ID, input(), false, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.startsWith("Refused: the user's role doesn't allow this."), result.content)
        // the refusal names the roles that can
        Assertions.assertTrue(result.content.contains('Automation editor'), result.content)
        Assertions.assertFalse(result.content.contains('Automation viewer'), result.content)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals(0, store.changeSetCount(VERA_ID))
        Assertions.assertFalse(permissionService.hasAccess(PermissionServiceFactory.ROOT_API + ProposeAutomationTool.SCRIPT_PATH, HttpMethod.POST).successful)
        Assertions.assertNull(automation(NAME))
    }

    @Test
    void permissionsAreCheckedAgainAtConfirm() {
        AssistantChangeSet changeSet = proposed(SAM_ID, input())
        // Sam's role can no longer create automations
        ObjectContext other = cayenneService.newContext
        other.deleteObject(SelectById.query(ACLAccessKey, 100L).selectOne(other))
        other.commitChanges()
        loginAs(SAM_ID)

        ForbiddenException refused = Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(ProposeAutomationTool.NOT_ALLOWED, (refused.response.entity as ValidationErrorDTO).errorMessage)
        Assertions.assertNull(automation(NAME))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
    }

    /**
     * The user's role may change between the proposal and Confirm: Confirm checks again that it allows viewing what
     * the automation reads (SST-264).
     */
    @Test
    void viewPermissionIsCheckedAgainAtConfirm() {
        AssistantChangeSet changeSet = proposed(SAM_ID, input())
        // Sam's role can no longer view enrolments, which the automation's query reads
        ObjectContext other = cayenneService.newContext
        other.deleteObject(SelectById.query(ACLAccessKey, 101L).selectOne(other))
        other.commitChanges()
        loginAs(SAM_ID)

        ForbiddenException refused = Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals("Refused: your role doesn't allow viewing Enrolment records, which this reads.",
                (refused.response.entity as ValidationErrorDTO).errorMessage)
        Assertions.assertNull(automation(NAME))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, changeSet.status)
    }

    /**
     * An onCourse event gives the automation the record it carries, e.g. the enrolment of Enrolment successful: the
     * user's role must allow viewing it, at the proposal and again at Confirm (SST-264, F16; pen test P2).
     */
    @Test
    void eventTriggerReadsTheRecordOfItsEvent() {
        Map<String, Object> viaEvent = [name   : 'Via event', description: '',
                                        trigger: [type: 'Enrolment successful', entity: '', schedule: ''],
                                        blocks : [[type: 'message', template: 'ish.email.enrolmentConfirmation']]] as Map<String, Object>
        AssistantChangeSet changeSet = proposed(SAM_ID, viaEvent)
        ObjectContext other = cayenneService.newContext
        other.deleteObject(SelectById.query(ACLAccessKey, 101L).selectOne(other))
        other.commitChanges()

        ModelToolResult refused = propose(SAM_ID, viaEvent, false, [])
        Assertions.assertTrue(refused.error)
        Assertions.assertTrue(refused.content.contains("doesn't allow viewing Enrolment records"), refused.content)
        ForbiddenException atConfirm = Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals("Refused: your role doesn't allow viewing Enrolment records, which this reads.",
                (atConfirm.response.entity as ValidationErrorDTO).errorMessage)
        Assertions.assertNull(automation('Via event'))
    }

    /**
     * Pen test P2: Class cancelled with a report for Outcome records was proposed and saved, as nothing was compared for
     * an onCourse event. Now its records are the class's, so the report doesn't fit them; and a template or a report for
     * records the assistant never works with, or can't check, is refused whatever records the block gets.
     */
    @Test
    void templateOrReportOfAnEventTriggerFitsItsRecordsAndIsCheckedLikeAQuery() {
        createReport('test.outcomeReport', 'Outcome')
        createReport('test.payLineReport', 'PayLine')
        createReport('test.classReport', 'CourseClass')
        Closure<Map<String, Object>> reported = { String name, Map<String, String> trigger, String report ->
            return [name   : name, description: '', trigger: trigger,
                    blocks : [[type: 'report', keycode: report],
                              [type: 'message', to: 'sam@example.edu', subject: 'Report', content: 'Attached.']]] as Map<String, Object>
        }
        Map<String, String> cancelled = [type: 'Class cancelled', entity: '', schedule: '']
        Map<String, String> hourly = [type: 'Schedule', entity: '', schedule: 'Hourly']

        ModelToolResult outcomes = propose(ADMIN_ID, reported('Outcomes', cancelled, 'test.outcomeReport'), false, [])
        Assertions.assertTrue(outcomes.error)
        Assertions.assertTrue(outcomes.content.contains('That PDF report is for Outcome records, but the report block gets CourseClass records'), outcomes.content)

        ModelToolResult unrelated = propose(ADMIN_ID, reported('Outcomes hourly', hourly, 'test.outcomeReport'), false, [])
        Assertions.assertTrue(unrelated.error)
        Assertions.assertTrue(unrelated.content.contains('That PDF report is for Outcome records, which hold ' + AssistantDenyList.CERTIFICATES), unrelated.content)

        ModelToolResult payLines = propose(ADMIN_ID, reported('Pay lines hourly', hourly, 'test.payLineReport'), false, [])
        Assertions.assertTrue(payLines.error)
        Assertions.assertTrue(payLines.content.contains("That PDF report is for PayLine records, which the onCourse Assistant can't work with"), payLines.content)

        // the class's own report fits
        AssistantChangeSet changeSet = proposed(ADMIN_ID, reported('Class report', cancelled, 'test.classReport'))

        // and Confirm checks it again: the report retargeted to Outcome records meanwhile isn't saved
        ObjectContext other = cayenneService.newContext
        ObjectSelect.query(Report).where(Report.KEY_CODE.eq('test.classReport')).selectOne(other).entity = 'Outcome'
        other.commitChanges()
        loginAs(ADMIN_ID)
        ClientErrorException atConfirm = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        String message = (atConfirm.response.entity as ValidationErrorDTO).errorMessage
        Assertions.assertTrue(message.contains('That PDF report is for Outcome records'), message)
        Assertions.assertNull(automation('Class report'))
    }

    /**
     * Pen test P9: the view check covered only the entity a query searches, so a search of contacts through their
     * enrolments was proposed to a role that can't view enrolments. Now every entity the search reads through relations
     * is checked, if it has a view permission of its own (SST-264, F17).
     */
    @Test
    void viewPermissionCoversWhatASearchReadsThroughRelations() {
        ObjectContext context = cayenneService.newContext
        ACLAccessKey contacts = context.newObject(ACLAccessKey)
        contacts.role = SelectById.query(ACLRole, 10L).selectOne(context)
        contacts.keycode = KeyCode.CONTACT
        contacts.mask = 0 // the Roles screen saves every key; Contact view is always allowed
        context.deleteObject(SelectById.query(ACLAccessKey, 101L).selectOne(context))
        context.commitChanges()
        Closure<Map<String, Object>> searching = { String aql ->
            return [name   : 'Contacts', description: '',
                    trigger: [type: 'On demand', entity: '', schedule: ''],
                    blocks : [[type: 'query', entity: 'Contact', query: aql]]] as Map<String, Object>
        }

        ['student.enrolments.status == SUCCESS', 'student.enrolments.id > 0'].each { String aql ->
            ModelToolResult refused = propose(SAM_ID, searching(aql), false, [])
            Assertions.assertTrue(refused.error, aql)
            Assertions.assertTrue(refused.content.contains("doesn't allow viewing Enrolment records"), refused.content)
        }
        proposed(SAM_ID, searching('lastName == "Smith"'))
        // the deny-list's refusal comes first for a search it refuses
        ModelToolResult denied = propose(SAM_ID, searching('student.enrolments.outcomes.id > 0'), false, [])
        Assertions.assertTrue(denied.error)
        Assertions.assertTrue(denied.content.contains(AssistantDenyList.CERTIFICATES), denied.content)
    }

    /**
     * Pen test P6: an SMS template was proposed, and the card called it an email template. Only email templates are
     * proposed (SST-264, F20).
     */
    @Test
    void onlyEmailTemplatesAreProposed() {
        ObjectContext context = cayenneService.newContext
        EmailTemplate sms = context.newObject(EmailTemplate)
        sms.keyCode = 'test.enrolmentSms'
        sms.name = 'Enrolment SMS'
        sms.entity = 'Enrolment'
        sms.type = MessageType.SMS
        sms.bodyPlain = 'You are enrolled.'
        sms.automationStatus = AutomationStatus.ENABLED
        context.commitChanges()
        Map<String, Object> texting = input()
        texting.put('blocks', [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                               [type: 'message', template: 'test.enrolmentSms']])

        ModelToolResult refused = propose(SAM_ID, texting, false, [])

        Assertions.assertTrue(refused.error)
        Assertions.assertTrue(refused.content.contains(ProposeAutomationTool.NOT_EMAIL_TEMPLATE), refused.content)
        proposed(SAM_ID, input())
    }

    /**
     * Pen test P7: the address check folded case as String.equalsIgnoreCase does, so a user whose stored address has a
     * dotless i or a Kelvin sign matched an address of another domain. Only plain ASCII addresses match now, ignoring
     * ASCII case (SST-264, F21).
     */
    @Test
    void aLookalikeAddressNeverMatchesAUser() {
        ObjectContext context = cayenneService.newContext
        SystemUser vera = SelectById.query(SystemUser, VERA_ID).selectOne(context)
        vera.email = 'vera@ev\u0131l.example'
        context.commitChanges()
        Closure<Map<String, Object>> emailing = { String to ->
            Map<String, Object> draft = input()
            draft.put('blocks', [[type: 'message', to: to, subject: 'Hello', content: 'Hello.']])
            return draft
        }

        ['vera@evil.example', 'vera@ev\u0131l.example'].each { String to ->
            ModelToolResult refused = propose(SAM_ID, emailing(to), false, [])
            Assertions.assertTrue(refused.error, to)
        }
        proposed(SAM_ID, emailing('SAM@example.edu'))
    }

    /**
     * Every onCourse event the assistant offers gives records it works with; the Payslip events aren't offered.
     */
    @Test
    void everyEventTriggerOfferedGivesRecordsTheAssistantWorksWith() {
        ['Enrolment successful', 'Enrolment cancelled', 'Class cancelled', 'Class published on web'].eachWithIndex { String event, int index ->
            proposed(ADMIN_ID, [name   : "Event ${index}".toString(), description: '',
                                trigger: [type: event, entity: '', schedule: ''],
                                blocks : [[type: 'query', entity: 'CourseClass', query: 'isCancelled is false']]] as Map<String, Object>)
        }
        ['Payslip approved', 'Payslip paid'].each { String event ->
            ModelToolResult refused = propose(ADMIN_ID, [name   : 'Payslips', description: '',
                                                        trigger: [type: event, entity: '', schedule: ''],
                                                        blocks : [[type: 'query', entity: 'CourseClass', query: 'isCancelled is false']]] as Map<String, Object>, false, [])
            Assertions.assertTrue(refused.error)
            Assertions.assertTrue(refused.content.contains("The trigger's type must be one of"), refused.content)
        }
    }

    /**
     * Confirm checks the deny-list again on what the change set holds, not only at the proposal (SST-264).
     */
    @Test
    void denyListIsCheckedAgainAtConfirm() {
        AssistantChangeSet changeSet = proposed(SAM_ID, input())
        loginAs(SAM_ID)
        Assertions.assertNull(tool.refusal(changeSet))
        // what the change set holds now reads outcomes, which the assistant never works with
        List blocks = changeSet.changes[0].target.blocks as List
        (blocks[0] as Map<String, Object>).put('query', 'outcomes.hoursAttended > 0')

        String refusal = tool.refusal(changeSet)

        Assertions.assertNotNull(refusal)
        Assertions.assertTrue(refusal.startsWith('Refused: this reads '), refusal)
        Assertions.assertTrue(refusal.contains(AssistantDenyList.CERTIFICATES), refusal)
        Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertNull(automation(NAME))
    }

    /**
     * An email template or a PDF report is written for one entity's records: one for other records is never proposed
     * (SST-264).
     */
    @Test
    void templateForOtherRecordsIsNeverProposed() {
        Map<String, Object> contacts = input()
        contacts.put('blocks', [[type: 'query', entity: 'Contact', query: 'email is "a@example.edu"'],
                                [type: 'message', template: 'ish.email.enrolmentConfirmation']])

        ModelToolResult result = propose(1L, contacts, false, [])

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('That email template is for Enrolment records, but the message gets Contact records.'), result.content)

        // a report for enrolments, given contacts
        createReport()
        contacts.put('blocks', [[type: 'query', entity: 'Contact', query: 'email is "a@example.edu"'],
                                [type: 'report', keycode: 'ish.onCourse.enrolmentReport'],
                                [type: 'message', to: 'admin@example.edu', subject: 'Contacts', content: 'Attached.']])
        result = propose(1L, contacts, false, [])
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('That PDF report is for Enrolment records, but the report block gets Contact records.'), result.content)
        Assertions.assertNull(automation(NAME))
        // a block that gets no records, on a schedule with no query before it, is warned of instead:
        // blocksWithNoRecordsToWorkOnAreWarnedOf
    }

    /**
     * The card shows the whole text a plain email sends, not only its subject, and it is saved and audited whole
     * (SST-264).
     */
    @Test
    void wholeTextOfAPlainEmailIsShownAndSaved() {
        String content = ('Hello,\nthe enrolments of the week, in full:\n' + 'enrolment details ' * 300).take(AutomationBlocks.MAX_CONTENT_CHARS)
        Map<String, Object> email = input()
        email.put('blocks', [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                             [type: 'message', to: 'sam@example.edu', from: 'office@example.edu', subject: 'Weekly enrolments', content: content]])

        AssistantChangeSet changeSet = proposed(SAM_ID, email)

        Assertions.assertEquals(['Name', 'Description', 'Trigger', 'Block 1: Query', 'Block 2: Message', 'Block 2: Email body', 'Status'],
                changeSet.changes*.field)
        Assertions.assertEquals('Email to sam@example.edu, from office@example.edu: Weekly enrolments', changeSet.changes[4].after)
        Assertions.assertEquals(content, changeSet.changes[5].after)
        Assertions.assertEquals(AutomationBlocks.MAX_CONTENT_CHARS, changeSet.changes[5].after.length())
        // the conversation store, which the card is shown from again after a reload, keeps it whole too
        AssistantChangeSet stored = store.findChangeSet(changeSet.id, SAM_ID, SESSION)
        Assertions.assertEquals(content, stored.changes.find { AssistantChangeSet.Change it -> it.field == 'Block 2: Email body' }.after)

        service.confirm(changeSet.id)
        Script saved = automation(NAME)
        Assertions.assertTrue(saved.script.contains("content \"\"\"${content}\"\"\"".toString()))
        Assertions.assertTrue((createAudits()[0].after['script'] as String).contains(content))
    }

    @Test
    void freeFormGroovyIsNeverProposed() {
        Map<String, Object> script = input()
        script.put('script', 'System.exit(0)')
        Map<String, Object> imports = input()
        imports.put('imports', ['groovy.json.JsonSlurper'])
        Map<String, Object> groovyBlock = input()
        groovyBlock.put('blocks', [[type: 'script', content: '"ls".execute()']])
        Map<String, Object> codeField = input()
        codeField.put('blocks', [[type: 'query', entity: 'Enrolment', query: 'createdOn last week', code: 'System.exit(0)']])
        Map<String, Object> interpolation = input()
        interpolation.put('blocks', [[type: 'message', to: 'sam@example.edu', subject: 'Report ${"id".execute().text}', content: 'x']])
        Map<String, Object> escapedQuery = input()
        escapedQuery.put('blocks', [[type: 'query', entity: 'Enrolment', query: 'createdOn last week" }\nSystem.exit(0)\nrecords = query { entity "Enrolment']])
        Map<String, Object> credentials = input()
        credentials.put('blocks', [[type: 'message', to: 'sam@example.edu', subject: 'Login', content: 'The password is hunter2']])

        [script, imports, groovyBlock, codeField, interpolation, escapedQuery, credentials].each { Map<String, Object> input ->
            List<AssistantCard> cards = []
            ModelToolResult result = propose(SAM_ID, input, false, cards)
            Assertions.assertTrue(result.error, result.content)
            Assertions.assertTrue(cards.empty, result.content)
        }
        Assertions.assertEquals(0, store.changeSetCount(SAM_ID))
        Assertions.assertEquals(1, ObjectSelect.query(Script).selectCount(cayenneService.newContext))
    }

    /**
     * Confirm checks the blocks again on what the change set holds: a body that isn't exactly the approved blocks is
     * never saved, whatever the change set says.
     */
    @Test
    void bodyThatIsNotApprovedBlocksIsNeverSaved() {
        AssistantChangeSet proposed = proposed(SAM_ID, input())
        Map<String, Object> target = new LinkedHashMap<String, Object>(proposed.changes[0].target)
        target.put('body', (target.body as String) + 'new File("/tmp/x").text = "y"\n')
        Map<String, Object> groovyBlocks = new LinkedHashMap<String, Object>(proposed.changes[0].target)
        groovyBlocks.put('blocks', [[type: 'script', content: 'System.exit(0)']])

        [target, groovyBlocks].each { Map<String, Object> tampered ->
            AssistantChangeSet changeSet = new AssistantChangeSet(UUID.randomUUID().toString(),
                    new AssistantRequest(SAM_ID, SESSION, REQUEST), ProposeAutomationTool.NAME, 'Save the automation', [
                    new AssistantChangeSet.Change('Script', null, 'Automation', 'Name', null, NAME, tampered,
                            Collections.<String, Map<String, Object>>emptyMap())],
                    [], [], [], System.currentTimeMillis())
            store.addChangeSet(changeSet)

            ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

            Assertions.assertEquals(400, refused.response.status)
            String message = (refused.response.entity as ValidationErrorDTO).errorMessage
            Assertions.assertTrue(message.contains(ProposeAutomationTool.NOT_BLOCKS), message)
        }
        Assertions.assertNull(automation(NAME))
        Assertions.assertTrue(createAudits().empty)
    }

    @Test
    void invalidSearchAndUnknownTemplateAreNeverProposed() {
        Map<String, Object> badAql = input()
        badAql.put('blocks', [[type: 'query', entity: 'Enrolment', query: 'createdOn is maybe and']])
        ModelToolResult result = propose(SAM_ID, badAql, false, [])
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains("isn't valid"), result.content)

        Map<String, Object> noTemplate = input()
        noTemplate.put('blocks', [[type: 'message', template: 'ish.email.missing']])
        result = propose(SAM_ID, noTemplate, false, [])
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('no email template'), result.content)

        Map<String, Object> noReport = input()
        noReport.put('blocks', [[type: 'report', keycode: 'ish.report.missing']])
        result = propose(SAM_ID, noReport, false, [])
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('no PDF report'), result.content)

        Map<String, Object> deniedEntity = input()
        deniedEntity.put('blocks', [[type: 'query', entity: 'PaymentIn', query: 'amount > 0']])
        result = propose(SAM_ID, deniedEntity, false, [])
        Assertions.assertTrue(result.error)

        Assertions.assertEquals(0, store.changeSetCount(SAM_ID))
    }

    @Test
    void triggersAreOnlyThoseOfTheAutomationsScreen() {
        Map<String, Object> customCron = input()
        customCron.put('trigger', [type: 'Schedule', entity: '', schedule: '0 0 * * * ?'])
        Map<String, Object> noEntity = input()
        noEntity.put('trigger', [type: 'On create', entity: '', schedule: ''])
        Map<String, Object> unknown = input()
        unknown.put('trigger', [type: 'On login', entity: '', schedule: ''])

        [customCron, noEntity, unknown].each { Map<String, Object> input ->
            Assertions.assertTrue(propose(SAM_ID, input, false, []).error)
        }

        Map<String, Object> onCreate = input()
        onCreate.put('trigger', [type: 'On create', entity: 'enrolment', schedule: ''])
        onCreate.put('blocks', [[type: 'message', template: 'ish.email.enrolmentConfirmation']])
        AssistantChangeSet changeSet = proposed(SAM_ID, onCreate)
        service.confirm(changeSet.id)
        Script saved = automation(NAME)
        Assertions.assertEquals(TriggerType.ENTITY_EVENT, saved.triggerType)
        Assertions.assertEquals('Enrolment', saved.entityClass)
        Assertions.assertEquals(AutomationStatus.INSTALLED_DISABLED, saved.automationStatus)
    }

    @Test
    void nameOfAnAutomationThatExistsIsRefused() {
        // at the proposal: the model is told to choose another name
        Map<String, Object> taken = input()
        taken.put('name', 'Existing automation')
        ModelToolResult result = propose(SAM_ID, taken, false, [])
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('Choose another name'), result.content)

        // saved by someone else since the proposal: the change set is stale, and nothing more is saved
        AssistantChangeSet changeSet = proposed(SAM_ID, input())
        ObjectContext other = cayenneService.newContext
        Script theirs = other.newObject(Script)
        theirs.name = NAME
        theirs.keyCode = 'custom.theirs'
        theirs.script = '\n'
        theirs.triggerType = TriggerType.ON_DEMAND
        theirs.automationStatus = AutomationStatus.INSTALLED_DISABLED
        other.commitChanges()

        ClientErrorException stale = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)

        Assertions.assertEquals(409, stale.response.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.STALE, (stale.response.entity as AssistantChangeSetResultDTO).status)
        Assertions.assertEquals(1, ObjectSelect.query(Script).where(Script.NAME.eq(NAME)).selectCount(cayenneService.newContext))
    }

    /**
     * A report block sets the file every later message attaches: a plain email after it goes only to an onCourse
     * user's address, never outside the college, and the card says the PDF is attached.
     */
    @Test
    void reportIsNeverEmailedToAnOutsideAddress() {
        createReport()
        Map<String, Object> outside = input()
        outside.put('blocks', reportEmailedTo('someone@elsewhere.example'))
        ModelToolResult result = propose(SAM_ID, outside, false, [])
        Assertions.assertTrue(result.error, result.content)
        Assertions.assertTrue(result.content.contains(ProposeAutomationTool.TO_OUTSIDE), result.content)
        // an inactive user's address is outside too
        ObjectContext context = cayenneService.newContext
        SystemUser vera = SelectById.query(SystemUser, VERA_ID).selectOne(context)
        vera.isActive = false
        context.commitChanges()
        Map<String, Object> inactive = input()
        inactive.put('blocks', reportEmailedTo('vera@example.edu'))
        Assertions.assertTrue(propose(SAM_ID, inactive, false, []).error)
        Assertions.assertEquals(0, store.changeSetCount(SAM_ID))

        // the address of an active user, in any case: proposed, and the card says the PDF goes to them
        Map<String, Object> user = input()
        user.put('blocks', reportEmailedTo('Sam@Example.edu'))
        AssistantChangeSet changeSet = proposed(SAM_ID, user)
        Assertions.assertTrue(changeSet.confirmable, changeSet.problems.toString())
        Assertions.assertEquals('Email to Sam@Example.edu, from office@example.edu: Weekly enrolments, with the PDF report attached', changeSet.changes.find { it.field == 'Block 3: Message' }.after)
        Assertions.assertTrue(changeSet.warnings.contains('Block 3 emails the PDF report of the records to Sam@Example.edu as an attachment.'), changeSet.warnings.toString())

        // a change set changed to send it outside is never saved
        Map<String, Object> target = new LinkedHashMap<String, Object>(changeSet.changes[0].target)
        target.put('blocks', reportEmailedTo('someone@elsewhere.example'))
        target.put('body', AutomationBlocks.render(AutomationBlocks.read(target.blocks)))
        AssistantChangeSet tampered = new AssistantChangeSet(UUID.randomUUID().toString(),
                new AssistantRequest(SAM_ID, SESSION, REQUEST), ProposeAutomationTool.NAME, 'Save the automation', [
                new AssistantChangeSet.Change('Script', null, 'Automation', 'Name', null, NAME, target,
                        Collections.<String, Map<String, Object>>emptyMap())],
                [], [], [], System.currentTimeMillis())
        store.addChangeSet(tampered)
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(tampered.id) } as Executable)
        Assertions.assertEquals(400, refused.response.status)
        String message = (refused.response.entity as ValidationErrorDTO).errorMessage
        Assertions.assertTrue(message.contains(ProposeAutomationTool.TO_OUTSIDE), message)
        Assertions.assertNull(automation(NAME))

        service.confirm(changeSet.id)
        Assertions.assertNotNull(automation(NAME))
    }

    @Test
    void templateMessageAfterAReportIsNeverProposedOrSaved() {
        createReport()
        List<Object> templated = [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                                  [type: 'report', keycode: 'ish.onCourse.enrolmentReport'],
                                  [type: 'message', template: 'ish.email.enrolmentConfirmation']] as List<Object>
        Map<String, Object> afterReport = input()
        afterReport.put('blocks', templated)
        ModelToolResult result = propose(SAM_ID, afterReport, false, [])
        Assertions.assertTrue(result.error, result.content)
        Assertions.assertTrue(result.content.contains(ProposeAutomationTool.REPORT_TO_TEMPLATE), result.content)
        Assertions.assertEquals(0, store.changeSetCount(SAM_ID))

        // a change set changed to send it to the records is never saved
        AssistantChangeSet changeSet = proposed(SAM_ID, input())
        Map<String, Object> target = new LinkedHashMap<String, Object>(changeSet.changes[0].target)
        target.put('blocks', templated)
        target.put('body', AutomationBlocks.render(AutomationBlocks.read(templated)))
        AssistantChangeSet tampered = new AssistantChangeSet(UUID.randomUUID().toString(),
                new AssistantRequest(SAM_ID, SESSION, REQUEST), ProposeAutomationTool.NAME, 'Save the automation', [
                new AssistantChangeSet.Change('Script', null, 'Automation', 'Name', null, NAME, target,
                        Collections.<String, Map<String, Object>>emptyMap())],
                [], [], [], System.currentTimeMillis())
        store.addChangeSet(tampered)
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(tampered.id) } as Executable)
        Assertions.assertEquals(400, refused.response.status)
        String message = (refused.response.entity as ValidationErrorDTO).errorMessage
        Assertions.assertTrue(message.contains(ProposeAutomationTool.REPORT_TO_TEMPLATE), message)
        Assertions.assertNull(automation(NAME))
    }

    /**
     * Every email of an automation is sent from the college's email from address, the email.from preference, and from
     * no other, not even an active user's (SST-264, decision B3): a message without a from is sent from it, and the
     * card names it. Checked at the proposal and again at Confirm.
     */
    @Test
    void emailIsSentOnlyFromTheCollegeAddress() {
        // no from: the college's address, on the card and in the saved script
        Map<String, Object> blank = input()
        blank.put('blocks', [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                             [type: 'message', to: 'sam@example.edu', subject: 'Weekly enrolments', content: 'Hello.']])
        AssistantChangeSet changeSet = proposed(SAM_ID, blank)
        Assertions.assertTrue(changeSet.confirmable, changeSet.problems.toString())
        Assertions.assertEquals('Email to sam@example.edu, from office@example.edu: Weekly enrolments',
                changeSet.changes.find { it.field == 'Block 2: Message' }.after)
        Assertions.assertEquals('office@example.edu', (changeSet.changes[0].target.blocks as List<Map<String, Object>>)[1].from)

        // any other sender is refused, an active user's address too, and a template message's
        [[type: 'message', to: 'sam@example.edu', from: 'sam@example.edu', subject: 'Weekly enrolments', content: 'Hello.'],
         [type: 'message', to: 'sam@example.edu', from: 'principal@elsewhere.example', subject: 'Weekly enrolments', content: 'Hello.'],
         [type: 'message', template: 'ish.email.enrolmentConfirmation', from: 'admin@example.edu']].each { Map message ->
            Map<String, Object> other = input()
            other.put('name', 'Other sender')
            other.put('blocks', [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'], message])
            ModelToolResult result = propose(SAM_ID, other, false, [])
            Assertions.assertTrue(result.error, result.content)
            Assertions.assertTrue(result.content.contains(ProposeAutomationTool.FROM_NOT_COLLEGE), result.content)
        }
        Assertions.assertEquals(1, store.changeSetCount(SAM_ID))
        // the college's address itself, in any case
        Map<String, Object> named = input()
        named.put('name', 'Named sender')
        named.put('blocks', [[type: 'message', to: 'sam@example.edu', from: 'Office@Example.edu', subject: 'Weekly enrolments', content: 'Hello.']])
        Assertions.assertTrue(proposed(SAM_ID, named).confirmable)

        // Confirm: a change set changed to another sender is never saved
        String message = refusedAtConfirm(changeSet, [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                [type: 'message', to: 'sam@example.edu', from: 'sam@example.edu', subject: 'Weekly enrolments', content: 'Hello.']] as List<Object>)
        Assertions.assertTrue(message.contains(ProposeAutomationTool.FROM_NOT_COLLEGE), message)
        Assertions.assertNull(automation(NAME))

        // Confirm: the college's address changed since the proposal, so the card no longer names the sender
        setCollegeFrom('enquiries@example.edu')
        ClientErrorException changed = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(400, changed.response.status)
        Assertions.assertTrue((changed.response.entity as ValidationErrorDTO).errorMessage.contains(ProposeAutomationTool.FROM_NOT_COLLEGE))
        Assertions.assertNull(automation(NAME))

        // back to the address the card names: saved, sent from it
        setCollegeFrom('office@example.edu')
        service.confirm(changeSet.id)
        Assertions.assertTrue(automation(NAME).script.contains('from "office@example.edu"'), automation(NAME).script)
    }

    /**
     * Without a college email from address, or with one that isn't a plain address, no automation of the assistant
     * sends email: neither at the proposal nor at Confirm.
     */
    @Test
    void noEmailIsSentWithoutACollegeAddress() {
        AssistantChangeSet changeSet = proposed(SAM_ID, input())
        setCollegeFrom(null)

        ModelToolResult result = propose(SAM_ID, input(), false, [])
        Assertions.assertTrue(result.error, result.content)
        Assertions.assertTrue(result.content.contains(ProposeAutomationTool.NO_COLLEGE_FROM), result.content)
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(400, refused.response.status)
        Assertions.assertTrue((refused.response.entity as ValidationErrorDTO).errorMessage.contains(ProposeAutomationTool.NO_COLLEGE_FROM))
        Assertions.assertNull(automation(NAME))

        // an address a message block can't hold counts as not set
        setCollegeFrom('Office <office@example.edu>')
        ModelToolResult named = propose(SAM_ID, input(), false, [])
        Assertions.assertTrue(named.error, named.content)
        Assertions.assertTrue(named.content.contains(ProposeAutomationTool.NO_COLLEGE_FROM), named.content)
        Assertions.assertEquals(1, store.changeSetCount(SAM_ID))
    }

    /**
     * A plain email goes only to an active onCourse user's address, never outside the college, with or without a report
     * block before it (SST-264, decision B3). Checked at the proposal and again at Confirm.
     */
    @Test
    void plainEmailGoesOnlyToAnActiveUser() {
        ['someone@elsewhere.example', 'office@example.edu'].each { String to ->
            Map<String, Object> outside = input()
            outside.put('blocks', [[type: 'message', to: to, subject: 'Weekly enrolments', content: 'Hello.']])
            ModelToolResult result = propose(SAM_ID, outside, false, [])
            Assertions.assertTrue(result.error, result.content)
            Assertions.assertTrue(result.content.contains(ProposeAutomationTool.TO_OUTSIDE), result.content)
        }
        Assertions.assertEquals(0, store.changeSetCount(SAM_ID))

        Map<String, Object> user = input()
        user.put('blocks', [[type: 'message', to: 'vera@example.edu', subject: 'Weekly enrolments', content: 'Hello.']])
        AssistantChangeSet changeSet = proposed(SAM_ID, user)
        Assertions.assertTrue(changeSet.confirmable, changeSet.problems.toString())
        Assertions.assertEquals('Email to vera@example.edu, from office@example.edu: Weekly enrolments',
                changeSet.changes.find { it.field == 'Block 1: Message' }.after)

        // Confirm: a change set changed to send it outside is never saved
        String message = refusedAtConfirm(changeSet, [[type: 'message', to: 'someone@elsewhere.example', from: 'office@example.edu',
                                                       subject: 'Weekly enrolments', content: 'Hello.']] as List<Object>)
        Assertions.assertTrue(message.contains(ProposeAutomationTool.TO_OUTSIDE), message)

        // Confirm: the recipient is no longer an active user
        ObjectContext context = cayenneService.newContext
        SystemUser vera = SelectById.query(SystemUser, VERA_ID).selectOne(context)
        vera.isActive = false
        context.commitChanges()
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(400, refused.response.status)
        Assertions.assertTrue((refused.response.entity as ValidationErrorDTO).errorMessage.contains(ProposeAutomationTool.TO_OUTSIDE))
        Assertions.assertTrue(propose(SAM_ID, user, false, []).error)
        Assertions.assertNull(automation(NAME))
    }

    /**
     * @return the refusal of Confirm of a change set like the given one, changed to the given blocks
     */
    private String refusedAtConfirm(AssistantChangeSet changeSet, List<Object> blocks) {
        Map<String, Object> target = new LinkedHashMap<String, Object>(changeSet.changes[0].target)
        target.put('blocks', blocks)
        target.put('body', AutomationBlocks.render(AutomationBlocks.read(blocks)))
        AssistantChangeSet tampered = new AssistantChangeSet(UUID.randomUUID().toString(),
                new AssistantRequest(SAM_ID, SESSION, REQUEST), ProposeAutomationTool.NAME, 'Save the automation', [
                new AssistantChangeSet.Change('Script', null, 'Automation', 'Name', null, NAME, target,
                        Collections.<String, Map<String, Object>>emptyMap())],
                [], [], [], System.currentTimeMillis())
        store.addChangeSet(tampered)
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { service.confirm(tampered.id) } as Executable)
        Assertions.assertEquals(400, refused.response.status)
        return (refused.response.entity as ValidationErrorDTO).errorMessage
    }

    private void setCollegeFrom(String address) {
        ObjectContext context = cayenneService.newContext
        Preference preference = ObjectSelect.query(Preference).where(Preference.NAME.eq(Preferences.EMAIL_FROM_ADDRESS)).selectOne(context)
        preference.valueString = address
        context.commitChanges()
    }

    /**
     * On a schedule, or On demand without an entity, the records are empty unless a query block finds them first.
     */
    @Test
    void blocksWithNoRecordsToWorkOnAreWarnedOf() {
        createReport()
        Map<String, Object> scheduled = input()
        scheduled.put('blocks', [[type: 'report', keycode: 'ish.onCourse.enrolmentReport'],
                                 [type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                                 [type: 'message', to: 'sam@example.edu', subject: 'Weekly enrolments', content: 'Attached.']])
        AssistantChangeSet changeSet = proposed(SAM_ID, scheduled)
        Assertions.assertEquals(['Block 1 has no query block before it, so it has no records when the automation runs on its schedule: add a query block before it.'],
                changeSet.warnings.findAll { String it -> it.contains('no query block') }, changeSet.warnings.toString())

        Map<String, Object> onDemand = input()
        onDemand.put('name', 'On demand confirmations')
        onDemand.put('trigger', [type: 'On demand', entity: '', schedule: ''])
        onDemand.put('blocks', [[type: 'message', template: 'ish.email.enrolmentConfirmation']])
        changeSet = proposed(SAM_ID, onDemand)
        Assertions.assertTrue(changeSet.warnings.contains('Block 1 has no query block before it, so it has no records when the automation runs on demand without an entity: add a query block before it.'), changeSet.warnings.toString())

        // the triggering records: no warning
        [[type: 'On create', entity: 'Enrolment', schedule: ''], [type: 'On demand', entity: 'Enrolment', schedule: ''],
         [type: 'Enrolment successful', entity: '', schedule: '']].eachWithIndex { Map<String, String> trigger, int index ->
            Map<String, Object> triggered = input()
            triggered.put('name', "Triggered confirmations ${index}".toString())
            triggered.put('trigger', trigger)
            triggered.put('blocks', [[type: 'message', template: 'ish.email.enrolmentConfirmation']])
            AssistantChangeSet triggeredChangeSet = proposed(SAM_ID, triggered)
            Assertions.assertFalse(triggeredChangeSet.warnings.any { String it -> it.contains('no query block') }, triggeredChangeSet.warnings.toString())
        }
    }

    @Test
    void nothingIsProposedOrConfirmedWhileDataChangesAreOff() {
        AssistantChangeSet changeSet = proposed(SAM_ID, input())
        config.dataChanges = false

        Assertions.assertTrue(registry.definitions(false, true).empty)
        ModelToolResult result = propose(SAM_ID, input(), false, [])
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.startsWith('There is no such tool'), result.content)

        ForbiddenException refused = Assertions.assertThrows(ForbiddenException, { service.confirm(changeSet.id) } as Executable)
        Assertions.assertEquals(AssistantChangeSetService.DATA_CHANGES_OFF_MSG, (refused.response.entity as ValidationErrorDTO).errorMessage)
        Assertions.assertNull(automation(NAME))
    }

    @Test
    void guidanceOnlyIsEnforcedOnTheServer() {
        Assertions.assertTrue(registry.definitions(true, true).empty)
        List<AssistantCard> cards = []

        ModelToolResult result = propose(SAM_ID, input(), true, cards)

        Assertions.assertTrue(result.error)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals(0, store.changeSetCount(SAM_ID))
    }

    /**
     * No tool of the assistant runs a script: running one is deny-listed for every user, no tool's operation is it, and
     * the propose tool never runs. Saving the automation runs nothing either.
     */
    @Test
    void noToolRunsAScript() {
        AssistantConfig on = new AssistantConfig(dataChanges: true)
        AssistantToolRegistry production = new AssistantToolRegistry(new CountRecordsTool(null, null),
                new LinkToRecordTool(null), new PrefillScreenTool(null), new SearchHelpDocsTool(null),
                new FindFreeRoomsTool(null, null, null), new FindAvailableTutorsTool(null, null, null),
                new SearchAuditLogTool(null, null, null), new ReportFiguresTool(null, null, null), new ShowStepsTool(null),
                new FilterListTool(null, null, null), new CheckConflictsTool(null, null, null, null),
                new StudentLookupTool(null, null), new RefuseWithStepsTool(new ShowStepsTool(null)), new DraftMessageTool(null),
                new PlanScheduleTool(null, null, null, null),
                new ProposeClassFeeTool(null, null, on), new ProposeSavedFilterTool(null, null, null, null, on),
                new ProposeAutomationTool(null, null, null, null, on),
                new PrefillNewCourseTool(null), new PrefillNewEmailTemplateTool(null),
                new PrefillDuplicateClassesTool(null, null, null), new OfferChoicesTool(null, null, null),
                new UndoLastChangeTool(on), new CheckSideEffectsTool(null, null),
                new UnderEnrolledClassesTool(null, null, null), new SuggestTutorsTool(null, null, null, null))

        Assertions.assertEquals(AssistantDenyList.SCRIPT_EXECUTION,
                AssistantDenyList.denied('/v1/list/entity/script/execute', HttpMethod.POST, [:]))
        Assertions.assertEquals(AssistantDenyList.SCRIPT_EXECUTION,
                AssistantDenyList.denied('/v1/list/entity/script/execute/pdf', HttpMethod.GET, [:]))
        production.tools.each { AssistantTool it ->
            Assertions.assertNotEquals(AssistantDenyList.SCRIPT_EXECUTION, AssistantDenyList.denied(it.apiPath, it.httpMethod, [:]), it.name)
            Assertions.assertFalse(it.apiPath.contains('/execute'), it.name)
            Assertions.assertFalse((it.name =~ /(?i)run|execute|enable/).find(), it.name)
        }
        Assertions.assertThrows(UnsupportedOperationException, { production.find(ProposeAutomationTool.NAME).run(input()) } as Executable)

        AssistantChangeSet changeSet = proposed(SAM_ID, input())
        service.confirm(changeSet.id)
        injector.getInstance(AuditService).executorService.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        Assertions.assertEquals(0, ObjectSelect.query(Audit)
                .where(Audit.ENTITY_IDENTIFIER.eq('Script'))
                .and(Audit.ACTION.in(AuditAction.SCRIPT_EXECUTED, AuditAction.SCRIPT_FAILED))
                .selectCount(cayenneService.newContext))
    }

    /**
     * Through the tool loop, as the model asks for it: the reply carries the review card, and nothing is saved.
     */
    @Test
    void modelProposesTheAutomationAndOnlyTheUserSavesIt() {
        loginAs(SAM_ID)
        ScriptedModelProvider fake = new ScriptedModelProvider([
                'tool:propose_automation {"name": "Weekly enrolment confirmations", "description": "", ' +
                        '"trigger": {"type": "Schedule", "entity": "", "schedule": "Weekly (Monday about 7am)"}, ' +
                        '"blocks": [{"type": "query", "entity": "Enrolment", "query": "createdOn last week"}, ' +
                        '{"type": "message", "template": "ish.email.enrolmentConfirmation"}]}',
                'The card proposes the automation Weekly enrolment confirmations, saved disabled.'])
        List<AssistantCard> cards = []

        ModelReply reply = new AssistantToolLoop(config, registry, executor).reply(fake, 'system',
                [ModelMessage.user(REQUEST)], false, cards, new AssistantRequest(SAM_ID, SESSION, REQUEST))

        Assertions.assertEquals('The card proposes the automation Weekly enrolment confirmations, saved disabled.', reply.text)
        Assertions.assertEquals(1, cards.size())
        Assertions.assertTrue(cards[0].reviewCard)
        Assertions.assertNull(automation(NAME))

        service.confirm(cards[0].changeSet.id)
        Assertions.assertEquals(AutomationStatus.INSTALLED_DISABLED, automation(NAME).automationStatus)
    }

    private static Map<String, Object> input() {
        return [name       : NAME,
                description: 'Confirms the enrolments of the past week.',
                trigger    : [type: 'Schedule', entity: '', schedule: 'Weekly (Monday about 7am)'],
                blocks     : [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                              [type: 'message', template: 'ish.email.enrolmentConfirmation']]] as Map<String, Object>
    }

    private static List<Object> reportEmailedTo(String to) {
        return [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                [type: 'report', keycode: 'ish.onCourse.enrolmentReport'],
                [type: 'message', to: to, subject: 'Weekly enrolments', content: 'The enrolments of the week are attached.']] as List<Object>
    }

    private void createReport(String keyCode, String entity) {
        ObjectContext context = cayenneService.newContext
        Report report = context.newObject(Report)
        report.name = keyCode
        report.keyCode = keyCode
        report.entity = entity
        report.body = '<jasperReport/>'
        report.automationStatus = AutomationStatus.ENABLED
        context.commitChanges()
    }

    private void createReport() {
        ObjectContext context = cayenneService.newContext
        Report report = context.newObject(Report)
        report.name = 'Enrolment report'
        report.keyCode = 'ish.onCourse.enrolmentReport'
        report.entity = 'Enrolment'
        report.body = '<jasperReport/>'
        report.automationStatus = AutomationStatus.ENABLED
        context.commitChanges()
    }

    private ModelToolResult propose(Long userId, Map<String, Object> input, boolean guidanceOnly, List<AssistantCard> cards) {
        loginAs(userId)
        return executor.execute(new ModelToolCall('call-1', ProposeAutomationTool.NAME, input), guidanceOnly,
                new AssistantToolExecutor.RoleCache(), cards, new AssistantRequest(userId, SESSION, REQUEST))
    }

    private AssistantChangeSet proposed(Long userId, Map<String, Object> input) {
        List<AssistantCard> cards = []
        ModelToolResult result = propose(userId, input, false, cards)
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

    private Script automation(String name) {
        return ObjectSelect.query(Script).where(Script.NAME.eq(name)).selectFirst(cayenneService.newContext)
    }

    private List<Audit> createAudits() {
        // audit entries are inserted by a single thread executor: once a task submitted now has run, all earlier ones have too
        injector.getInstance(AuditService).executorService.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        return ObjectSelect.query(Audit)
                .where(Audit.ENTITY_IDENTIFIER.eq('Script'))
                .and(Audit.ACTION.eq(AuditAction.CREATE))
                .select(cayenneService.newContext)
    }
}
