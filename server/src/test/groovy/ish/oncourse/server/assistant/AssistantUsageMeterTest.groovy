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
import ish.oncourse.server.assistant.model.ModelRequest
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.FakeTool
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import static ish.oncourse.server.assistant.model.ScriptedModelProvider.FAKE_CACHE_READ_TOKENS
import static ish.oncourse.server.assistant.model.ScriptedModelProvider.FAKE_CACHE_WRITE_TOKENS
import static ish.oncourse.server.assistant.model.ScriptedModelProvider.FAKE_INPUT_TOKENS
import static ish.oncourse.server.assistant.model.ScriptedModelProvider.FAKE_OUTPUT_TOKENS

/**
 * The usage of one message is the sum of all its model calls, the tool loop included, priced by the price table.
 */
@CompileStatic
class AssistantUsageMeterTest {

    private static final List<ModelMessage> QUESTION = [ModelMessage.user('How many rooms?')]

    private final AssistantToolRegistry registry = new AssistantToolRegistry([new FakeTool()] as List<AssistantTool>)
    private final AssistantToolExecutor executor = new AssistantToolExecutor(null, null, null, registry) {
        @Override
        ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                List<AssistantCard> cards, AssistantRequest request) {
            return new ModelToolResult(call.id, 'data', false)
        }
    }

    @Test
    void scriptedModelReportsFakeUsage() {
        ModelReply reply = new ScriptedModelProvider(['Hello']).reply(new ModelRequest('system', QUESTION))

        Assertions.assertEquals(ScriptedModelProvider.MODEL_ID, reply.modelId)
        Assertions.assertEquals(FAKE_INPUT_TOKENS, reply.inputTokens)
        Assertions.assertEquals(FAKE_OUTPUT_TOKENS, reply.outputTokens)
        Assertions.assertEquals(FAKE_CACHE_READ_TOKENS, reply.cacheReadTokens)
        Assertions.assertEquals(FAKE_CACHE_WRITE_TOKENS, reply.cacheWriteTokens)
    }

    @Test
    void usageIsSummedOverTheToolLoop() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['tool:fake_tool {"entity": "Room"}', 'tool:fake_tool {"entity": "Site"}', 'There are 4 rooms.'])
        AssistantUsageMeter meter = new AssistantUsageMeter(fake)

        ModelReply reply = new AssistantToolLoop(new AssistantConfig(), registry, executor).reply(meter, 'system', QUESTION, false)

        Assertions.assertEquals('There are 4 rooms.', reply.text)
        Assertions.assertTrue(meter.hasUsage())
        Assertions.assertEquals(3, meter.modelCalls)
        Assertions.assertEquals(2, meter.toolCalls)
        Assertions.assertEquals(3 * FAKE_INPUT_TOKENS, meter.inputTokens)
        Assertions.assertEquals(3 * FAKE_OUTPUT_TOKENS, meter.outputTokens)
        Assertions.assertEquals(3 * FAKE_CACHE_READ_TOKENS, meter.cacheReadTokens)
        Assertions.assertEquals(3 * FAKE_CACHE_WRITE_TOKENS, meter.cacheWriteTokens)
        Assertions.assertEquals(ScriptedModelProvider.MODEL_ID, meter.modelId)
    }

    @Test
    void callsBeforeAFailureAreCounted() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['tool:fake_tool {"entity": "Room"}', 'unused'])
        AssistantUsageMeter meter = new AssistantUsageMeter(fake)
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(), registry, executor) {
            @Override
            protected long nanoTime() {
                // the second call fails
                if (fake.requests.size() == 1) {
                    fake.failNext(new AssistantModelException('throttled'))
                }
                return super.nanoTime()
            }
        }

        Assertions.assertThrows(AssistantModelException, { loop.reply(meter, 'system', QUESTION, false) } as Executable)

        Assertions.assertEquals(1, meter.modelCalls)
        Assertions.assertEquals(1, meter.toolCalls)
        Assertions.assertEquals(FAKE_INPUT_TOKENS, meter.inputTokens)
    }

    @Test
    void noCallNoUsage() {
        AssistantUsageMeter meter = new AssistantUsageMeter(new ScriptedModelProvider([]))

        Assertions.assertFalse(meter.hasUsage())
        Assertions.assertNull(meter.modelId)
    }

    @Test
    void defaultPricesAreBedrockAuListPrices() {
        AssistantConfig config = new AssistantConfig()
        ModelPrice sonnet = config.priceOf('au.anthropic.claude-sonnet-5-5')

        // 2,000 input, 4,000 cache read, 600 output tokens: the warm call of the SST-272 cost estimate, $0.01144
        Assertions.assertEquals(new BigDecimal('0.011440'), sonnet.cost(2000, 600, 4000, 0))
        // plus a 4,000 token cache write
        Assertions.assertEquals(new BigDecimal('0.022440'), sonnet.cost(2000, 600, 4000, 4000))
        Assertions.assertNotNull(config.priceOf('AU.Anthropic.Claude-Haiku-5-5'))
        Assertions.assertNotNull(config.priceOf('au.anthropic.claude-opus-5-5'))
        Assertions.assertNull(config.priceOf('fake'))
        Assertions.assertNull(config.priceOf(null))
    }

    @Test
    void configuredPricesAreAddedToTheDefaults() {
        AssistantConfig config = new AssistantConfig()
        config.setPrices([
                'fake'                          : new ModelPrice('1', '10', '0.1', '1.25'),
                'au.anthropic.claude-sonnet-5-5': new ModelPrice('2', '10', '0.1', '2.5')
        ] as Map<String, ModelPrice>)

        Assertions.assertEquals(new BigDecimal('0.001000'), config.priceOf('fake').cost(1000, 0, 0, 0))
        Assertions.assertEquals(new BigDecimal('2'), config.priceOf('au.anthropic.claude-sonnet-5-5').input)
        Assertions.assertNotNull(config.priceOf('au.anthropic.claude-haiku-5-5'))
    }

}
