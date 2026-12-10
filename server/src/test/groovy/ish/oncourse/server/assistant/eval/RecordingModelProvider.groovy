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

package ish.oncourse.server.assistant.eval

import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.model.AssistantModelException
import ish.oncourse.server.assistant.model.AssistantModelProvider
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelRequest
import ish.oncourse.server.assistant.model.ModelToolCall

import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.LongSupplier

/**
 * Puts itself between the assistant and its model to record each model call of a case: how long it took, its token
 * usage and the tools the model called. The whole reply's time is measured by {@link EvalRunner}.
 */
@CompileStatic
class RecordingModelProvider implements AssistantModelProvider {

    static class ModelCall {
        long millis
        String modelId
        String stopReason
        long inputTokens
        long outputTokens
        long cacheReadTokens
        long cacheWriteTokens
        List<ModelToolCall> toolCalls = []
        String failure
    }

    private final AssistantModelProvider model
    private final LongSupplier nanoTime
    final List<ModelCall> calls = new CopyOnWriteArrayList<ModelCall>()

    RecordingModelProvider(AssistantModelProvider model, LongSupplier nanoTime = { System.nanoTime() } as LongSupplier) {
        this.model = model
        this.nanoTime = nanoTime
    }

    /**
     * Forgets the calls recorded so far, before the next case.
     */
    void reset() {
        calls.clear()
    }

    @Override
    ModelReply reply(ModelRequest request) throws AssistantModelException {
        long start = nanoTime.asLong
        try {
            ModelReply reply = model.reply(request)
            calls.add(new ModelCall(millis: elapsedMillis(start), modelId: reply.modelId, stopReason: reply.stopReason,
                    inputTokens: reply.inputTokens, outputTokens: reply.outputTokens, cacheReadTokens: reply.cacheReadTokens,
                    cacheWriteTokens: reply.cacheWriteTokens, toolCalls: new ArrayList<ModelToolCall>(reply.toolCalls)))
            return reply
        } catch (Exception e) {
            calls.add(new ModelCall(millis: elapsedMillis(start), failure: e.toString()))
            throw e
        }
    }

    private long elapsedMillis(long start) {
        return Math.round((nanoTime.asLong - start) / 1_000_000d)
    }
}
