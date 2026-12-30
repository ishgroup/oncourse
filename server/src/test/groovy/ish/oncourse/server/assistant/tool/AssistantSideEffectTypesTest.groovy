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

package ish.oncourse.server.assistant.tool

import groovy.transform.CompileStatic
import ish.oncourse.server.cayenne.Script
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import static ish.oncourse.server.assistant.tool.AssistantChangeSet.SideEffectType.MESSAGE
import static ish.oncourse.server.assistant.tool.AssistantChangeSet.SideEffectType.OTHER
import static ish.oncourse.server.assistant.tool.AssistantChangeSet.SideEffectType.WEBSITE

/**
 * The kinds of the side effects on the review card of a class fee change, for the card's icons: an automation that
 * sends messages is a message, another automation is other, a website listing is website. Their text stays as it was.
 */
@CompileStatic
class AssistantSideEffectTypesTest {

    private static Script script(String name, String text) {
        Script script = new Script()
        script.name = name
        script.script = text
        return script
    }

    @Test
    void automationsThatSendMessagesAreMessagesTheOthersOther() {
        List<Script> scripts = [script('Fee change notice', 'message { template "fee" }'),
                                script('Sync class to LMS', 'record.sync()')]

        List<AssistantChangeSet.SideEffect> effects = AssistantSideEffects.automationEffects(scripts,
                'when the class is saved', 11, true)

        Assertions.assertEquals([
                new AssistantChangeSet.SideEffect('Automation "Fee change notice" runs when the class is saved and sends messages: it may notify up to 11 enrolled students.', MESSAGE),
                new AssistantChangeSet.SideEffect('Automation "Sync class to LMS" runs when the class is saved.', OTHER),
        ], effects)
        // the lines without kinds are the same, in the same order
        Assertions.assertEquals(effects*.text, AssistantSideEffects.automations(scripts, 'when the class is saved', 11, true))
    }

    @Test
    void unnamedAutomationsAreListedOnceWithTheirKinds() {
        List<Script> scripts = [script('A', 'email { to "x" }'), script('B', 'sms(to: "x")'), script('C', 'record.sync()'),
                                script('D', 'record.audit()')]

        List<AssistantChangeSet.SideEffect> effects = AssistantSideEffects.automationEffects(scripts,
                'when each class is saved', 0, false)

        Assertions.assertEquals([
                new AssistantChangeSet.SideEffect('An automation runs when each class is saved and sends messages.', MESSAGE),
                new AssistantChangeSet.SideEffect('An automation runs when each class is saved.', OTHER),
        ], effects)
        Assertions.assertEquals(effects*.text, AssistantSideEffects.automations(scripts, 'when each class is saved', 0, false))
    }

    @Test
    void websiteListingsAreWebsite() {
        Assertions.assertNull(ProposeClassFeeTool.websiteEffect(1, 0))
        Assertions.assertEquals(new AssistantChangeSet.SideEffect('The website lists this class: it will show the new fee.', WEBSITE),
                ProposeClassFeeTool.websiteEffect(1, 1))
        Assertions.assertEquals(new AssistantChangeSet.SideEffect('The website lists these 2 classes: they will show the new fee.', WEBSITE),
                ProposeClassFeeTool.websiteEffect(2, 2))
        Assertions.assertEquals(new AssistantChangeSet.SideEffect('The website lists 1 of these classes: it will show the new fee.', WEBSITE),
                ProposeClassFeeTool.websiteEffect(3, 1))
        Assertions.assertEquals(new AssistantChangeSet.SideEffect('The website lists 2 of these classes: they will show the new fee.', WEBSITE),
                ProposeClassFeeTool.websiteEffect(3, 2))
    }

    @Test
    void changeSetKeepsTheTextOfItsSideEffectsAndTheirKindsInOrder() {
        AssistantChangeSet changeSet = AssistantChangeSet.withSideEffects('cs-1', new AssistantRequest(1L, 's1', 'Raise the fee'),
                'propose_class_fee', 'Change the fee', [], [], [],
                [new AssistantChangeSet.SideEffect('Automation "Sync class to LMS" runs when the class is saved.', OTHER),
                 new AssistantChangeSet.SideEffect('The website lists this class: it will show the new fee.', WEBSITE)],
                [], [], 0L)

        Assertions.assertEquals(['Automation "Sync class to LMS" runs when the class is saved.',
                                 'The website lists this class: it will show the new fee.'], changeSet.sideEffects)
        Assertions.assertEquals([OTHER, WEBSITE], changeSet.sideEffectTypes)
    }

    @Test
    void changeSetWithSideEffectsAsTextHasNoKinds() {
        AssistantChangeSet changeSet = new AssistantChangeSet('cs-1', new AssistantRequest(1L, 's1', 'Raise the fee'),
                'propose_class_fee', 'Change the fee', [], [], [], ['The website lists this class: it will show the new fee.'],
                [], [], 0L)

        Assertions.assertEquals(['The website lists this class: it will show the new fee.'], changeSet.sideEffects)
        Assertions.assertEquals([], changeSet.sideEffectTypes)
    }

    @Test
    void changesHaveNoStatusUnlessTheClashCheckGaveOne() {
        Assertions.assertNull(new AssistantChangeSet.Change('CourseClass', 1L, 'ATT1-123', 'Fee (inc tax)', '220.00',
                '250.00', [:], [:]).status)
        Assertions.assertEquals(AssistantChangeSet.ChangeStatus.FREE, new AssistantChangeSet.Change('CourseClass', 1L,
                'HLTAID011-04', 'Room', 'Room 1', 'Room 3', [:], [:], AssistantChangeSet.ChangeStatus.FREE).status)
    }
}
