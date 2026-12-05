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
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

@CompileStatic
class ScriptedModelProviderTest {

    @Test
    void repliesInTurnAndStartsAgain() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['one', 'two'])

        Assertions.assertEquals('one', fake.reply(request('a')).text)
        Assertions.assertEquals('two', fake.reply(request('b')).text)
        Assertions.assertEquals('one', fake.reply(request('c')).text)
    }

    @Test
    void echoesWithoutReplies() {
        Assertions.assertEquals('You said: hello', new ScriptedModelProvider([]).reply(request('hello')).text)
        Assertions.assertEquals('You said: hello', new ScriptedModelProvider(null).reply(request('hello')).text)
    }

    @Test
    void recordsRequests() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['ok'])
        ModelRequest first = request('a')
        ModelRequest second = request('b')

        fake.reply(first)
        fake.reply(second)

        Assertions.assertEquals([first, second], fake.requests)
    }

    @Test
    void failNextFailsOnce() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['ok'])
        AssistantModelException failure = new AssistantModelException('boom')
        fake.failNext(failure)

        AssistantModelException thrown = Assertions.assertThrows(AssistantModelException, { fake.reply(request('a')) } as Executable)

        Assertions.assertSame(failure, thrown)
        Assertions.assertEquals('ok', fake.reply(request('b')).text)
        Assertions.assertEquals(2, fake.requests.size())
    }

    @Test
    void failNextWithUnexpectedExceptionFailsOnce() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['ok'])
        IllegalStateException failure = new IllegalStateException('bug')
        fake.failNext(failure)

        IllegalStateException thrown = Assertions.assertThrows(IllegalStateException, { fake.reply(request('a')) } as Executable)

        Assertions.assertSame(failure, thrown)
        Assertions.assertEquals('ok', fake.reply(request('b')).text)
    }

    @Test
    void scriptedToolCall() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['tool:count_records {"entity": "CourseClass", "aql": "startDateTime next week"}', 'done'])

        ModelReply call = fake.reply(request('a'))

        Assertions.assertTrue(call.hasToolCalls())
        Assertions.assertEquals(ModelReply.STOP_TOOL_USE, call.stopReason)
        Assertions.assertEquals('count_records', call.toolCalls[0].name)
        Assertions.assertEquals([entity: 'CourseClass', aql: 'startDateTime next week'], call.toolCalls[0].input)
        Assertions.assertEquals('done', fake.reply(request('b')).text)
        // a new id for every call
        Assertions.assertNotEquals(call.toolCalls[0].id, fake.reply(request('c')).toolCalls[0].id)
    }

    @Test
    void invalidScriptedToolInputFails() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['tool:count_records {not json'])

        Assertions.assertThrows(AssistantModelException, { fake.reply(request('a')) } as Executable)
    }

    @Test
    void queuedRepliesComeFirst() {
        ScriptedModelProvider fake = new ScriptedModelProvider(['scripted'])
        fake.enqueue(new ModelReply('queued'))
        fake.enqueueToolCall('count_records', [entity: 'Room'] as Map<String, Object>)

        Assertions.assertEquals('queued', fake.reply(request('a')).text)
        Assertions.assertEquals([entity: 'Room'], fake.reply(request('b')).toolCalls[0].input)
        Assertions.assertEquals('scripted', fake.reply(request('c')).text)
    }

    @Test
    void echoIgnoresToolResults() {
        ModelRequest request = new ModelRequest('system', [ModelMessage.user('hello'),
                ModelMessage.assistantCallingTools(ModelReply.callingTools('', [new ModelToolCall('1', 't', [:])])),
                ModelMessage.toolResults([new ModelToolResult('1', 'data', false)])])

        Assertions.assertEquals('You said: hello', new ScriptedModelProvider([]).reply(request).text)
    }

    private static ModelRequest request(String text) {
        return new ModelRequest('system', [ModelMessage.user(text)])
    }
}
