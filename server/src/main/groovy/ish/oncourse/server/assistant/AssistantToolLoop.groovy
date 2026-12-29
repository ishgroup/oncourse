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

import com.google.inject.Inject
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.model.AssistantModelException
import ish.oncourse.server.assistant.model.AssistantModelProvider
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelRequest
import ish.oncourse.server.assistant.model.ModelTool
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Answers one message of the user: asks the AI model, runs the tools it calls as the current user and gives it
 * the results, until it answers. Every request has the same system prompt and tools, so the model reads them from
 * the prompt cache and nothing a tool returns can change them. The loop has a step limit and a timeout: when the
 * model hasn't answered within them, the reply says so. Each model call gets only the time left; a model call that
 * runs out of it fails like any model failure. Link tools add cards for the client, which come with the answer.
 * <p>
 * The answer is all the text the model wrote for the message, also next to its tool calls: the model goes on from that
 * text, e.g. "the dates above are right", so without it the user would read only the end of the answer. A last reply
 * without text ends such an answer. When the model ends its turn with nothing the user would see, e.g. only the
 * suggestions, it is asked once more, within the same limits: the cards may be ready, but they aren't an answer.
 */
@Singleton
@CompileStatic
class AssistantToolLoop {

    private static final Logger logger = LogManager.logger

    static final String STEP_LIMIT_MSG = "I couldn't finish answering within the steps I can take for one message. " +
            'Please ask a simpler or narrower question.'
    static final String TIMEOUT_MSG = "I couldn't finish answering in time. Please try again, or ask a simpler or narrower question."

    /**
     * Asks for the answer the model didn't write. It is only in the requests of this message, never in the conversation
     */
    static final String NO_ANSWER_NOTE = "[I can't see an answer yet. Write it now, above the suggestions line, without " +
            'mentioning this note. If cards show the result, say in a sentence or two what they show.]'

    private final AssistantToolRegistry registry
    private final AssistantToolExecutor executor
    private final int maxSteps
    private final long timeoutNanos

    @Inject
    AssistantToolLoop(AssistantConfig config, AssistantToolRegistry registry, AssistantToolExecutor executor) {
        this.registry = registry
        this.executor = executor
        this.maxSteps = Math.max(1, config.maxToolSteps)
        this.timeoutNanos = TimeUnit.SECONDS.toNanos(config.toolLoopTimeoutSeconds)
    }

    /**
     * Asks the model and runs the tools it calls, until it answers.
     *
     * @param history the conversation so far, ending with the user's message
     * @param guidanceOnly true if only tools that don't change records may be used
     * @return the model's answer, or a reply that says the step limit or the timeout was reached
     * @throws AssistantModelException if the model fails
     */
    ModelReply reply(AssistantModelProvider model, String systemPrompt, List<ModelMessage> history, boolean guidanceOnly)
            throws AssistantModelException {
        return reply(model, systemPrompt, history, guidanceOnly, new ArrayList<AssistantCard>())
    }

    /**
     * Asks the model and runs the tools it calls, until it answers.
     *
     * @param history the conversation so far, ending with the user's message
     * @param guidanceOnly true if only tools that don't change records may be used
     * @param cards gets the cards the link tools made, once the model has answered; none when the step limit or the
     * timeout is reached, as the reply then doesn't mention them
     * @return the model's answer, or a reply that says the step limit or the timeout was reached
     * @throws AssistantModelException if the model fails
     */
    ModelReply reply(AssistantModelProvider model, String systemPrompt, List<ModelMessage> history, boolean guidanceOnly,
                     List<AssistantCard> cards) throws AssistantModelException {
        return reply(model, systemPrompt, history, guidanceOnly, cards, null)
    }

    /**
     * Asks the model and runs the tools it calls, until it answers.
     *
     * @param history the conversation so far, ending with the user's message
     * @param guidanceOnly true if only tools that don't change records may be used
     * @param cards gets the cards the tools made, once the model has answered; none when the step limit or the
     * timeout is reached, as the reply then doesn't mention them
     * @param request the user's message, which the change sets proposed for it belong to; null proposes nothing
     * @return the model's answer, or a reply that says the step limit or the timeout was reached
     * @throws AssistantModelException if the model fails
     */
    ModelReply reply(AssistantModelProvider model, String systemPrompt, List<ModelMessage> history, boolean guidanceOnly,
                     List<AssistantCard> cards, AssistantRequest request) throws AssistantModelException {
        return reply(model, systemPrompt, history, guidanceOnly, cards, request, new ArrayList<String>())
    }

    /**
     * Asks the model and runs the tools it calls, until it answers.
     *
     * @param history the conversation so far, ending with the user's message
     * @param guidanceOnly true if only tools that don't change records may be used
     * @param cards gets the cards the tools made, once the model has answered; none when the step limit or the
     * timeout is reached, as the reply then doesn't mention them
     * @param request the user's message, which the change sets proposed for it belong to; null proposes nothing
     * @param toolsRun gets the names of the tools that ran, each once, in order, once the model has answered; not of
     * calls that failed or were refused
     * @return the model's answer, or a reply that says the step limit or the timeout was reached
     * @throws AssistantModelException if the model fails
     */
    ModelReply reply(AssistantModelProvider model, String systemPrompt, List<ModelMessage> history, boolean guidanceOnly,
                     List<AssistantCard> cards, AssistantRequest request, List<String> toolsRun) throws AssistantModelException {
        long deadline = nanoTime() + timeoutNanos
        // the same tools whether or not Guidance only is on, so the prompt cache holds, except the propose tools; the
        // executor refuses the ones that change records. Tools that return student data are left out while the college
        // doesn't allow it
        List<ModelTool> tools = registry.definitions(guidanceOnly, executor.studentDataAllowed)
        List<ModelMessage> messages = new ArrayList<>(history)
        AssistantToolExecutor.RoleCache roles = new AssistantToolExecutor.RoleCache()
        List<AssistantCard> made = []
        Set<String> ran = new LinkedHashSet<>()
        boolean[] answered = [false] as boolean[]
        try {
            ModelReply reply = answer(model, systemPrompt, messages, tools, guidanceOnly, roles, made, request, ran, deadline, answered)
            if (answered[0]) {
                cards.addAll(made)
                toolsRun.addAll(ran)
            }
            return reply
        } finally {
            // the step limit, the timeout or a failure: the reply has no cards, so its proposals are never shown
            if (!answered[0]) {
                executor.discardProposals(made)
            }
        }
    }

    /**
     * @param ran gets the names of the tools whose calls neither failed nor were refused
     * @param answered set to true when the model answers
     * @return the model's answer, or a reply that says the step limit or the timeout was reached
     */
    private ModelReply answer(AssistantModelProvider model, String systemPrompt, List<ModelMessage> messages,
                              List<ModelTool> tools, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                              List<AssistantCard> made, AssistantRequest request, Set<String> ran, long deadline,
                              boolean[] answered) {
        // what the model wrote next to its tool calls
        List<String> written = []
        boolean askedAgain = false
        for (int step = 1; ; step++) {
            // a model call gets only the time left, so it can't run long past the timeout
            long left = deadline - nanoTime()
            if (left <= 0) {
                return timedOut()
            }
            ModelReply reply = model.reply(new ModelRequest(systemPrompt, messages, tools, Duration.ofNanos(left)).acceptingEmptyReply())
            if (!reply.hasToolCalls()) {
                String text = written ? (written + reply.text).findAll { String it -> it.trim() }.join('\n\n') : reply.text
                AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(AssistantToolNote.strip(text))
                if (!parsed.text.trim()) {
                    if (!askedAgain && step < maxSteps && reply.stopReason == ModelReply.STOP_END_TURN) {
                        logger.info('onCourse Assistant model ended its turn without an answer, asking it once more')
                        askedAgain = true
                        // the reply isn't sent back: it may be empty, which isn't a valid turn
                        messages.add(messages.remove(messages.size() - 1).withNote(NO_ANSWER_NOTE))
                        // its suggestions stay unless the answer has its own: the last block counts
                        written = parsed.suggestions ? [AssistantSuggestions.render('', parsed.suggestions).trim()] : new ArrayList<String>()
                        continue
                    }
                    if (!text.trim()) {
                        throw new AssistantModelException("empty reply, stop reason ${reply.stopReason}".toString())
                    }
                }
                answered[0] = true
                return written ? withText(reply, text) : reply
            }
            if (step >= maxSteps) {
                logger.info("onCourse Assistant reached the limit of {} steps for a message", maxSteps)
                return new ModelReply(STEP_LIMIT_MSG)
            }
            messages.add(ModelMessage.assistantCallingTools(reply))
            if (reply.text.trim()) {
                written.add(reply.text.trim())
            }
            List<ModelToolResult> results = []
            for (ModelToolCall call : reply.toolCalls) {
                if (nanoTime() - deadline > 0) {
                    return timedOut()
                }
                ModelToolResult result = executor.execute(call, guidanceOnly, roles, made, request)
                results.add(result)
                if (!result.error) {
                    ran.add(call.name)
                }
            }
            messages.add(ModelMessage.toolResults(results))
            if (nanoTime() - deadline > 0) {
                return timedOut()
            }
        }
    }

    /**
     * @return true if the model is offered a tool that proposes changes for a message: the server allows data changes
     * and Guidance only is off
     */
    boolean offersProposals(boolean guidanceOnly) {
        return registry.offersProposals(guidanceOnly)
    }

    /**
     * @return the code of the course or class on the user's page, or null: see {@link AssistantToolExecutor#codeOf}
     */
    String codeOf(String entity, String id) {
        return executor.codeOf(entity, id)
    }

    /**
     * Drops the change sets of the review cards, e.g. of a reply that isn't recorded.
     */
    void discardProposals(List<AssistantCard> cards) {
        executor.discardProposals(cards)
    }

    private static ModelReply withText(ModelReply reply, String text) {
        return new ModelReply(text, reply.stopReason, reply.modelId, reply.inputTokens, reply.outputTokens,
                reply.cacheReadTokens, reply.cacheWriteTokens, reply.toolCalls, reply.providerContent)
    }

    protected long nanoTime() {
        return System.nanoTime()
    }

    private ModelReply timedOut() {
        logger.info("onCourse Assistant didn't answer a message within {} seconds", TimeUnit.NANOSECONDS.toSeconds(timeoutNanos))
        return new ModelReply(TIMEOUT_MSG)
    }
}
