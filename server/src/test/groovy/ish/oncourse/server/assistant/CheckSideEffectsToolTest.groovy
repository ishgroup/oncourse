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
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantLink
import ish.oncourse.server.assistant.tool.AssistantToolException
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.CheckSideEffectsTool
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.security.api.permission.PermissionCheckingResult
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.SelectById
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import static org.mockito.ArgumentMatchers.anyString
import static org.mockito.ArgumentMatchers.eq
import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * The side effects of an action the user does themselves (G-07), worked out from the records as they are now, never
 * from the AI model's words: e.g. which automations cancelling a class runs, how many enrolled students they may
 * message and whether the website lists the class. Classes, students and automations: see
 * assistantSideEffectsDataSet.xml. ATT1-123 has 2 students enrolled and is listed on the website; the class
 * cancelled automation "Send class cancellation" is enabled and sends messages, "Tutor cancellation notice" is disabled.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantSideEffectsDataSet.xml')
class CheckSideEffectsToolTest extends TestWithDatabase {

    private static final String NO_ENROLMENT = 'No enrolment is cancelled: the class has no successful enrolment with an invoice.'
    private static final String WEBSITE = 'The website lists this class now: it comes off the website once cancelled.'

    private IPermissionService permissions
    private CheckSideEffectsTool tool

    @BeforeEach
    void createTool() {
        permissions = mock(IPermissionService)
        when(permissions.hasAccess(anyString(), anyString())).thenReturn(PermissionCheckingResult.successful())
        tool = new CheckSideEffectsTool(cayenneService, permissions)
    }

    @Test
    void cancellingAClassListsItsAutomationsStudentsAndWebsiteListing() {
        AssistantLink result = run('ATT1-123')

        AssistantCard card = result.card
        Assertions.assertTrue(card.sideEffectsCard)
        Assertions.assertFalse(card.reviewCard)
        Assertions.assertEquals('If you cancel ATT1-123 Basic computer skills', card.title)
        Assertions.assertEquals('CourseClass', card.entity)
        Assertions.assertEquals(1L, card.entityId)
        Assertions.assertNotNull(card.asOf)
        Assertions.assertEquals([NO_ENROLMENT,
                                 'Automation "Send class cancellation" runs when the class is cancelled and sends messages: it may notify up to 2 enrolled students.',
                                 WEBSITE], card.sideEffects)
        Assertions.assertEquals([AssistantChangeSet.SideEffectType.OTHER, AssistantChangeSet.SideEffectType.MESSAGE,
                                 AssistantChangeSet.SideEffectType.WEBSITE], card.sideEffectTypes)

        // the model gets the same lines, to state only those
        Map<String, Object> forModel = result.result as Map<String, Object>
        Assertions.assertEquals(card.sideEffects, forModel.sideEffects)

        // it changes nothing
        Assertions.assertNotEquals(Boolean.TRUE, SelectById.query(CourseClass, 1L).selectOne(cayenneService.newContext).isCancelled)
    }

    @Test
    void automationsAreNamedOnlyToUsersWhoMayViewThem() {
        when(permissions.hasAccess(eq(PermissionServiceFactory.ROOT_API + CheckSideEffectsTool.VIEW_AUTOMATION_PATH), anyString()))
                .thenReturn(new PermissionCheckingResult(false))

        Assertions.assertTrue(run('ATT1-123').card.sideEffects.contains(
                'An automation runs when the class is cancelled and sends messages: it may notify up to 2 enrolled students.'))
    }

    @Test
    void withoutAMessagingAutomationNoStudentIsSaidToBeNotified() {
        ObjectContext context = cayenneService.newContext
        SelectById.query(Script, 20L).selectOne(context).automationStatus = AutomationStatus.INSTALLED_DISABLED
        context.commitChanges()

        // ATT1-124 isn't shown on the website: no website line
        Assertions.assertEquals([NO_ENROLMENT, CheckSideEffectsTool.NO_MESSAGES], run('ATT1-124').card.sideEffects)
    }

    @Test
    void aCancelledClassIsRefused() {
        ObjectContext context = cayenneService.newContext
        SelectById.query(CourseClass, 1L).selectOne(context).isCancelled = true
        context.commitChanges()

        AssistantToolException e = Assertions.assertThrows(AssistantToolException, { run('ATT1-123') } as Executable)
        Assertions.assertTrue(e.message.contains('cancelled already'), e.message)
    }

    @Test
    void onlyTheListedActionsAndAClassAreAccepted() {
        Assertions.assertNull(tool.invalidInput([action: 'cancel_class', record: 'ATT1-123'] as Map<String, Object>))
        Assertions.assertNull(tool.invalidInput([action: 'cancel_class', record: 'id:1'] as Map<String, Object>))
        Assertions.assertNotNull(tool.invalidInput([action: 'delete_class', record: 'ATT1-123'] as Map<String, Object>))
        Assertions.assertNotNull(tool.invalidInput([action: 'cancel_class'] as Map<String, Object>))
        Assertions.assertNotNull(tool.invalidInput([action: 'cancel_class', record: 'ATT1-123', students: 12] as Map<String, Object>))
        // not strict: Bedrock's strict grammar doesn't grow, the tool checks its input itself
        Assertions.assertFalse(AssistantToolRegistry.strict(tool))
        Assertions.assertEquals(['CourseClass', 'Enrolment'], tool.viewedEntities([:]))
        Assertions.assertFalse(tool.returnsStudentData)
    }

    private AssistantLink run(String record) {
        return tool.run([action: CheckSideEffectsTool.CANCEL_CLASS, record: record] as Map<String, Object>) as AssistantLink
    }
}
