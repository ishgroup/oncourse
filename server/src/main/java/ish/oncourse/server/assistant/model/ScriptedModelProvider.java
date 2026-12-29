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

package ish.oncourse.server.assistant.model;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A fake AI model for tests and local development (assistant provider "fake"). It answers with the scripted replies
 * in turn, starting again after the last one, or echoes the user's message when there are none. It never calls
 * a real model.
 * <p>
 * A scripted reply {@code tool:<name> <JSON input>} calls that tool, e.g.
 * {@code tool:count_records {"entity": "CourseClass", "aql": "startDateTime is tomorrow"}}. Tests can also queue
 * whole replies, tool calls included, which come before the scripted ones; an empty one fails as a real model's does.
 * <p>
 * Scripted and echoed replies report a fixed fake usage of model {@link #MODEL_ID}, so that tests can check how usage
 * is recorded; queued replies report what they were created with.
 */
public class ScriptedModelProvider implements AssistantModelProvider {

    public static final String ECHO_PREFIX = "You said: ";
    public static final String TOOL_PREFIX = "tool:";

    public static final String MODEL_ID = "fake";
    public static final long FAKE_INPUT_TOKENS = 1200;
    public static final long FAKE_OUTPUT_TOKENS = 80;
    public static final long FAKE_CACHE_READ_TOKENS = 3000;
    public static final long FAKE_CACHE_WRITE_TOKENS = 500;

    private static final ObjectMapper JSON = new ObjectMapper();

    private final List<String> replies;
    private final AtomicInteger next = new AtomicInteger();
    private final AtomicInteger toolCallIds = new AtomicInteger();
    private final AtomicReference<Exception> failure = new AtomicReference<>();
    private final Queue<ModelReply> queued = new ConcurrentLinkedQueue<>();

    /**
     * Every request the model was asked, in order.
     */
    public final List<ModelRequest> requests = new CopyOnWriteArrayList<>();

    public ScriptedModelProvider(List<String> replies) {
        this.replies = replies == null ? new ArrayList<>() : new ArrayList<>(replies);
    }

    /**
     * Makes the next call throw the exception instead of replying.
     */
    public void failNext(AssistantModelException e) {
        failure.set(e);
    }

    /**
     * Makes the next call throw the unexpected exception instead of replying, like a provider with a bug.
     */
    public void failNext(RuntimeException e) {
        failure.set(e);
    }

    /**
     * Queues replies that come before the scripted ones, in order.
     */
    public void enqueue(ModelReply... replies) {
        Collections.addAll(queued, replies);
    }

    /**
     * Queues a reply that calls the tool with the input.
     */
    public void enqueueToolCall(String name, Map<String, Object> input) {
        enqueue(ModelReply.callingTools("", Collections.singletonList(toolCall(name, input))));
    }

    @Override
    public ModelReply reply(ModelRequest request) throws AssistantModelException {
        requests.add(request);
        Exception e = failure.getAndSet(null);
        if (e instanceof AssistantModelException) {
            throw (AssistantModelException) e;
        }
        if (e != null) {
            throw (RuntimeException) e;
        }
        ModelReply queuedReply = queued.poll();
        if (queuedReply != null) {
            request.checkNotEmpty(queuedReply);
            return queuedReply;
        }
        if (replies.isEmpty()) {
            return withFakeUsage(ECHO_PREFIX + request.getLastUserText(), ModelReply.STOP_END_TURN, Collections.emptyList());
        }
        String reply = replies.get(Math.floorMod(next.getAndIncrement(), replies.size()));
        return reply.startsWith(TOOL_PREFIX) ? scriptedToolCall(reply) : withFakeUsage(reply, ModelReply.STOP_END_TURN, Collections.emptyList());
    }

    private static ModelReply withFakeUsage(String text, String stopReason, List<ModelToolCall> toolCalls) {
        return new ModelReply(text, stopReason, MODEL_ID, FAKE_INPUT_TOKENS, FAKE_OUTPUT_TOKENS, FAKE_CACHE_READ_TOKENS,
                FAKE_CACHE_WRITE_TOKENS, toolCalls, null);
    }

    private ModelReply scriptedToolCall(String reply) throws AssistantModelException {
        String call = reply.substring(TOOL_PREFIX.length()).trim();
        int space = call.indexOf(' ');
        String name = space < 0 ? call : call.substring(0, space);
        Map<String, Object> input = Collections.emptyMap();
        if (space >= 0) {
            try {
                input = JSON.readValue(call.substring(space + 1), new TypeReference<Map<String, Object>>() { });
            } catch (IOException ex) {
                throw new AssistantModelException("scripted tool call has invalid JSON input: " + name, ex);
            }
        }
        return withFakeUsage("", ModelReply.STOP_TOOL_USE, Collections.singletonList(toolCall(name, input)));
    }

    private ModelToolCall toolCall(String name, Map<String, Object> input) {
        return new ModelToolCall("fake-tool-" + toolCallIds.incrementAndGet(), name, input);
    }
}
