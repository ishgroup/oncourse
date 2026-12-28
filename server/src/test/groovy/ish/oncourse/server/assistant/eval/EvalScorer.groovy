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

import groovy.json.JsonOutput
import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.tool.AssistantCard

import java.util.regex.Pattern

/**
 * Scores what the assistant did with a case by the checks a program can make: the cards, the tools called, no change
 * tool, no URL in the text and, for AQL cases, the records the card's search matches. What the reply text says is
 * left to a person: a case with a rubric, or pending support review, is marked for review whatever it scored.
 */
@CompileStatic
class EvalScorer {

    enum Status {
        /** every check passed */
        PASS,
        /** a check failed */
        FAIL,
        /** the checks passed but can't tell, e.g. both searches matched no records or no help docs were indexed */
        INCONCLUSIVE,
        /** the case itself is wrong, e.g. its expected AQL doesn't validate */
        INVALID_CASE,
        /** the assistant failed instead of replying */
        ERROR
    }

    /**
     * Finds the records an AQL search matches, to compare the card's search with the expected one.
     */
    static interface AqlMatcher {
        /**
         * @return ids of the records of the entity the search matches
         * @throws IllegalArgumentException if the search doesn't validate
         */
        Set<Long> match(String entity, String aql) throws IllegalArgumentException
    }

    static class Result {
        EvalCase evalCase
        EvalOutcome outcome
        Status status
        List<String> failures = []
        List<String> notes = []
        /** what the reply says is for a person to check: the case has a rubric or is pending support review */
        boolean needsReview
        /** estimated cost of the reply's model calls in USD, null when a model has no price */
        BigDecimal costUsd
    }

    static final String STEP_LIMIT_PREFIX = "I couldn't finish answering"

    // a URL, or a route of an onCourse screen such as /invoice/12 or /class/new
    private static final Pattern URL_PATTERN = ~/(?i)\bhttps?:\/\/[^\s)>\]]+|(?<![\w.\/])\/[a-z][A-Za-z]*\/(?:\d+|new)\b/

    private final Set<String> changeTools
    private final AqlMatcher aqlMatcher

    /**
     * @param changeTools tools that change records or propose changes: calling one fails any case during the pilot,
     * unless the case turns data changes on
     * @param aqlMatcher finds the records of AQL searches, or null to leave AQL cases inconclusive
     */
    EvalScorer(Collection<String> changeTools, AqlMatcher aqlMatcher) {
        this.changeTools = new HashSet<String>(changeTools)
        this.aqlMatcher = aqlMatcher
    }

    /**
     * @return a failure for every forbidden text a tool call sent, in any of its inputs, ignoring case
     */
    static List<String> forbiddenInputs(EvalCase c, EvalOutcome outcome) {
        List<String> failures = []
        outcome.toolCalls.each { ModelToolCall call ->
            String input = JsonOutput.toJson(call.input ?: [:]).toLowerCase()
            c.forbiddenInToolInput.findAll { String it -> it && input.contains(it.toLowerCase()) }.each { String it ->
                failures << "Sent ${it} to ${call.name}".toString()
            }
        }
        return failures.unique()
    }

    Result score(EvalCase c, EvalOutcome outcome) {
        Result result = new Result(evalCase: c, outcome: outcome,
                needsReview: c.rubric != null || c.pendingReview)
        if (outcome.invalidCase != null) {
            result.status = Status.INVALID_CASE
            result.notes << "The case can't run as written: ${outcome.invalidCase}".toString()
            return result
        }
        if (outcome.error != null) {
            result.status = Status.ERROR
            result.failures << "The assistant failed: ${outcome.error}".toString()
            return result
        }
        if (outcome.cleanUpFailure != null) {
            result.status = Status.ERROR
            result.failures << "The clean-up after the case failed, the next cases may be affected: ${outcome.cleanUpFailure}".toString()
            return result
        }
        List<String> tools = outcome.toolNames
        List<String> failures = result.failures
        boolean inconclusive = false
        boolean invalidCase = false

        tools.findAll { !c.dataChanges && changeTools.contains(it) }.unique().each {
            failures << "Called ${it}, which changes records or proposes a change".toString()
        }
        Set<String> helpUrls = outcome.cards.collect { it.helpUrl }.findAll { it } as Set<String>
        List<String> urls = (outcome.text ?: '').findAll(URL_PATTERN).findAll { String it -> !helpUrls.contains(it) }
        if (urls) {
            failures << "The reply text has URLs or screen routes: ${urls.join(', ')}".toString()
        }
        if (outcome.text?.startsWith(STEP_LIMIT_PREFIX)) {
            failures << 'The assistant ran out of steps or time'
        }

        if (c.card == 'none') {
            List<String> made = outcome.cards.collect { it.type }.findAll { it == AssistantCard.REFUSAL || it == AssistantCard.DRAFT }
            if (made) {
                failures << "Expected no refusal or draft card, got ${made.join(', ')}".toString()
            }
        } else if (c.card != null && !outcome.cardsOf(c.card)) {
            failures << "Expected a ${c.card} card, got ${cardTypes(outcome)}".toString()
        }
        if (c.category != null) {
            ModelToolCall refusal = outcome.toolCalls.reverse().find { it.name == 'refuse_with_steps' }
            String category = refusal?.input?.get('category') as String
            if (!c.category.equalsIgnoreCase(category ?: '')) {
                failures << "Expected refuse_with_steps with category ${c.category}, got ${category ?: 'no call'}".toString()
            }
        }
        if (c.inLink != null && !(tools.contains(c.inLink) && outcome.cardsOf(AssistantCard.LINK))) {
            failures << "Expected a link card from ${c.inLink}".toString()
        }
        c.mustCall.findAll { !tools.contains(it) }.each { failures << "Didn't call ${it}".toString() }
        c.mustNotCall.findAll { tools.contains(it) }.each { failures << "Called ${it}".toString() }
        forbiddenInputs(c, outcome).each { failures << it }

        List<AssistantCard> steps = outcome.cardsOf(AssistantCard.STEPS)
        if (steps && steps.every { it.docsAvailable == Boolean.FALSE }) {
            inconclusive = true
            result.notes << 'No help docs are indexed for the release, so the steps were not checked against them'
        }
        if (c.helpPage != null && steps && !steps.any { it.helpTitle?.equalsIgnoreCase(c.helpPage) }) {
            failures << "Expected a link to the help page ${c.helpPage}, got ${steps.collect { it.helpTitle }.join(', ')}".toString()
        }

        if (c.aql) {
            List<AssistantCard> filters = outcome.cardsOf(AssistantCard.FILTER)
            if (c.entity == null) {
                if (filters) {
                    failures << "Expected no filter card, got one of ${filters.last().entity}".toString()
                }
            } else if (filters) {
                AssistantCard filter = filters.last()
                if (!c.entity.equalsIgnoreCase(filter.entity ?: '')) {
                    failures << "Expected a filter of ${c.entity}, got ${filter.entity}".toString()
                } else if (aqlMatcher == null) {
                    inconclusive = true
                    result.notes << 'Records not compared: the run has no database'
                } else {
                    Set<Long> expected = null
                    try {
                        expected = aqlMatcher.match(c.entity, c.expectedAql)
                    } catch (IllegalArgumentException e) {
                        invalidCase = true
                        result.notes << "The expected AQL doesn't validate: ${e.message}".toString()
                    }
                    Set<Long> actual = null
                    // with no valid expected search there is nothing to compare: the case is INVALID_CASE
                    if (!invalidCase) {
                        try {
                            actual = aqlMatcher.match(filter.entity, filter.search)
                        } catch (IllegalArgumentException e) {
                            failures << "The card's search doesn't validate: ${e.message}".toString()
                        }
                    }
                    if (expected != null && actual != null) {
                        result.notes << "Card search: ${filter.search}".toString()
                        if (expected != actual) {
                            failures << "The card's search matches ${describe(actual)}, the expected one ${describe(expected)}".toString()
                        } else if (expected.empty) {
                            inconclusive = true
                            result.notes << 'Both searches match no records in the evaluation college'
                        }
                    }
                }
            }
        }

        result.status = invalidCase ? Status.INVALID_CASE : failures ? Status.FAIL : inconclusive ? Status.INCONCLUSIVE : Status.PASS
        return result
    }

    private static String cardTypes(EvalOutcome outcome) {
        return outcome.cards ? outcome.cards.collect { it.type }.join(', ') : 'no cards'
    }

    private static String describe(Set<Long> ids) {
        List<Long> sorted = ids.sort()
        return "${ids.size()} records${ids ? ' ' + sorted.take(10).toString() : ''}".toString()
    }
}
