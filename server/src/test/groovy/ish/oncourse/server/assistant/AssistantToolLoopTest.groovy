/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant

import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.model.AssistantModelException
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelTool
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantLinkTool
import ish.oncourse.server.assistant.tool.AssistantProposeTool
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolKind
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.CheckConflictsTool
import ish.oncourse.server.assistant.tool.CountRecordsTool
import ish.oncourse.server.assistant.tool.DraftMessageTool
import ish.oncourse.server.assistant.tool.FakeTool
import ish.oncourse.server.assistant.tool.FilterListTool
import ish.oncourse.server.assistant.tool.FindAvailableTutorsTool
import ish.oncourse.server.assistant.tool.FindFreeRoomsTool
import ish.oncourse.server.assistant.tool.LinkToRecordTool
import ish.oncourse.server.assistant.tool.PrefillScreenTool
import ish.oncourse.server.assistant.tool.OfferChoicesTool
import ish.oncourse.server.assistant.tool.PlanScheduleTool
import ish.oncourse.server.assistant.tool.PrefillDuplicateClassesTool
import ish.oncourse.server.assistant.tool.PrefillNewCourseTool
import ish.oncourse.server.assistant.tool.PrefillNewEmailTemplateTool
import ish.oncourse.server.assistant.tool.ProposeClassFeeTool
import ish.oncourse.server.assistant.tool.ProposeAutomationTool
import ish.oncourse.server.assistant.tool.ProposeSavedFilterTool
import ish.oncourse.server.assistant.tool.RefuseWithStepsTool
import ish.oncourse.server.assistant.tool.ReportFiguresTool
import ish.oncourse.server.assistant.tool.SearchHelpDocsTool
import ish.oncourse.server.assistant.tool.SearchAuditLogTool
import ish.oncourse.server.assistant.tool.ShowStepsTool
import ish.oncourse.server.assistant.tool.StudentLookupTool
import ish.oncourse.server.assistant.tool.CheckSideEffectsTool
import ish.oncourse.server.assistant.tool.SuggestTutorsTool
import ish.oncourse.server.assistant.tool.UnderEnrolledClassesTool
import ish.oncourse.server.assistant.tool.UndoLastChangeTool
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * The tool loop gives the model the results of the tools it calls until it answers, within a step limit and a timeout.
 */
@CompileStatic
class AssistantToolLoopTest {

    private static final List<ModelMessage> QUESTION = [ModelMessage.user('How many classes next week?')]

    private static final AssistantCard REVIEW = AssistantCard.forReview(new AssistantChangeSet('change-set-1',
            new AssistantRequest(1L, 's1', 'Raise the fee'), ProposeClassFeeTool.NAME, 'Change the fee', [], [], [], [], 0L))

    private final FakeTool read = new FakeTool(name: 'read_tool')
    private final FakeTool change = new FakeTool(name: 'change_tool', kind: AssistantToolKind.CHANGE, httpMethod: 'POST')
    private final FakeTool notInPilot = new FakeTool(name: 'later_tool', pilotAllowed: false)
    private final AssistantToolRegistry registry = new AssistantToolRegistry([read, change, notInPilot] as List<AssistantTool>)
    private final List<ModelToolCall> executed = []
    private final List<Boolean> guidanceFlags = []
    private final AssistantToolExecutor executor = new AssistantToolExecutor(null, null, null, registry) {
        @Override
        ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                    List<AssistantCard> cards, AssistantRequest request) {
            executed.add(call)
            guidanceFlags.add(guidanceOnly)
            return new ModelToolResult(call.id, "data of ${call.name}".toString(), false)
        }
    }

    private AssistantToolLoop loop(AssistantConfig config = new AssistantConfig()) {
        return new AssistantToolLoop(config, registry, executor)
    }

    @Test
    void answerWithoutToolsTakesOneCall() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['No tools needed'])

        ModelReply reply = loop().reply(fake, 'system', QUESTION, false)

        Assertions.assertEquals('No tools needed', reply.text)
        Assertions.assertEquals(1, fake.requests.size())
        Assertions.assertEquals(QUESTION, fake.requests[0].messages)
        Assertions.assertTrue(executed.isEmpty())
        // the model call gets the time left of the loop's timeout
        Duration timeout = fake.requests[0].timeout
        Assertions.assertTrue(timeout > Duration.ZERO && timeout <= Duration.ofSeconds(new AssistantConfig().toolLoopTimeoutSeconds), String.valueOf(timeout))
    }

    @Test
    void toolResultsGoBackToTheModel() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['There are 14 classes next week.'])
        ModelReply calling = ModelReply.callingTools('Let me check.', [
                new ModelToolCall('a', 'read_tool', [entity: 'CourseClass'] as Map<String, Object>),
                new ModelToolCall('b', 'read_tool', [entity: 'Session'] as Map<String, Object>)])
        fake.enqueue(calling)

        ModelReply reply = loop().reply(fake, 'system', QUESTION, false)

        // with what the model wrote next to the calls: the user sees everything it wrote
        Assertions.assertEquals('Let me check.\n\nThere are 14 classes next week.', reply.text)
        Assertions.assertEquals(['a', 'b'], executed*.id)
        Assertions.assertEquals(2, fake.requests.size())
        List<ModelMessage> messages = fake.requests[1].messages
        Assertions.assertEquals(QUESTION[0], messages[0])
        Assertions.assertEquals(ModelMessage.assistantCallingTools(calling), messages[1])
        // all results of one reply in one user turn
        Assertions.assertEquals(ModelMessage.toolResults([new ModelToolResult('a', 'data of read_tool', false),
                                                          new ModelToolResult('b', 'data of read_tool', false)]), messages[2])
        Assertions.assertEquals(3, messages.size())
        // the same system prompt and tools in every request
        Assertions.assertEquals(['system', 'system'], fake.requests*.systemPrompt)
        Assertions.assertEquals(fake.requests[0].tools, fake.requests[1].tools)
        // the history isn't changed
        Assertions.assertEquals(1, QUESTION.size())
    }

    /**
     * The model explains a result next to its next tool call and ends with a remark about that text: without it, the
     * user would read about dates that no one showed them.
     */
    @Test
    void textNextToToolCallsIsPartOfTheAnswer() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['tool:read_tool {"entity": "Room"}'])
        fake.enqueue(ModelReply.callingTools('', [new ModelToolCall('a', 'read_tool', [:])]),
                ModelReply.callingTools('Four Saturdays: 5, 12, 19 and 26 December.\n', [new ModelToolCall('b', 'read_tool', [:])]),
                new ModelReply('The dates I listed are right.', 'end_turn', 'model-1', 10, 20, 30, 40, [], null))

        ModelReply reply = loop().reply(fake, 'system', QUESTION, false)

        Assertions.assertEquals('Four Saturdays: 5, 12, 19 and 26 December.\n\nThe dates I listed are right.', reply.text)
        // the rest is the last model call's
        Assertions.assertEquals('end_turn', reply.stopReason)
        Assertions.assertEquals('model-1', reply.modelId)
        Assertions.assertEquals([10L, 20L, 30L, 40L], [reply.inputTokens, reply.outputTokens, reply.cacheReadTokens, reply.cacheWriteTokens])

        // a message that isn't answered says only that
        fake.enqueue(ModelReply.callingTools('A half of an answer.', [new ModelToolCall('c', 'read_tool', [:])]))
        Assertions.assertEquals(AssistantToolLoop.STEP_LIMIT_MSG,
                loop(new AssistantConfig(maxToolSteps: 2)).reply(fake, 'system', QUESTION, false).text)
    }

    /**
     * The model wrote the whole answer next to its last tool call and then ends its turn without text: that is the
     * answer, with its cards. Cut short or refused, it fails as an empty reply always did.
     */
    @Test
    void emptyLastReplyEndsAnAnswerAlreadyWritten() {
        AssistantCard link = new AssistantCard('Open a new class', '/class/new?courseId=1', 'new_class', 'Course', 1L, ['courseId'])
        AssistantToolExecutor linking = new AssistantToolExecutor(null, null, null, registry) {
            @Override
            ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                    List<AssistantCard> cards, AssistantRequest request) {
                cards.add(link)
                return new ModelToolResult(call.id, 'result', false)
            }
        }
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(), registry, linking)
        ScriptedModelProvider fake = new ScriptedModelProvider(['unused'])
        ModelReply wrote = ModelReply.callingTools('The link below opens the new class.', [new ModelToolCall('a', 'read_tool', [:])])
        ModelReply silent = ModelReply.callingTools(' ', [new ModelToolCall('b', 'read_tool', [:])])
        List<AssistantCard> cards = []
        List<String> toolsRun = []

        // also when a tool call without text comes between
        fake.enqueue(wrote, silent, empty('end_turn'))
        ModelReply reply = loop.reply(fake, 'system', QUESTION, false, cards, null, toolsRun)

        Assertions.assertEquals('The link below opens the new class.', reply.text)
        Assertions.assertEquals([link, link], cards)
        Assertions.assertEquals(['read_tool'], toolsRun)
        Assertions.assertEquals('end_turn', reply.stopReason)
        Assertions.assertEquals([10L, 0L], [reply.inputTokens, reply.outputTokens])

        [[wrote, empty('max_tokens')], [wrote, empty('refusal')], [silent, empty('max_tokens')], [empty('refusal')]].each { List<ModelReply> replies ->
            cards.clear()
            fake.enqueue(replies as ModelReply[])
            AssistantModelException thrown = Assertions.assertThrows(AssistantModelException, {
                // text of an earlier message isn't this one's answer
                loop.reply(fake, 'system', [QUESTION[0], ModelMessage.assistant('There are 3.'), ModelMessage.user('Add one')], false, cards)
            } as Executable)
            Assertions.assertEquals("empty reply, stop reason ${replies.last().stopReason}".toString(), thrown.message)
            Assertions.assertTrue(cards.empty)
        }
    }

    /**
     * Only suggestions, or nothing at all, after the tools: the model is asked once more in the turn of the results, and
     * its answer comes with the cards made before. The calls are counted, the tools aren't run again.
     */
    @Test
    void replyWithoutAnAnswerIsAskedForOnce() {
        [new ModelReply('<suggestions>Show it</suggestions>', 'end_turn', 10, 5, 0, 0), empty('end_turn')].each { ModelReply blank ->
            executed.clear()
            ScriptedModelProvider fake = new ScriptedModelProvider(['unused'])
            AssistantUsageMeter meter = new AssistantUsageMeter(fake)
            fake.enqueue(ModelReply.callingTools('', [new ModelToolCall('a', 'read_tool', [:])]), blank,
                    new ModelReply('Room 2 is booked, so it moved to Room 3.', 'end_turn', 20, 7, 0, 0))
            List<AssistantCard> cards = []
            List<String> toolsRun = []

            ModelReply reply = reviewing().reply(meter, 'system', QUESTION, false, cards, null, toolsRun)

            AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(reply.text)
            Assertions.assertEquals('Room 2 is booked, so it moved to Room 3.', parsed.text.trim())
            // the first suggestions, as the answer has none
            Assertions.assertEquals(blank.text ? ['Show it'] : [], parsed.suggestions)
            Assertions.assertEquals([REVIEW], cards)
            Assertions.assertEquals(['read_tool'], toolsRun)
            Assertions.assertEquals([], discarded)
            Assertions.assertEquals(3, meter.modelCalls)
            Assertions.assertEquals(30L, meter.inputTokens)
            Assertions.assertEquals(1, meter.toolCalls)
            // the note is in the turn of the results, and the blank reply isn't sent back
            List<ModelMessage> asked = fake.requests[2].messages
            Assertions.assertEquals([ModelMessage.Role.USER, ModelMessage.Role.ASSISTANT, ModelMessage.Role.USER], asked*.role)
            Assertions.assertEquals(fake.requests[1].messages.last().toolResults, asked.last().toolResults)
            Assertions.assertEquals(AssistantToolLoop.NO_ANSWER_NOTE, asked.last().text)
        }
    }

    @Test
    void modelAskedOnceMoreMayCallToolsAndSuggest() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['unused'])
        fake.enqueue(new ModelReply('<suggestions>Old</suggestions>', 'end_turn', 0, 0, 0, 0),
                ModelReply.callingTools('', [new ModelToolCall('a', 'read_tool', [:])]),
                new ModelReply('There are 14.\n\n<suggestions>New</suggestions>', 'end_turn', 0, 0, 0, 0))

        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(loop().reply(fake, 'system', QUESTION, false).text)

        Assertions.assertEquals('There are 14.', parsed.text.trim())
        Assertions.assertEquals(['New'], parsed.suggestions)
        // without results, the note goes after the user's message
        Assertions.assertEquals([QUESTION[0].text + '\n\n' + AssistantToolLoop.NO_ANSWER_NOTE], fake.requests[1].messages*.text)
        Assertions.assertEquals('How many classes next week?', QUESTION[0].text)
    }

    /**
     * Once only, within the step limit, and only when the model ended its turn.
     */
    @Test
    void replyWithoutAnAnswerFailsWhenItIsntAskedForAgain() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['unused'])
        ModelReply tool = ModelReply.callingTools('', [new ModelToolCall('a', 'read_tool', [:])])
        [[[tool, empty('end_turn'), empty('end_turn')], 6], [[tool, empty('max_tokens')], 6], [[tool, empty('refusal')], 6],
         // no step left to ask in
         [[tool, empty('end_turn')], 2]].each { List<Object> row ->
            List<ModelReply> replies = row[0] as List<ModelReply>
            List<AssistantCard> cards = []
            discarded.clear()
            fake.requests.clear()
            fake.enqueue(replies as ModelReply[])

            AssistantModelException thrown = Assertions.assertThrows(AssistantModelException, {
                reviewing(row[1] as int).reply(fake, 'system', QUESTION, false, cards, null)
            } as Executable)

            Assertions.assertEquals("empty reply, stop reason ${replies.last().stopReason}".toString(), thrown.message)
            Assertions.assertEquals(replies.size(), fake.requests.size())
            Assertions.assertTrue(cards.empty)
            Assertions.assertEquals([REVIEW], discarded)
        }

        // only suggestions: the caller refuses the reply, as it has nothing to show
        ModelReply cut = new ModelReply('<suggestions>Show it</suggestions>', 'max_tokens', 0, 0, 0, 0)
        fake.requests.clear()
        fake.enqueue(cut)
        Assertions.assertSame(cut, loop().reply(fake, 'system', QUESTION, false))
        Assertions.assertEquals(1, fake.requests.size())
    }

    private final List<AssistantCard> discarded = []

    /**
     * A loop whose tools show a review card and record the cards discarded
     */
    private AssistantToolLoop reviewing(int maxSteps = new AssistantConfig().maxToolSteps) {
        AssistantToolExecutor proposing = new AssistantToolExecutor(null, null, null, registry) {
            @Override
            ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                    List<AssistantCard> cards, AssistantRequest request) {
                cards.add(REVIEW)
                return new ModelToolResult(call.id, 'proposed', false)
            }

            @Override
            void discardProposals(List<AssistantCard> cards) {
                discarded.addAll(cards)
            }
        }
        return new AssistantToolLoop(new AssistantConfig(maxToolSteps: maxSteps), registry, proposing)
    }

    private static ModelReply empty(String stopReason) {
        return new ModelReply('', stopReason, 10, 0, 0, 0)
    }

    /**
     * The tools that ran, each once: a call that failed or was refused looked nothing up. None when the model didn't
     * answer.
     */
    @Test
    void toolsThatRanAreRecordedWithoutFailedOrRefusedCalls() {
        AssistantToolExecutor refusing = new AssistantToolExecutor(null, null, null, registry) {
            @Override
            ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                    List<AssistantCard> cards, AssistantRequest request) {
                return new ModelToolResult(call.id, 'result', call.name == 'change_tool')
            }
        }
        ScriptedModelProvider fake = new ScriptedModelProvider(['tool:read_tool {}'])
        fake.enqueue(ModelReply.callingTools('', [new ModelToolCall('a', 'read_tool', [entity: 'Room'] as Map<String, Object>),
                                                  new ModelToolCall('b', 'change_tool', [:]),
                                                  new ModelToolCall('c', 'read_tool', [:])]),
                new ModelReply('Done'))
        List<String> toolsRun = []

        new AssistantToolLoop(new AssistantConfig(), registry, refusing)
                .reply(fake, 'system', QUESTION, false, [], null, toolsRun)
        Assertions.assertEquals(['read_tool'], toolsRun)

        toolsRun.clear()
        new AssistantToolLoop(new AssistantConfig(maxToolSteps: 2), registry, refusing)
                .reply(fake, 'system', QUESTION, false, [], null, toolsRun)
        Assertions.assertEquals([], toolsRun)
    }

    @Test
    void onlyPilotToolsAreOffered() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['ok'])

        loop().reply(fake, 'system', QUESTION, false)

        Assertions.assertEquals(['read_tool', 'change_tool'], fake.requests[0].tools*.name)
        Assertions.assertEquals(['entity'], fake.requests[0].tools[0].required)
    }

    /**
     * Guidance only doesn't change the tools, so toggling it doesn't miss the prompt cache: the executor refuses the
     * tools that change records.
     */
    @Test
    void guidanceOnlyOffersTheSameTools() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['ok'])
        fake.enqueueToolCall('change_tool', [entity: 'Room'] as Map<String, Object>)

        loop().reply(fake, 'system', QUESTION, true)
        loop().reply(fake, 'system', QUESTION, false)

        Assertions.assertEquals(['read_tool', 'change_tool'], fake.requests[0].tools*.name)
        Assertions.assertEquals(fake.requests[0].tools, fake.requests[2].tools)
        // the call goes to the executor with Guidance only on, which refuses it
        Assertions.assertEquals(['change_tool'], executed*.name)
        Assertions.assertEquals([true], guidanceFlags)
    }

    /**
     * Propose tools are offered only while the server allows data changes, and never with Guidance only on: the
     * executor refuses them then too.
     */
    @Test
    void proposeToolsAreOfferedOnlyWithDataChangesAndWithoutGuidanceOnly() {
        AssistantConfig config = new AssistantConfig()
        ProposeClassFeeTool propose = new ProposeClassFeeTool(null, null, config)
        AssistantToolRegistry withPropose = new AssistantToolRegistry([read, propose] as List<AssistantTool>)
        AssistantToolLoop proposing = new AssistantToolLoop(config, withPropose, executor)
        ScriptedModelProvider fake = new ScriptedModelProvider(['ok'])

        // off by default: the pilot stays read-only
        proposing.reply(fake, 'system', QUESTION, false)
        config.dataChanges = true
        proposing.reply(fake, 'system', QUESTION, false)
        proposing.reply(fake, 'system', QUESTION, true)

        Assertions.assertEquals(['read_tool'], fake.requests[0].tools*.name)
        Assertions.assertEquals(['read_tool', ProposeClassFeeTool.NAME], fake.requests[1].tools*.name)
        Assertions.assertEquals(['read_tool'], fake.requests[2].tools*.name)
        // the system prompt tells about proposing exactly when a propose tool is offered
        Assertions.assertTrue(proposing.offersProposals(false))
        Assertions.assertFalse(proposing.offersProposals(true))
        config.dataChanges = false
        Assertions.assertFalse(proposing.offersProposals(false))
    }

    @Test
    void proposalsOfARepliesThatNeverComeAreDiscarded() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['tool:read_tool {"entity": "Room"}'])
        List<List<AssistantCard>> discarded = []
        AssistantToolExecutor discarding = new AssistantToolExecutor(null, null, null, registry) {
            @Override
            ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                    List<AssistantCard> cards, AssistantRequest request) {
                cards.add(REVIEW)
                return new ModelToolResult(call.id, 'proposed', false)
            }

            @Override
            void discardProposals(List<AssistantCard> cards) {
                discarded.add(new ArrayList<AssistantCard>(cards))
            }
        }
        List<AssistantCard> cards = []

        ModelReply reply = new AssistantToolLoop(new AssistantConfig(maxToolSteps: 2), registry, discarding)
                .reply(fake, 'system', QUESTION, false, cards, null)

        Assertions.assertEquals(AssistantToolLoop.STEP_LIMIT_MSG, reply.text)
        Assertions.assertTrue(cards.empty)
        Assertions.assertEquals([[REVIEW]], discarded)
    }

    @Test
    void theMessageGoesToTheExecutor() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['ok'])
        fake.enqueueToolCall('read_tool', [entity: 'Room'] as Map<String, Object>)
        AssistantRequest request = new AssistantRequest(1L, 'session-1', 'How many rooms?')
        List<AssistantRequest> requests = []
        AssistantToolExecutor recording = new AssistantToolExecutor(null, null, null, registry) {
            @Override
            ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                    List<AssistantCard> cards, AssistantRequest sent) {
                requests.add(sent)
                return new ModelToolResult(call.id, 'data', false)
            }
        }

        new AssistantToolLoop(new AssistantConfig(), registry, recording).reply(fake, 'system', QUESTION, false, [], request)

        Assertions.assertEquals([request], requests)
    }

    @Test
    void stepLimitStopsTheLoop() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['tool:read_tool {"entity": "Room"}'])

        ModelReply reply = loop(new AssistantConfig(maxToolSteps: 3)).reply(fake, 'system', QUESTION, false)

        Assertions.assertEquals(AssistantToolLoop.STEP_LIMIT_MSG, reply.text)
        Assertions.assertEquals(3, fake.requests.size())
        Assertions.assertEquals(2, executed.size())
    }

    @Test
    void timeoutStopsTheLoop() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['tool:read_tool {"entity": "Room"}'])
        long[] now = [0L] as long[]
        AssistantToolLoop slow = new AssistantToolLoop(new AssistantConfig(toolLoopTimeoutSeconds: 10), registry, executor) {
            @Override
            protected long nanoTime() {
                // every check takes 3 seconds
                now[0] += TimeUnit.SECONDS.toNanos(3)
                return now[0]
            }
        }

        ModelReply reply = slow.reply(fake, 'system', QUESTION, false)

        Assertions.assertEquals(AssistantToolLoop.TIMEOUT_MSG, reply.text)
        Assertions.assertTrue(fake.requests.size() < new AssistantConfig().maxToolSteps)
        Assertions.assertFalse(executed.isEmpty())
    }

    @Test
    void modelFailureIsThrown() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['ok'])
        AssistantModelException failure = new AssistantModelException('boom')
        fake.failNext(failure)

        AssistantModelException thrown = Assertions.assertThrows(AssistantModelException, {
            loop().reply(fake, 'system', QUESTION, false)
        } as Executable)
        Assertions.assertSame(failure, thrown)
    }

    @Test
    void defaultsAreSet() {
        AssistantConfig config = new AssistantConfig()

        Assertions.assertEquals(6, config.maxToolSteps)
        Assertions.assertEquals(90L, config.toolLoopTimeoutSeconds)
    }

    /**
     * Bedrock compiles the strict tools of a request into one grammar and refuses a request whose grammar is too large:
     * with every tool strict and data changes on, every message failed (SST-264, F13). Only the tools offered with data
     * changes off are strict, the set Bedrock compiled; the propose tools check their input themselves. Making another
     * tool strict may go over the limit again: run one message with data changes on against Bedrock first. A tool added
     * since, plan_schedule, isn't strict, so the grammar is the same.
     */
    @Test
    void onlyTheToolsOfferedWithDataChangesOffAreStrict() {
        AssistantConfig config = new AssistantConfig(dataChanges: true)
        AssistantToolRegistry production = new AssistantToolRegistry(new CountRecordsTool(null, null),
                new LinkToRecordTool(null), new PrefillScreenTool(null), new SearchHelpDocsTool(null),
                new FindFreeRoomsTool(null, null, null), new FindAvailableTutorsTool(null, null, null),
                new SearchAuditLogTool(null, null, null), new ReportFiguresTool(null, null, null), new ShowStepsTool(null),
                new FilterListTool(null, null, null), new CheckConflictsTool(null, null, null, null),
                new StudentLookupTool(null, null), new RefuseWithStepsTool(new ShowStepsTool(null)), new DraftMessageTool(null),
                new PlanScheduleTool(null, null, null, null),
                new ProposeClassFeeTool(null, null, config), new ProposeSavedFilterTool(null, null, null, null, config),
                new ProposeAutomationTool(null, null, null, null, config),
                new PrefillNewCourseTool(null), new PrefillNewEmailTemplateTool(null),
                new PrefillDuplicateClassesTool(null, null, null), new OfferChoicesTool(null, null, null),
                new UndoLastChangeTool(config), new CheckSideEffectsTool(null, null),
                new UnderEnrolledClassesTool(null, null, null), new SuggestTutorsTool(null, null, null, null))

        List<ModelTool> offered = production.definitions(false, true)

        Assertions.assertEquals(26, offered.size())
        Assertions.assertEquals([CountRecordsTool.NAME, LinkToRecordTool.NAME, PrefillScreenTool.NAME, SearchHelpDocsTool.NAME,
                                 FindFreeRoomsTool.NAME, FindAvailableTutorsTool.NAME, SearchAuditLogTool.NAME,
                                 ReportFiguresTool.NAME, ShowStepsTool.NAME, FilterListTool.NAME, CheckConflictsTool.NAME,
                                 StudentLookupTool.NAME, RefuseWithStepsTool.NAME, DraftMessageTool.NAME],
                offered.findAll { ModelTool it -> it.strict }*.name)
        // the tools added since that aren't propose tools, the prefill tools, offer_choices, plan_schedule,
        // check_side_effects, list_under_enrolled_classes and suggest_tutors, aren't strict either: they check their
        // input themselves, so they add nothing to the grammar. undo_last_change is a propose tool
        Assertions.assertEquals([PrefillNewCourseTool.NAME, PrefillNewEmailTemplateTool.NAME, PrefillDuplicateClassesTool.NAME,
                                 OfferChoicesTool.NAME, PlanScheduleTool.NAME, ProposeClassFeeTool.NAME,
                                 ProposeSavedFilterTool.NAME, ProposeAutomationTool.NAME, UndoLastChangeTool.NAME,
                                 CheckSideEffectsTool.NAME, UnderEnrolledClassesTool.NAME, SuggestTutorsTool.NAME],
                offered.findAll { ModelTool it -> !it.strict }*.name)
        // the schema stays as it was: every property required, no others
        offered.each { ModelTool it -> Assertions.assertEquals(it.properties.keySet().toList(), it.required, it.name) }
        // with data changes off, the tools offered strict are the same 14 as before the tools added since
        config.dataChanges = false
        List<ModelTool> offeredOff = production.definitions(false, true)
        Assertions.assertEquals(22, offeredOff.size())
        Assertions.assertEquals(14, offeredOff.count { ModelTool it -> it.strict })
        Assertions.assertEquals([PrefillNewCourseTool.NAME, PrefillNewEmailTemplateTool.NAME,
                                 PrefillDuplicateClassesTool.NAME, OfferChoicesTool.NAME, PlanScheduleTool.NAME,
                                 CheckSideEffectsTool.NAME, UnderEnrolledClassesTool.NAME, SuggestTutorsTool.NAME],
                offeredOff.findAll { ModelTool it -> !it.strict }*.name)
    }

    @Test
    void productionToolsChangeNoRecords() {
        AssistantConfig config = new AssistantConfig()
        AssistantToolRegistry production = new AssistantToolRegistry(new CountRecordsTool(null, null),
                new LinkToRecordTool(null), new PrefillScreenTool(null), new SearchHelpDocsTool(null),
                new FindFreeRoomsTool(null, null, null), new FindAvailableTutorsTool(null, null, null),
                new SearchAuditLogTool(null, null, null), new ReportFiguresTool(null, null, null), new ShowStepsTool(null),
                new FilterListTool(null, null, null), new CheckConflictsTool(null, null, null, null),
                new StudentLookupTool(null, null), new RefuseWithStepsTool(new ShowStepsTool(null)), new DraftMessageTool(null),
                new PlanScheduleTool(null, null, null, null),
                new ProposeClassFeeTool(null, null, config), new ProposeSavedFilterTool(null, null, null, null, config),
                new ProposeAutomationTool(null, null, null, null, config),
                new PrefillNewCourseTool(null), new PrefillNewEmailTemplateTool(null),
                new PrefillDuplicateClassesTool(null, null, null), new OfferChoicesTool(null, null, null),
                new UndoLastChangeTool(config), new CheckSideEffectsTool(null, null),
                new UnderEnrolledClassesTool(null, null, null), new SuggestTutorsTool(null, null, null, null))

        Assertions.assertEquals([CountRecordsTool.NAME, LinkToRecordTool.NAME, PrefillScreenTool.NAME,
                                 PrefillNewCourseTool.NAME, PrefillNewEmailTemplateTool.NAME,
                                 PrefillDuplicateClassesTool.NAME, SearchHelpDocsTool.NAME,
                                 FindFreeRoomsTool.NAME, FindAvailableTutorsTool.NAME, SearchAuditLogTool.NAME,
                                 ReportFiguresTool.NAME, ShowStepsTool.NAME, FilterListTool.NAME, CheckConflictsTool.NAME,
                                 StudentLookupTool.NAME, OfferChoicesTool.NAME, RefuseWithStepsTool.NAME, DraftMessageTool.NAME,
                                 PlanScheduleTool.NAME,
                                 ProposeClassFeeTool.NAME, ProposeSavedFilterTool.NAME, ProposeAutomationTool.NAME,
                                 UndoLastChangeTool.NAME, CheckSideEffectsTool.NAME, UnderEnrolledClassesTool.NAME, SuggestTutorsTool.NAME],
                production.tools*.name)
        // Confirm is never a tool: only the user confirms a change, through the REST API
        Assertions.assertFalse(production.tools.any { AssistantTool it -> it.name.contains('confirm') || it.name.contains('apply') })

        // the propose tools change no records until the user confirms: they only build change sets, never run,
        // and are offered only while the server allows data changes, off by default
        List<AssistantTool> proposing = production.tools.findAll { AssistantTool it -> it.kind == AssistantToolKind.PROPOSE && it.name != UndoLastChangeTool.NAME }
        Assertions.assertEquals([ProposeClassFeeTool.NAME, ProposeSavedFilterTool.NAME, ProposeAutomationTool.NAME], proposing*.name)
        proposing.each { AssistantTool tool ->
            Assertions.assertTrue(tool instanceof AssistantProposeTool, tool.name)
            Assertions.assertFalse(tool.kind.allowedInGuidanceOnly, tool.name)
            Assertions.assertFalse(tool.pilotAllowed, tool.name)
            // checked on the operation that views the records; a new automation on the one that creates it, so only users
            // who may create automations are offered the proposal
            Assertions.assertEquals(tool.name == ProposeAutomationTool.NAME ? 'POST' : 'GET', tool.httpMethod, tool.name)
            Assertions.assertThrows(UnsupportedOperationException, { tool.run([:]) } as Executable)
        }
        Assertions.assertFalse(production.definitions(true)*.name.contains(ProposeClassFeeTool.NAME))
        // "Undo that" only shows the card again, for the user to click its Undo: it undoes nothing, and is offered only
        // while the server allows data changes and Guidance only is off, as the propose tools
        AssistantTool undoLastChange = production.find(UndoLastChangeTool.NAME)
        Assertions.assertEquals(AssistantToolKind.PROPOSE, undoLastChange.kind)
        Assertions.assertFalse(undoLastChange instanceof AssistantProposeTool)
        Assertions.assertFalse(undoLastChange.pilotAllowed)
        Assertions.assertTrue(undoLastChange.inputProperties.isEmpty())
        Assertions.assertEquals('/v1/assistant/message', undoLastChange.apiPath)
        Assertions.assertThrows(UnsupportedOperationException, { undoLastChange.run([:]) } as Executable)

        // the other tools read records or give guidance
        production.tools.findAll { AssistantTool it -> it.kind != AssistantToolKind.PROPOSE }.each { AssistantTool tool ->
            Assertions.assertTrue(tool.kind in [AssistantToolKind.READ, AssistantToolKind.LINK, AssistantToolKind.GUIDANCE], tool.name)
            Assertions.assertTrue(tool.kind.allowedInGuidanceOnly, tool.name)
            Assertions.assertTrue(tool.pilotAllowed, tool.name)
            // tutors' names and students' enrolments are personal data: they are offered, and the executor gives them,
            // only when the college allows student data
            Assertions.assertEquals(tool.name in [FindAvailableTutorsTool.NAME, StudentLookupTool.NAME, SuggestTutorsTool.NAME], tool.returnsStudentData, tool.name)
            // links are checked by the operations they open, a link tool is never a plain tool
            Assertions.assertEquals(tool.kind == AssistantToolKind.LINK, tool instanceof AssistantLinkTool, tool.name)
        }
        Assertions.assertEquals(AssistantToolKind.READ, production.find(CountRecordsTool.NAME).kind)
        Assertions.assertEquals('GET', production.find(CountRecordsTool.NAME).httpMethod)
        // the help docs aren't records: the tool uses the permission of messaging the assistant
        Assertions.assertEquals(AssistantToolKind.GUIDANCE, production.find(SearchHelpDocsTool.NAME).kind)
        Assertions.assertEquals('/v1/assistant/message', production.find(SearchHelpDocsTool.NAME).apiPath)
        // refusals and message drafts change nothing and send nothing: they use the permission of messaging the assistant
        [RefuseWithStepsTool.NAME, DraftMessageTool.NAME].each { String name ->
            Assertions.assertEquals(AssistantToolKind.GUIDANCE, production.find(name).kind, name)
            Assertions.assertEquals('/v1/assistant/message', production.find(name).apiPath, name)
        }
        CountRecordsTool countRecords = production.find(CountRecordsTool.NAME) as CountRecordsTool
        // a count holds no personal data
        Assertions.assertFalse(countRecords.returnsStudentData)
        Assertions.assertEquals('GET', countRecords.httpMethod)
        Assertions.assertEquals('/v1/list/count', countRecords.apiPath)
        Assertions.assertEquals([entity: 'CourseClass'], countRecords.apiQuery([entity: ' CourseClass ', aql: 'x'] as Map<String, Object>))
        // the conflict check reads classes: the Class view permission
        Assertions.assertEquals(AssistantToolKind.READ, production.find(CheckConflictsTool.NAME).kind)
        Assertions.assertEquals([entity: 'CourseClass'], production.find(CheckConflictsTool.NAME).apiQuery([period: 'december', site: ''] as Map<String, Object>))
        // a student lookup needs the Contact view permission, and viewing enrolments
        StudentLookupTool studentLookup = production.find(StudentLookupTool.NAME) as StudentLookupTool
        Assertions.assertEquals(AssistantToolKind.READ, studentLookup.kind)
        Assertions.assertEquals('GET', studentLookup.httpMethod)
        Assertions.assertEquals([entity: 'Contact'], studentLookup.apiQuery([name: 'Jane', contactId: ''] as Map<String, Object>))
        Assertions.assertEquals(['Contact', 'Enrolment'], studentLookup.viewedEntities([name: 'Jane', contactId: ''] as Map<String, Object>))

        // without student data, the tools that return it aren't offered at all (nor the propose tools while data
        // changes are off)
        List<AssistantTool> pilot = production.tools.findAll { AssistantTool it -> it.pilotAllowed }
        Assertions.assertEquals(pilot.findAll { AssistantTool it -> !it.returnsStudentData }*.name,
                production.definitions(false)*.name)
        Assertions.assertEquals(pilot*.name, production.definitions(true)*.name)
        // Guidance only and student data compose: with both, the propose tools stay out and the others are offered
        config.dataChanges = true
        Assertions.assertTrue(production.definitions(false, true)*.name.containsAll([ProposeClassFeeTool.NAME, ProposeSavedFilterTool.NAME, ProposeAutomationTool.NAME]))
        Assertions.assertEquals(pilot*.name, production.definitions(true, true)*.name)
        Assertions.assertFalse(production.definitions(true, false)*.name.contains(StudentLookupTool.NAME))

        // a filter card is read-only: it uses the permission of viewing the entity's records and saves nothing
        FilterListTool filterList = production.find(FilterListTool.NAME) as FilterListTool
        Assertions.assertEquals(AssistantToolKind.READ, filterList.kind)
        Assertions.assertFalse(filterList.returnsStudentData)
        Assertions.assertEquals('GET', filterList.httpMethod)
        Assertions.assertEquals('/v1/list/count', filterList.apiPath)
        Assertions.assertEquals([entity: 'CourseClass'], filterList.apiQuery([entity: ' courseclass ', aql: 'x', explanation: 'y'] as Map<String, Object>))
    }

    @Test
    void toolNamesAreUnique() {
        Assertions.assertThrows(IllegalArgumentException, {
            new AssistantToolRegistry([new FakeTool(), new FakeTool()] as List<AssistantTool>)
        } as Executable)
    }
}
