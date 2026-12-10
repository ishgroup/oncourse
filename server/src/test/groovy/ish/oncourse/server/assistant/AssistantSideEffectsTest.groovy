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
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantSideEffects
import ish.oncourse.server.assistant.tool.ProposeClassFeeTool
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.security.api.permission.PermissionCheckingResult
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.access.DataContext
import org.apache.cayenne.query.SelectById
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import javax.ws.rs.HttpMethod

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

    private IPermissionService permissions
    private ProposeClassFeeTool tool

    @BeforeEach
    void createTool() {
        permissions = mock(IPermissionService)
        when(permissions.hasAccess(anyString(), anyString())).thenReturn(PermissionCheckingResult.successful())
        tool = new ProposeClassFeeTool(cayenneService, permissions, new AssistantConfig(dataChanges: true))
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
        Assertions.assertTrue(changeSet.confirmable, changeSet.problems.toString())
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
    }

    @Test
    void singleListedClass() {
        AssistantChangeSet changeSet = propose(['ATT1-123'])

        Assertions.assertTrue(changeSet.sideEffects.contains(
                'Automation "Fee change notice" runs when the class is saved and sends messages: it may notify up to 2 enrolled students.'),
                changeSet.sideEffects.toString())
        Assertions.assertEquals('The website lists this class: it will show the new fee.', changeSet.sideEffects.last())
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

        Assertions.assertEquals([], propose(['HID1-125']).sideEffects)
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
