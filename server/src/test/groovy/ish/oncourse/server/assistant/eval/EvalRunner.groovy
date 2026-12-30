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

import java.lang.reflect.UndeclaredThrowableException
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

    /**
     * Thrown by a target when the case can't run as written, e.g. it names a user the college doesn't have: the case
     * is scored INVALID_CASE and the run carries on.
     */
    static class InvalidCaseException extends RuntimeException {
        InvalidCaseException(String message) {
            super(message)
        }
    }

    static final String WARM_UP_MESSAGE = 'Hello'

    /**
     * Run after every case, whatever happened to it, e.g. to drop what the target set up for the case
     */
    Runnable afterEachCase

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
            EvalOutcome outcome = run(c)
            EvalScorer.Result result
            try {
                result = scorer.score(c, outcome)
                result.costUsd = EvalReport.cost(outcome, pricing)
            } catch (Throwable t) {
                // a bug of the harness on one case mustn't lose the results of the others
                result = new EvalScorer.Result(evalCase: c, outcome: outcome, status: EvalScorer.Status.ERROR,
                        failures: ["The harness failed to score the case: ${t}".toString()])
            }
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
        } catch (InvalidCaseException e) {
            outcome.invalidCase = e.message
        } catch (VirtualMachineError e) {
            // out of memory and the like: the run can't go on
            throw e
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt()
            throw e
        } catch (UndeclaredThrowableException e) {
            // a target coerced from a closure wraps the checked exceptions it throws
            if (e.undeclaredThrowable instanceof InterruptedException) {
                Thread.currentThread().interrupt()
                throw e.undeclaredThrowable
            }
            outcome.error = (e.undeclaredThrowable ?: e).toString()
        } catch (Throwable t) {
            // other errors too, e.g. a failed assertion of the target: one case mustn't stop the run
            outcome.error = t.toString()
        } finally {
            outcome.totalMillis = Math.round((nanoTime.asLong - start) / 1_000_000d)
            outcome.modelCalls = new ArrayList<RecordingModelProvider.ModelCall>(recorder.calls)
            recorder.reset()
            try {
                afterEachCase?.run()
            } catch (VirtualMachineError e) {
                throw e
            } catch (Throwable t) {
                // a failed clean-up may leave state behind for the next case: the case says so, the run goes on
                outcome.cleanUpFailure = t.toString()
            }
        }
        return outcome
    }
}
