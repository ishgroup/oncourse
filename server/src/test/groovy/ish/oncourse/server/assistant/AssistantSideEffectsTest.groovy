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

import groovy.transform.CompileStatic
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.common.types.AutomationStatus
import ish.common.types.SystemEventType
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantSideEffects
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.ProposeClassFeeTool
import ish.oncourse.server.cayenne.Audit
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.scripting.GroovyScriptService
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.security.api.permission.PermissionCheckingResult
import ish.oncourse.server.services.AuditService
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.types.AuditAction
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.access.DataContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import javax.ws.rs.HttpMethod
import java.util.concurrent.TimeUnit

import static org.mockito.ArgumentMatchers.anyString
import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Side effects on the review card of a class fee change: the automations enabled for the trigger the change fires,
 * how many students they may message and the website listings that show the new fee. Only effects that will actually
 * happen are listed: an automation only while it is enabled, and only for its own record, event and field.
 * Classes, students and automations: see assistantSideEffectsDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantSideEffectsDataSet.xml')
class AssistantSideEffectsTest extends TestWithDatabase {

    private static final String FEE_NOTICE_TWO = 'Automation "Fee change notice" runs when each class is saved and sends messages: it may notify up to 2 enrolled students.'
    private static final String LMS_SYNC_TWO = 'Automation "Sync class to LMS" runs when each class is saved.'
    private static final String BUDGET_WATCHER_TWO = 'Automation "Budget watcher" runs when the fee of each class is saved.'

    private static final String SESSION = 'session-1'

    private IPermissionService permissions
    private ProposeClassFeeTool tool
    private AssistantConversationStore store
    private AssistantChangeSetService service

    @BeforeEach
    void createTool() {
        permissions = mock(IPermissionService)
        when(permissions.hasAccess(anyString(), anyString())).thenReturn(PermissionCheckingResult.successful())
        AssistantConfig config = new AssistantConfig(dataChanges: true)
        tool = new ProposeClassFeeTool(cayenneService, permissions, config)

        // Confirm and Undo as the admin, in their session
        ISystemUserService users = mock(ISystemUserService)
        when(users.getCurrentSessionId()).thenReturn(SESSION)
        when(users.getCurrentUser()).thenReturn(SelectById.query(SystemUser, 1L).selectOne(cayenneService.newContext))
        PreferenceController preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantEnabled(true)
        preferences.setAssistantAdminOnly(false)
        store = new AssistantConversationStore()
        service = new AssistantChangeSetService(preferences, users, store,
                new AssistantToolRegistry([tool as AssistantTool]), config, cayenneService)
    }

    @Test
    void confirmFiresTheListedAutomationsOnly() {
        // the automations' entity triggers as the server loads them at start, from the automations enabled now
        GroovyScriptService scripts = injector.getInstance(GroovyScriptService)
        scripts.initTriggers()

        AssistantChangeSet changeSet = propose(['ATT1-123', 'ATT1-124'])
        Assertions.assertEquals([FEE_NOTICE_TWO, LMS_SYNC_TWO, BUDGET_WATCHER_TWO,
                                 'The website lists 1 of these classes: it will show the new fee.'], changeSet.sideEffects)
        store.addChangeSet(changeSet)

        // a real Confirm: the commit listener of the server runs the automations its changes trigger
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.confirm(changeSet.id).status)

        // the automations run one at a time, in the order they were triggered: once one run after the Confirm has
        // finished, every one the Confirm triggered has
        scripts.runScript(SelectById.query(Script, 30L).selectOne(cayenneService.newContext))
        Set<Long> ran = scriptsRun()
        long waitUntil = System.currentTimeMillis() + 20000
        while (!ran.contains(30L) && System.currentTimeMillis() < waitUntil) {
            Thread.sleep(200)
            ran = scriptsRun()
        }
        Assertions.assertTrue(ran.contains(30L), ran.toString())
        ran.remove(30L)
        // exactly the automations on the card: Fee change notice, Sync class to LMS and Budget watcher; not the
        // disabled one, nor those of maximumPlaces, of creating a class, or of contacts
        Assertions.assertEquals([10L, 11L, 13L] as Set, ran)
    }

    @Test
    void undoIsNotRefusedWhenAnAutomationOrTheWebsiteFlagChangedSince() {
        AssistantChangeSet changeSet = propose(['ATT1-123'])
        store.addChangeSet(changeSet)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, service.confirm(changeSet.id).status)

        // an enabled class fee automation is edited, another one enabled and the course taken off the website: they
        // would refuse a Confirm, but Undo checks only the records the change wrote
        ObjectContext context = cayenneService.newContext
        Script script = SelectById.query(Script, 10L).selectOne(context)
        script.script = 'message { template "ish.email.feeChangeV2"; record record.enrolments }'
        SelectById.query(Script, 12L).selectOne(context).automationStatus = AutomationStatus.ENABLED
        SelectById.query(Course, 1L).selectOne(context).isShownOnWeb = false
        context.commitChanges()

        Assertions.assertEquals(AssistantChangeSet.Status.UNDONE, service.undo(changeSet.id).status)
        Assertions.assertEquals(0, new BigDecimal('220.00').compareTo(
                SelectById.query(CourseClass, 1L).selectOne(cayenneService.newContext).feeIncGst.toBigDecimal()))
    }

    /**
     * @return the ids of the automations that ran, successfully or not, as audited
     */
    private Set<Long> scriptsRun() {
        injector.getInstance(AuditService).executorService.submit({} as Runnable).get(10, TimeUnit.SECONDS)
        return ObjectSelect.query(Audit)
                .where(Audit.ENTITY_IDENTIFIER.eq('Script'))
                .and(Audit.ACTION.in(AuditAction.SCRIPT_EXECUTED, AuditAction.SCRIPT_FAILED))
                .select(cayenneService.newContext)
                .collect { Audit it -> it.entityId } as Set<Long>
    }

    @Test
    void enabledAutomationsOfTheTriggerRecipientsAndWebsiteListingsAreListed() {
        AssistantChangeSet changeSet = propose(['ATT1-123', 'ATT1-124'])

        // the enabled automations of class and fee updates; not the disabled one, nor those of another field
        // (maximumPlaces), event (create) or record (contact). Students 1 and 2 are enrolled, student 3's enrolment
        // is cancelled
        Assertions.assertEquals([
                FEE_NOTICE_TWO,
                LMS_SYNC_TWO,
                BUDGET_WATCHER_TWO,
                // ATT1-124 isn't shown on the website
                'The website lists 1 of these classes: it will show the new fee.',
        ], changeSet.sideEffects)
        // the kind of each, for the card's icons: the automation that sends messages, the others, the listing
        Assertions.assertEquals([AssistantChangeSet.SideEffectType.MESSAGE, AssistantChangeSet.SideEffectType.OTHER,
                                 AssistantChangeSet.SideEffectType.OTHER, AssistantChangeSet.SideEffectType.WEBSITE],
                changeSet.sideEffectTypes)
        Assertions.assertTrue(changeSet.confirmable, changeSet.problems.toString())
        // Undo saves the classes again: the card says the automations run again
        Assertions.assertTrue(changeSet.notUndoable.contains(ProposeClassFeeTool.NOT_UNDONE_AUTOMATIONS), changeSet.notUndoable.toString())
        // side effects aren't warnings
        Assertions.assertFalse(changeSet.warnings.any { String it -> it.contains('Automation') }, changeSet.warnings.toString())
    }

    @Test
    void noRecipientsAndNoListingWhenNobodyIsEnrolledAndTheCourseIsHidden() {
        AssistantChangeSet changeSet = propose(['HID1-125'])

        // the class is shown on the web, but its course isn't
        Assertions.assertEquals([
                'Automation "Fee change notice" runs when the class is saved and sends messages.',
                'Automation "Sync class to LMS" runs when the class is saved.',
                'Automation "Budget watcher" runs when the fee of the class is saved.',
        ], changeSet.sideEffects)
        // nor does Undo say the website shows the new fee
        Assertions.assertFalse(changeSet.notUndoable.contains(ProposeClassFeeTool.NOT_UNDONE_WEBSITE), changeSet.notUndoable.toString())
    }

    @Test
    void singleListedClass() {
        AssistantChangeSet changeSet = propose(['ATT1-123'])

        Assertions.assertTrue(changeSet.sideEffects.contains(
                'Automation "Fee change notice" runs when the class is saved and sends messages: it may notify up to 2 enrolled students.'),
                changeSet.sideEffects.toString())
        Assertions.assertEquals('The website lists this class: it will show the new fee.', changeSet.sideEffects.last())
        // and Undo says the website shows the new fee until then
        Assertions.assertTrue(changeSet.notUndoable.contains(ProposeClassFeeTool.NOT_UNDONE_WEBSITE), changeSet.notUndoable.toString())
    }

    @Test
    void noListingWhenTheClassIsCancelled() {
        ObjectContext context = cayenneService.newContext
        SelectById.query(CourseClass, 1L).selectOne(context).isCancelled = true
        context.commitChanges()

        assertNotListed(propose(['ATT1-123']))
    }

    @Test
    void noListingWhenTheClassHasFinished() {
        // the class has no sessions: its end is kept as set
        ObjectContext context = cayenneService.newContext
        SelectById.query(CourseClass, 1L).selectOne(context).endDateTime = new Date(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1))
        context.commitChanges()

        assertNotListed(propose(['ATT1-123']))
    }

    /**
     * Neither the card's side effects nor what Undo can't reverse mention the website.
     */
    private static void assertNotListed(AssistantChangeSet changeSet) {
        Assertions.assertFalse(changeSet.sideEffects.any { String it -> it.contains('website') }, changeSet.sideEffects.toString())
        Assertions.assertFalse(changeSet.notUndoable.contains(ProposeClassFeeTool.NOT_UNDONE_WEBSITE), changeSet.notUndoable.toString())
    }

    @Test
    void notificationWarningOnlyWhileTheAutomationIsEnabled() {
        setStatus(10L, AutomationStatus.INSTALLED_DISABLED)

        List<String> effects = propose(['ATT1-123', 'ATT1-124']).sideEffects
        Assertions.assertFalse(effects.any { String it -> it.contains('Fee change notice') }, effects.toString())
        Assertions.assertFalse(effects.any { String it -> it.contains('notify') }, effects.toString())

        setStatus(12L, AutomationStatus.ENABLED)

        effects = propose(['ATT1-123', 'ATT1-124']).sideEffects
        Assertions.assertTrue(effects.contains(
                'Automation "Price review notice" runs when each class is saved and sends messages: it may notify up to 2 enrolled students.'),
                effects.toString())
    }

    @Test
    void automationsAreNotNamedToUsersWhoCantViewThem() {
        when(permissions.hasAccess(PermissionServiceFactory.ROOT_API + ProposeClassFeeTool.VIEW_AUTOMATION_PATH, HttpMethod.GET))
                .thenReturn(new PermissionCheckingResult(false))

        Assertions.assertEquals([
                'An automation runs when each class is saved and sends messages: it may notify up to 2 enrolled students.',
                'An automation runs when each class is saved.',
                'An automation runs when the fee of each class is saved.',
                'The website lists 1 of these classes: it will show the new fee.',
        ], propose(['ATT1-123', 'ATT1-124']).sideEffects)
    }

    @Test
    void messageBlocksOfAutomations() {
        ObjectContext context = cayenneService.newContext
        Script script = context.newObject(Script)
        ['message { template "x" }', 'email {\n to "a@example.edu" }', 'smtp { to "a@example.edu" }', 'sms(to: "0400")'].each { String body ->
            script.script = body
            Assertions.assertTrue(AssistantSideEffects.sendsMessages(script), body)
        }
        ['lms.sync(record)', 'def messageCount = 1', 'record.email = "a@example.edu"'].each { String body ->
            script.script = body
            Assertions.assertFalse(AssistantSideEffects.sendsMessages(script), body)
        }
        context.rollbackChanges()
    }

    @Test
    void noSideEffectsWithoutAutomationsOrListings() {
        [10L, 11L, 13L].each { Long id -> setStatus(id, AutomationStatus.INSTALLED_DISABLED) }

        AssistantChangeSet changeSet = propose(['HID1-125'])
        Assertions.assertEquals([], changeSet.sideEffects)
        Assertions.assertFalse(changeSet.notUndoable.contains(ProposeClassFeeTool.NOT_UNDONE_AUTOMATIONS), changeSet.notUndoable.toString())
    }

    @Test
    void unrelatedAutomationChangesAndNewEnrolmentsDontRefuseConfirm() {
        AssistantChangeSet changeSet = propose(['ATT1-123'])

        // the listed automation's description and text change, but it still runs and still sends messages; the
        // disabled one and the contact one change too; and student 3 enrols again
        ObjectContext context = cayenneService.newContext
        Script notice = SelectById.query(Script, 10L).selectOne(context)
        notice.description = 'Tells the students about the new fee'
        notice.script = 'message { template "ish.email.feeChangeV2"; record record.enrolments }'
        SelectById.query(Script, 12L).selectOne(context).description = 'Not used'
        SelectById.query(Script, 15L).selectOne(context).name = 'Contact sync v2'
        context.commitChanges()
        Assertions.assertEquals(1, sql('UPDATE Enrolment SET status = 3 WHERE id = 3'))

        Assertions.assertTrue(applies(changeSet))

        // what the card says of it changes: it no longer sends messages
        notice = SelectById.query(Script, 10L).selectOne(context)
        notice.script = 'lms.notify(record)'
        context.commitChanges()
        Assertions.assertFalse(applies(changeSet))
    }

    @Test
    void changeProposedWithoutSideEffectsRecordedCanBeConfirmed() {
        AssistantChangeSet proposed = propose(['ATT1-123'])
        // e.g. proposed before side effects were recorded
        List<AssistantChangeSet.Change> changes = proposed.changes.collect { AssistantChangeSet.Change it ->
            new AssistantChangeSet.Change(it.entity, it.entityId, it.record, it.field, it.before, it.after,
                    it.target.findAll { String key, Object value -> key != ProposeClassFeeTool.SIDE_EFFECT_INPUTS },
                    it.proposedRecords)
        }
        AssistantChangeSet old = new AssistantChangeSet(proposed.id, new AssistantRequest(1L, SESSION, 'Change the fee to $250'),
                proposed.toolName, proposed.title, changes, proposed.notAffected, proposed.warnings, proposed.problems, proposed.created)
        setStatus(12L, AutomationStatus.ENABLED)

        Assertions.assertTrue(applies(old))
    }

    /**
     * Saves on a connection of its own, as another user's request would, without lifecycle callbacks.
     *
     * @return the rows changed
     */
    private int sql(String statement) {
        java.sql.Connection connection = cayenneService.dataSource.connection
        try {
            connection.autoCommit = true
            return connection.prepareStatement(statement).executeUpdate()
        } finally {
            connection.close()
        }
    }

    @Test
    void classCancelledAutomationsOnlyWhileEnabled() {
        ObjectContext context = cayenneService.newContext

        Assertions.assertEquals(['Send class cancellation'],
                AssistantSideEffects.onEvent(context, SystemEventType.CLASS_CANCELLED)*.name)
        Assertions.assertTrue(AssistantSideEffects.sendsMessages(AssistantSideEffects.onEvent(context, SystemEventType.CLASS_CANCELLED)[0]))
        Assertions.assertEquals([], AssistantSideEffects.onEvent(context, SystemEventType.CLASS_PUBLISHED))

        setStatus(20L, AutomationStatus.INSTALLED_DISABLED)
        setStatus(21L, AutomationStatus.ENABLED)

        Assertions.assertEquals(['Tutor cancellation notice'],
                AssistantSideEffects.onEvent(cayenneService.newContext, SystemEventType.CLASS_CANCELLED)*.name)
    }

    @Test
    void confirmIsRefusedWhenTheSideEffectsChanged() {
        AssistantChangeSet changeSet = propose(['ATT1-123'])
        Assertions.assertTrue(applies(changeSet))

        // an automation enabled since the proposal would run without being on the card
        setStatus(12L, AutomationStatus.ENABLED)
        Assertions.assertFalse(applies(changeSet))

        changeSet = propose(['ATT1-123'])
        Assertions.assertTrue(applies(changeSet))

        // the course was taken off the website since the proposal
        ObjectContext context = cayenneService.newContext
        Course course = SelectById.query(Course, 1L).selectOne(context)
        course.isShownOnWeb = false
        context.commitChanges()
        Assertions.assertFalse(applies(changeSet))
    }

    private AssistantChangeSet propose(List<String> classes) {
        return tool.propose([classes: classes, fee: '250.00'] as Map<String, Object>,
                new AssistantRequest(1L, 'session-1', 'Change the fee to $250'))
    }

    /**
     * @return true if the change set would still apply; nothing is saved
     */
    private boolean applies(AssistantChangeSet changeSet) {
        DataContext context = cayenneService.newContext
        try {
            return tool.apply(changeSet, context)
        } finally {
            context.rollbackChanges()
        }
    }

    private void setStatus(Long scriptId, AutomationStatus status) {
        ObjectContext context = cayenneService.newContext
        Script script = SelectById.query(Script, scriptId).selectOne(context)
        script.automationStatus = status
        context.commitChanges()
    }
}
