/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.tool

import groovy.json.JsonSlurper
import groovy.transform.CompileStatic
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.assistant.AssistantConversationService
import ish.oncourse.server.assistant.AssistantToolLoop
import ish.oncourse.server.assistant.helpdocs.HelpDocsChunk
import ish.oncourse.server.assistant.helpdocs.HelpDocsIndex
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.permission.PermissionCheckingResult
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import static org.mockito.ArgumentMatchers.anyString
import static org.mockito.Mockito.mock
import static org.mockito.Mockito.verify
import static org.mockito.Mockito.when

/**
 * show_steps (Guidance mode) over the small in-memory help docs index of {@link SearchHelpDocsToolTest}, without
 * Bedrock and without a database.
 */
@CompileStatic
class ShowStepsToolTest {

    static final String BASE = SearchHelpDocsToolTest.BASE

    static final List<String> CANCEL_STEPS = [
            'Go to Classes and open HLTAID011-04 (Sat 19 Dec).',
            'Click Cancel class in the cogwheel menu.',
            'Choose a refund or a transfer for the 11 enrolled students.',
            'Click Confirm cancellation.',
    ]

    static ShowStepsTool tool(HelpDocsIndex index = SearchHelpDocsToolTest.index()) {
        return new ShowStepsTool(new SearchHelpDocsToolTest.FixedIndexService('124.2.2', index))
    }

    static Map<String, Object> input(Object title, Object steps, Object helpUrl) {
        return [title: title, steps: steps, helpUrl: helpUrl] as Map<String, Object>
    }

    static AssistantToolExecutor executor(AssistantTool... tools) {
        IPermissionService permissions = mock(IPermissionService)
        when(permissions.hasAccess(anyString(), anyString())).thenReturn(new PermissionCheckingResult(true))
        // a mock answers false: student data isn't allowed, and the tool still runs as it reads none
        return new AssistantToolExecutor(permissions, mock(PreferenceController), null, new AssistantToolRegistry(tools.toList()))
    }

    @Test
    void guidanceToolWithAStrictSchema() {
        ShowStepsTool tool = tool()

        Assertions.assertEquals('show_steps', tool.name)
        Assertions.assertEquals(AssistantToolKind.GUIDANCE, tool.kind)
        Assertions.assertTrue(tool.kind.allowedInGuidanceOnly)
        Assertions.assertTrue(tool.pilotAllowed)
        Assertions.assertFalse(tool.returnsStudentData)
        Assertions.assertEquals(ToolDataAccess.NONE, tool.dataAccess(input('Cancel a class', CANCEL_STEPS, '')))
        // every property is required, the steps are a list of strings
        Assertions.assertEquals([ShowStepsTool.TITLE, ShowStepsTool.STEPS, ShowStepsTool.HELP_URL, ShowStepsTool.CAN_DO_FOR_USER],
                AssistantToolRegistry.definition(tool).required)
        Assertions.assertEquals('boolean', (tool.inputProperties.get(ShowStepsTool.CAN_DO_FOR_USER) as Map<String, Object>).type)
        Map<String, Object> steps = tool.inputProperties.get(ShowStepsTool.STEPS) as Map<String, Object>
        Assertions.assertEquals('array', steps.type)
        Assertions.assertEquals([type: 'string'], steps.items)
        // the model is told to fill the steps in with the user's records and not to repeat them
        Assertions.assertTrue(tool.description.contains("Fill the steps in with the user's own records"))
        Assertions.assertTrue(tool.description.contains("Don't repeat the steps or the URL in your reply"))
    }

    @Test
    void stepsCardWithTheHelpPageOfThePassage() {
        AssistantLink built = tool().run(input(' Cancel a class ', CANCEL_STEPS.collect { " ${it} ".toString() },
                BASE + 'cancelling-a-class')) as AssistantLink

        AssistantCard card = built.card
        Assertions.assertTrue(card.stepsCard)
        Assertions.assertEquals(AssistantCard.STEPS, card.type)
        Assertions.assertEquals('Cancel a class', card.title)
        Assertions.assertEquals(CANCEL_STEPS, card.steps)
        Assertions.assertEquals(BASE + 'cancelling-a-class', card.helpUrl)
        // the title comes from the index, not from the model
        Assertions.assertEquals('Cancelling a Class', card.helpTitle)
        Assertions.assertEquals('124.2', card.helpRelease)
        Assertions.assertTrue(card.docsAvailable)
        Assertions.assertNull(card.route)
        Assertions.assertEquals([], card.prefilledFields)
        // the log never gets the steps
        Assertions.assertEquals('AssistantCard{steps, 4}', card.toString())

        Assertions.assertEquals(true, built.result.docsAvailable)
        Assertions.assertEquals('Cancelling a Class', built.result.readMore)
    }

    @Test
    void helpPageOfASectionOrOfThePageOfAPassage() {
        AssistantCard section = (tool().run(input('Report on cancelled classes', ['Run the Cancelled classes count report.'],
                BASE + 'cancelling-a-class#reporting-on-cancelled-classes')) as AssistantLink).card
        Assertions.assertEquals(BASE + 'cancelling-a-class#reporting-on-cancelled-classes', section.helpUrl)
        Assertions.assertEquals('Cancelling a Class: Reporting on cancelled classes', section.helpTitle)

        // a section the index doesn't have links to its page
        AssistantCard page = (tool().run(input('Cancel a class', CANCEL_STEPS, BASE + 'timetable#by-week')) as AssistantLink).card
        Assertions.assertEquals(BASE + 'timetable', page.helpUrl)
        Assertions.assertEquals('Timetable', page.helpTitle)
    }

    /**
     * The model can't link anywhere but a page of the help docs index.
     */
    @Test
    void urlThatIsNotAHelpPageIsRefused() {
        AssistantToolException e = Assertions.assertThrows(AssistantToolException, {
            tool().run(input('Cancel a class', CANCEL_STEPS, 'https://evil.example.test/cancelling-a-class'))
        } as Executable)
        Assertions.assertEquals(ShowStepsTool.NOT_A_HELP_PAGE, e.message)

        // nor a page of the index that isn't https
        HelpDocsIndex plain = new HelpDocsIndex('124.2', 'fixture', null, null, 0,
                [new HelpDocsChunk('Classes', null, 'http://docs.example.test/docs/classes', 'A class.', null)])
        Assertions.assertThrows(AssistantToolException, {
            tool(plain).run(input('Open a class', ['Go to Classes.'], 'http://docs.example.test/docs/classes'))
        } as Executable)

        // through the executor the model gets the error to correct its call, and no card is made
        List<AssistantCard> cards = []
        ModelToolResult result = executor(tool()).execute(new ModelToolCall('toolu_1', ShowStepsTool.NAME,
                input('Cancel a class', CANCEL_STEPS, 'https://evil.example.test/x')), false, new AssistantToolExecutor.RoleCache(), cards)
        Assertions.assertTrue(result.error)
        Assertions.assertTrue(result.content.contains('The helpUrl is not a page of the onCourse help docs'), result.content)
        Assertions.assertEquals([], cards)
    }

    @Test
    void stepsWithoutAHelpPage() {
        AssistantLink built = tool().run(input('Cancel a class', CANCEL_STEPS, '')) as AssistantLink

        Assertions.assertNull(built.card.helpUrl)
        Assertions.assertNull(built.card.helpTitle)
        Assertions.assertTrue(built.card.docsAvailable)
        Assertions.assertEquals('no help page', built.result.readMore)
    }

    /**
     * The card offers "Do it for me" only when the model says one of its tools can do it, e.g. prefill the new class
     * screen: not to open a screen or change settings, which it would then refuse.
     */
    @Test
    void stepsCardOffersToDoItOnlyWhenTheModelCan() {
        Map<String, Object> canDo = input('Add a class of HLTAID011', CANCEL_STEPS, '')
        canDo.put(ShowStepsTool.CAN_DO_FOR_USER, true)
        Map<String, Object> cannotDo = input('Open Preferences', CANCEL_STEPS, '')
        cannotDo.put(ShowStepsTool.CAN_DO_FOR_USER, false)

        Assertions.assertTrue((tool().run(canDo) as AssistantLink).card.canDoForUser)
        Assertions.assertFalse((tool().run(cannotDo) as AssistantLink).card.canDoForUser)
        // absent, e.g. for a refusal sharing these checks: never offered
        Assertions.assertFalse((tool().run(input('Cancel a class', CANCEL_STEPS, '')) as AssistantLink).card.canDoForUser)
        // without help docs for the release too
        Assertions.assertTrue((new ShowStepsTool(new SearchHelpDocsToolTest.FixedIndexService('125.0.1', null))
                .run(canDo) as AssistantLink).card.canDoForUser)
        // a refusal built from steps that could be done still never offers it
        AssistantCard steps = (tool().run(canDo) as AssistantLink).card
        Assertions.assertNull(AssistantCard.forRefusal(steps, "I can't.", AssistantAccessRight.unknown()).canDoForUser)
        // only steps cards carry it
        Assertions.assertNull(AssistantCard.forDraft('Students', null, 'Hi').canDoForUser)

        ShowStepsTool tool = tool()
        Assertions.assertNull(tool.invalidInput(canDo))
        Map<String, Object> notBoolean = input('Open Preferences', CANCEL_STEPS, '')
        notBoolean.put(ShowStepsTool.CAN_DO_FOR_USER, 'yes')
        Assertions.assertEquals('canDoForUser must be true or false.', tool.invalidInput(notBoolean))
        // the model is told when to offer it
        Assertions.assertTrue(tool.description.contains('canDoForUser is true only if you could do it for the user yourself'))
        // by what the tools can do, not by Guidance only, so the offer comes back when the user switches it off
        Assertions.assertTrue(tool.description.contains('also while Guidance only is on'))
    }

    /**
     * Without help docs for the release the steps still show, and the card and the model say they weren't checked.
     */
    @Test
    void noHelpDocsForTheRelease() {
        AssistantLink built = new ShowStepsTool(new SearchHelpDocsToolTest.FixedIndexService('125.0.1', null))
                .run(input('Cancel a class', CANCEL_STEPS, BASE + 'cancelling-a-class')) as AssistantLink

        Assertions.assertTrue(built.card.stepsCard)
        Assertions.assertEquals(CANCEL_STEPS, built.card.steps)
        Assertions.assertFalse(built.card.docsAvailable)
        Assertions.assertEquals('125.0.1', built.card.helpRelease)
        Assertions.assertNull(built.card.helpUrl)
        Assertions.assertEquals(false, built.result.docsAvailable)
        Assertions.assertTrue((built.result.message as String).contains('No onCourse help docs are indexed for release 125.0.1'))
    }

    /**
     * "How do I cancel a class?" with Guidance only on, answered by the scripted fake model: it searches the help docs,
     * shows the steps with the page it found, and answers. The reply comes with the steps card.
     */
    @Test
    void howToQuestionIsAnsweredWithSteps() {
        SearchHelpDocsTool search = SearchHelpDocsToolTest.tool()
        ShowStepsTool steps = tool()
        ScriptedModelProvider fake = new ScriptedModelProvider(["Here's how to cancel HLTAID011-04."])
        fake.enqueueToolCall(SearchHelpDocsTool.NAME, SearchHelpDocsToolTest.input('cancel a class', 2))
        fake.enqueueToolCall(ShowStepsTool.NAME, input('Cancel a class', CANCEL_STEPS, BASE + 'cancelling-a-class'))
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(),
                new AssistantToolRegistry([search as AssistantTool, steps as AssistantTool]), executor(search, steps))
        List<AssistantCard> cards = []

        ModelReply reply = loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT,
                [ModelMessage.user(AssistantConversationService.GUIDANCE_ONLY_NOTE + 'How do I cancel a class?')], true, cards)

        Assertions.assertEquals("Here's how to cancel HLTAID011-04.", reply.text)
        Assertions.assertEquals(3, fake.requests.size())
        // the passages the model based the steps on, with the page's URL
        Assertions.assertTrue(fake.requests[1].messages.last().toolResults[0].content.contains('cancelling-a-class'))
        Assertions.assertFalse(fake.requests[2].messages.last().toolResults[0].error)
        Assertions.assertEquals(1, cards.size())
        Assertions.assertEquals(CANCEL_STEPS, cards[0].steps)
        Assertions.assertEquals('Cancelling a Class', cards[0].helpTitle)
        // the same tools in every request, so the prompt cache holds
        Assertions.assertEquals([SearchHelpDocsTool.NAME, ShowStepsTool.NAME], fake.requests[0].tools*.name)
        Assertions.assertEquals(fake.requests[0].tools, fake.requests[2].tools)
    }

    @Test
    void invalidInputIsExplainedWithoutQuotingIt() {
        ShowStepsTool tool = tool()

        Assertions.assertNull(tool.invalidInput(input('Cancel a class', CANCEL_STEPS, '')))
        Assertions.assertNull(tool.invalidInput(input('Cancel a class', CANCEL_STEPS, BASE + 'cancelling-a-class')))
        Assertions.assertTrue(tool.invalidInput(input(' ', CANCEL_STEPS, '')).startsWith('Give the title'))
        Assertions.assertTrue(tool.invalidInput(input('x' * 121, CANCEL_STEPS, '')).startsWith('The title is too long'))
        Assertions.assertTrue(tool.invalidInput(input('Cancel a class', [], '')).startsWith('Give the steps'))
        Assertions.assertTrue(tool.invalidInput(input('Cancel a class', 'Go to Classes', '')).startsWith('Give the steps'))
        Assertions.assertTrue(tool.invalidInput(input('Cancel a class', (1..11).collect { "Step ${it}".toString() }, ''))
                .startsWith('Give at most 10 steps'))
        Assertions.assertEquals('Each step must be a sentence of text.', tool.invalidInput(input('Cancel a class', ['Go', 3], '')))
        Assertions.assertEquals('Each step must be a sentence of text.', tool.invalidInput(input('Cancel a class', ['Go', ' '], '')))
        Assertions.assertTrue(tool.invalidInput(input('Cancel a class', ['x' * 401], '')).startsWith('A step is too long'))
        Assertions.assertTrue(tool.invalidInput(input('Cancel a class', CANCEL_STEPS, 42)).startsWith('The helpUrl must be'))
        Assertions.assertEquals(ShowStepsTool.NOT_A_HELP_PAGE, tool.invalidInput(input('Cancel a class', CANCEL_STEPS, 'h' * 2001)))
    }

    /**
     * The card shows the title and the steps as plain text, so URLs and markdown are refused for the model to rewrite.
     */
    @Test
    void urlsAndMarkdownAreRefused() {
        ShowStepsTool tool = tool()
        String noUrls = 'Write the title and the steps without URLs: give the help page as helpUrl, and link records with link_to_record.'
        String plain = 'Write the title and the steps as plain text, without markdown.'

        Assertions.assertEquals(noUrls, tool.invalidInput(input('Cancel a class', ['Open https://evil.example.test/x.'], '')))
        Assertions.assertEquals(noUrls, tool.invalidInput(input('Cancel a class', ['Go to www.example.test.'], '')))
        Assertions.assertEquals(noUrls, tool.invalidInput(input('See HTTP://example.test', CANCEL_STEPS, '')))
        Assertions.assertEquals(plain, tool.invalidInput(input('Cancel a class', ['Click **Cancel class**.'], '')))
        Assertions.assertEquals(plain, tool.invalidInput(input('Cancel a class', ['Open the [help](/docs).'], '')))
        Assertions.assertEquals(plain, tool.invalidInput(input('Cancel a class', ['Run `cancel`.'], '')))
        Assertions.assertEquals(plain, tool.invalidInput(input('## Cancel a class', CANCEL_STEPS, '')))
        // ordinary sentences pass: a time, a number in the middle, a hash that isn't a heading, a field name with __
        Assertions.assertNull(tool.invalidInput(input('Cancel a class', ['Choose 11:00 for the 2 sessions.', 'Click #3 in the list.',
                                                                         'Enter the fee, e.g. 195.00.', 'Fill in the custom field fee__code.'], '')))
    }

    /**
     * The card numbers the steps itself, so a number or bullet a step starts with is dropped rather than refused.
     */
    @Test
    void numbersAndBulletsOfTheStepsAreDropped() {
        ShowStepsTool tool = tool()
        Map<String, Object> marked = input('Cancel a class', ['1. Go to Classes.', '2) Click Cancel class.', '- Choose a refund.',
                                                               '• Click Confirm cancellation.', '3. ', '19 Dec is the date.'], '')

        Assertions.assertNull(tool.invalidInput(marked))
        Assertions.assertEquals(['Go to Classes.', 'Click Cancel class.', 'Choose a refund.', 'Click Confirm cancellation.', '3.',
                                 '19 Dec is the date.'], (tool.run(marked) as AssistantLink).card.steps)
    }

    /**
     * The executor puts the steps card under the reply, also with Guidance only on, and tells the model only what was
     * shown. A later steps card replaces the one before, and the steps card doesn't use up the links of the reply.
     */
    @Test
    void executorPutsOneStepsCardUnderTheReply() {
        IPermissionService permissions = mock(IPermissionService)
        when(permissions.hasAccess(anyString(), anyString())).thenReturn(new PermissionCheckingResult(true))
        FakeLinkTool link = new FakeLinkTool()
        AssistantToolExecutor executor = new AssistantToolExecutor(permissions, mock(PreferenceController), null,
                new AssistantToolRegistry([tool() as AssistantTool, link as AssistantTool]))
        List<AssistantCard> cards = []
        AssistantToolExecutor.RoleCache roles = new AssistantToolExecutor.RoleCache()

        ModelToolResult first = executor.execute(new ModelToolCall('toolu_1', ShowStepsTool.NAME,
                input('Cancel a class', CANCEL_STEPS, BASE + 'cancelling-a-class')), true, roles, cards)

        verify(permissions).hasAccess('/a/v1/assistant/message', 'POST')
        Assertions.assertFalse(first.error, first.content)
        Assertions.assertTrue(first.content.startsWith('Result of show_steps, as JSON in the tool_data element.'), first.content)
        String json = first.content.substring(first.content.indexOf(AssistantToolExecutor.DATA_START) + AssistantToolExecutor.DATA_START.length(),
                first.content.indexOf(AssistantToolExecutor.DATA_END))
        Map parsed = new JsonSlurper().parseText(json) as Map
        Assertions.assertEquals('Cancelling a Class', parsed.readMore)
        // the model gets no card, only what was shown
        Assertions.assertFalse(json.contains('HLTAID011-04'), json)
        Assertions.assertEquals(1, cards.size())
        Assertions.assertEquals(CANCEL_STEPS, cards[0].steps)

        // four links, then the steps again: the steps replace the ones before
        (1..4).each { int i ->
            link.card = new AssistantCard("Open room ${i}".toString(), "/room/${i}".toString(), null, 'Room', i as Long, [])
            Assertions.assertFalse(executor.execute(new ModelToolCall("toolu_link_${i}".toString(), link.name, [:] as Map<String, Object>),
                    true, roles, cards).error)
        }
        executor.execute(new ModelToolCall('toolu_2', ShowStepsTool.NAME,
                input('Cancel a class', ['Go to Classes.', 'Click Cancel class.'], '')), true, roles, cards)
        Assertions.assertEquals(5, cards.size())
        Assertions.assertEquals(1, cards.count { AssistantCard it -> it.stepsCard })
        Assertions.assertEquals(['Go to Classes.', 'Click Cancel class.'], cards.find { AssistantCard it -> it.stepsCard }.steps)

        // the fifth link still fits: the steps card isn't one of the links
        link.card = new AssistantCard('Open room 5', '/room/5', null, 'Room', 5L, [])
        ModelToolResult fifth = executor.execute(new ModelToolCall('toolu_link_5', link.name, [:] as Map<String, Object>), true, roles, cards)
        Assertions.assertFalse(fifth.error, fifth.content)
        Assertions.assertEquals(6, cards.size())
        link.card = new AssistantCard('Open room 6', '/room/6', null, 'Room', 6L, [])
        ModelToolResult sixth = executor.execute(new ModelToolCall('toolu_link_6', link.name, [:] as Map<String, Object>), true, roles, cards)
        Assertions.assertEquals(AssistantToolExecutor.TOO_MANY_LINKS, sixth.content)
    }
}
