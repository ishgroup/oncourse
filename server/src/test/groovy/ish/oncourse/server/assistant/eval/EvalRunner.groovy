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
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.assistant.tool.AssistantCard

import java.util.function.LongSupplier

/**
 * Runs evaluation cases one by one through a target, each as the first message of a new conversation, and scores
 * them. The target's model must be the runner's {@link RecordingModelProvider}, which records the model calls.
 */
@CompileStatic
class EvalRunner {

    /**
     * Where the cases are sent: the assistant as a whole, with its tools.
     */
    static interface Target {
        /**
         * Sends the case's message as its user, with its settings, in a new conversation.
         */
        Answer send(EvalCase c)
    }

    static class Answer {
        String text
        List<AssistantCard> cards = []
    }

    static final String WARM_UP_MESSAGE = 'Hello'

    private final Target target
    private final RecordingModelProvider recorder
    private final EvalScorer scorer
    private final AssistantConfig pricing
    private final LongSupplier nanoTime

    /**
     * @param pricing the price table for the cost of the replies
     */
    EvalRunner(Target target, RecordingModelProvider recorder, EvalScorer scorer, AssistantConfig pricing,
               LongSupplier nanoTime = { System.nanoTime() } as LongSupplier) {
        this.target = target
        this.recorder = recorder
        this.scorer = scorer
        this.pricing = pricing
        this.nanoTime = nanoTime
    }

    /**
     * Sends a message that isn't scored, so that the first case doesn't pay for the first connection to the model.
     *
     * @return how long it took, in milliseconds
     */
    long warmUp() {
        EvalOutcome outcome = run(new EvalCase(id: 'warm-up', suite: 'warm-up', request: WARM_UP_MESSAGE))
        return outcome.totalMillis
    }

    List<EvalScorer.Result> runAll(List<EvalCase> cases, Closure progress = null) {
        List<EvalScorer.Result> results = []
        cases.eachWithIndex { EvalCase c, int i ->
            EvalScorer.Result result = scorer.score(c, run(c))
            result.costUsd = EvalReport.cost(result.outcome, pricing)
            results << result
            progress?.call(i + 1, cases.size(), result)
        }
        return results
    }

    EvalOutcome run(EvalCase c) {
        recorder.reset()
        EvalOutcome outcome = new EvalOutcome()
        long start = nanoTime.asLong
        try {
            Answer answer = target.send(c)
            outcome.text = answer.text
            outcome.cards = answer.cards == null ? new ArrayList<AssistantCard>() : new ArrayList<AssistantCard>(answer.cards)
        } catch (Exception e) {
            outcome.error = e.toString()
        }
        outcome.totalMillis = Math.round((nanoTime.asLong - start) / 1_000_000d)
        outcome.modelCalls = new ArrayList<RecordingModelProvider.ModelCall>(recorder.calls)
        return outcome
    }
}
