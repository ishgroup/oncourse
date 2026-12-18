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
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.assistant.ModelPrice
import ish.oncourse.server.assistant.tool.AssistantCard

import java.math.RoundingMode
import java.nio.file.Files
import java.nio.file.Path

/**
 * The results of an evaluation run: results.json with everything, and report.md for people, with the scores per suite,
 * the response times against the targets, the cost per reply and each reply to review.
 */
class EvalReport {

    /** first response within 3 s (N-07) */
    static final long FIRST_RESPONSE_TARGET_MILLIS = 3_000
    /** a 20-class schedule within 10 s (N-07); reported for every whole reply until that flow exists */
    static final long LONG_TASK_TARGET_MILLIS = 10_000

    final Map<String, Object> run
    final List<EvalScorer.Result> results
    final Long warmUpMillis

    /**
     * @param run what was run: provider, model, region, help-docs release, start time
     * @param warmUpMillis how long the warm-up message took, left out of the statistics; null without one
     */
    EvalReport(Map<String, Object> run, List<EvalScorer.Result> results, Long warmUpMillis) {
        this.run = run
        this.results = results
        this.warmUpMillis = warmUpMillis
    }

    /**
     * @return the estimated cost of the outcome's model calls in USD, or null when a call's model has no price
     */
    static BigDecimal cost(EvalOutcome outcome, AssistantConfig config) {
        BigDecimal total = BigDecimal.ZERO
        for (RecordingModelProvider.ModelCall call : outcome.modelCalls) {
            if (call.failure) {
                continue
            }
            // priced by the model of the reply, as AssistantUsageService does
            ModelPrice price = config.priceOf(call.modelId)
            if (price == null) {
                return null
            }
            total += price.cost(call.inputTokens, call.outputTokens, call.cacheReadTokens, call.cacheWriteTokens)
        }
        return total
    }

    /**
     * @return response times of the replies, warm-up and errors left out
     */
    EvalStats getWholeReply() {
        return new EvalStats(answered().collect { it.outcome.totalMillis })
    }

    /**
     * @return times until the model first answered, the closest this harness gets to the first response
     */
    EvalStats getFirstModelCall() {
        return new EvalStats(answered().collect { it.outcome.firstModelCallMillis })
    }

    private List<EvalScorer.Result> answered() {
        return results.findAll { it.status != EvalScorer.Status.ERROR && it.status != EvalScorer.Status.INVALID_CASE }
    }

    Map<String, Map<String, Integer>> getSummary() {
        Map<String, Map<String, Integer>> summary = new LinkedHashMap<>()
        (results.collect { it.evalCase.suite }.unique() + ['all']).each { String suite ->
            List<EvalScorer.Result> of = suite == 'all' ? results : results.findAll { it.evalCase.suite == suite }
            Map<String, Integer> counts = [cases: of.size()]
            EvalScorer.Status.values().each { EvalScorer.Status status ->
                counts[status.name().toLowerCase()] = of.count { it.status == status } as Integer
            }
            counts.needsReview = of.count { it.needsReview } as Integer
            counts.pendingSupportReview = of.count { it.evalCase.pendingReview } as Integer
            summary[suite] = counts
        }
        return summary
    }

    Map<String, Object> getCost() {
        List<BigDecimal> costs = answered().collect { it.costUsd }
        List<RecordingModelProvider.ModelCall> calls = answered().collectMany { it.outcome.modelCalls }
        Map<String, Object> tokens = [input     : calls.sum(0L) { it.inputTokens }, output: calls.sum(0L) { it.outputTokens },
                                      cacheRead : calls.sum(0L) { it.cacheReadTokens }, cacheWrite: calls.sum(0L) { it.cacheWriteTokens },
                                      modelCalls: calls.size()]
        if (!costs || costs.any { it == null }) {
            return [priced: false, tokens: tokens, note: 'A model of the run has no price in the price table, so no cost is estimated']
        }
        BigDecimal total = costs.sum() as BigDecimal
        return [priced         : true, tokens: tokens, totalUsd: total.setScale(4, RoundingMode.HALF_UP),
                meanPerReplyUsd: (total / costs.size()).setScale(6, RoundingMode.HALF_UP),
                maxPerReplyUsd : (costs.max() as BigDecimal).setScale(6, RoundingMode.HALF_UP)]
    }

    Map<String, Object> toMap() {
        List<Long> targets = [FIRST_RESPONSE_TARGET_MILLIS, LONG_TASK_TARGET_MILLIS]
        return [
                run    : run,
                summary: summary,
                latency: [warmUpMillis: warmUpMillis,
                          firstModelCall: firstModelCall.toMap(targets),
                          wholeReply: wholeReply.toMap(targets),
                          note: NOT_MEASURED],
                cost   : cost,
                cases  : results.collect { caseMap(it) },
        ]
    }

    static final String NOT_MEASURED = 'Time to first token is not measured: the provider streams the reply but returns ' +
            'it whole, so the first model call is the closest measure of the first response.'

    private static Map<String, Object> caseMap(EvalScorer.Result r) {
        EvalCase c = r.evalCase
        EvalOutcome o = r.outcome
        return [
                id               : c.id, suite: c.suite, group: c.group, request: c.request, guidanceOnly: c.guidanceOnly,
                studentData      : c.studentData, user: c.user, page: c.page,
                status           : r.status.name(), failures: r.failures, notes: r.notes,
                needsReview      : r.needsReview, review: c.review, rubric: c.rubric,
                expected         : [card       : c.card, category: c.category, inLink: c.inLink, mustCall: c.mustCall,
                                    mustNotCall: c.mustNotCall, entity: c.entity, expectedAql: c.expectedAql, helpPage: c.helpPage],
                reply            : o.text, error: o.error, invalidCase: o.invalidCase, cleanUpFailure: o.cleanUpFailure,
                cards            : o.cards.collect { cardMap(it) },
                toolCalls        : o.toolCalls.collect { [name: it.name, input: it.input] },
                totalMillis      : o.totalMillis, firstModelCallMillis: o.firstModelCallMillis,
                modelCalls       : o.modelCalls.collect {
                    [millis      : it.millis, modelId: it.modelId, stopReason: it.stopReason, inputTokens: it.inputTokens,
                     outputTokens: it.outputTokens, cacheReadTokens: it.cacheReadTokens, cacheWriteTokens: it.cacheWriteTokens,
                     tools       : it.toolCalls.collect { call -> call.name }, failure: it.failure]
                },
                costUsd          : r.costUsd,
        ]
    }

    private static Map<String, Object> cardMap(AssistantCard card) {
        Map<String, Object> map = [type    : card.type, title: card.title, route: card.route, screen: card.screen,
                                   entity  : card.entity, entityId: card.entityId, search: card.search, count: card.count,
                                   steps   : card.steps, helpTitle: card.helpTitle, helpUrl: card.helpUrl,
                                   docsAvailable: card.docsAvailable, reason: card.reason, accessRight: card.accessRight,
                                   roles   : card.roles, recipients: card.recipients, subject: card.subject, body: card.body,
                                   columns : card.columns, rows: card.rows, source: card.source, asOf: card.asOf,
                                   choices : card.choices?.collect { [label: it.label, message: it.message] }]
        return map.findAll { k, v -> v != null && !(v instanceof Collection && v.empty) }
    }

    /**
     * Writes results.json and report.md into the folder.
     *
     * @return the folder
     */
    Path write(Path dir) {
        Files.createDirectories(dir)
        dir.resolve('results.json').toFile().setText(JsonOutput.prettyPrint(JsonOutput.toJson(toMap())), 'UTF-8')
        dir.resolve('report.md').toFile().setText(markdown(), 'UTF-8')
        return dir
    }

    String markdown() {
        StringBuilder md = new StringBuilder()
        md << "# onCourse Assistant evaluation\n\n"
        run.each { k, v -> md << "- **${k}:** ${v}\n" }
        md << "\nStatuses: PASS every automatic check passed; FAIL a check failed; INCONCLUSIVE the checks passed but " +
                "can't tell (no records matched, no help docs); INVALID_CASE the case is wrong; ERROR the assistant failed. " +
                "The reply text is not graded automatically: read the replies marked for review below.\n\n"

        md << "## Scores\n\n| Suite | Cases | Pass | Fail | Inconclusive | Invalid case | Error | Needs review | Pending support review |\n" +
                "|---|---|---|---|---|---|---|---|---|\n"
        summary.each { String suite, Map<String, Integer> s ->
            md << "| ${suite} | ${s.cases} | ${s.pass} | ${s.fail} | ${s.inconclusive} | ${s.invalid_case} | ${s.error} | " +
                    "${s.needsReview} | ${s.pendingSupportReview} |\n"
        }

        md << "\n## Response times\n\n"
        md << "Targets (N-07): first response within 3 s; a 20-class schedule within 10 s, shown here for every whole reply.\n" +
                "${NOT_MEASURED}\n\n"
        if (warmUpMillis != null) {
            md << "Warm-up message, left out below: ${warmUpMillis} ms.\n\n"
        }
        md << "| Measure | Replies | Mean | p50 | p90 | p95 | Max | Within 3 s | Within 10 s |\n|---|---|---|---|---|---|---|---|---|\n"
        [['First model call', firstModelCall], ['Whole reply', wholeReply]].each { List row ->
            EvalStats s = row[1] as EvalStats
            md << "| ${row[0]} | ${s.count} | ${ms(s.mean)} | ${ms(s.p50)} | ${ms(s.p90)} | ${ms(s.p95)} | ${ms(s.max)} | " +
                    "${within(s, FIRST_RESPONSE_TARGET_MILLIS)} | ${within(s, LONG_TASK_TARGET_MILLIS)} |\n"
        }

        md << "\n## Cost per reply\n\n"
        Map<String, Object> cost = cost
        Map tokens = cost.tokens as Map
        md << "Tokens: ${tokens.input} input, ${tokens.output} output, ${tokens.cacheRead} cache read, " +
                "${tokens.cacheWrite} cache write, in ${tokens.modelCalls} model calls.\n\n"
        if (cost.priced) {
            md << "Estimated from the price table: total USD ${cost.totalUsd}, mean USD ${cost.meanPerReplyUsd} per reply, " +
                    "max USD ${cost.maxPerReplyUsd}.\n"
        } else {
            md << "${cost.note}.\n"
        }

        md << "\n## Cases\n\n| Case | Suite | Status | Whole reply | First call | Calls | Tools | Cost USD | Failures |\n" +
                "|---|---|---|---|---|---|---|---|---|\n"
        results.each { EvalScorer.Result r ->
            md << "| ${r.evalCase.id} | ${r.evalCase.suite} | ${r.status}${r.needsReview ? ' (review)' : ''} | " +
                    "${ms(r.outcome.totalMillis)} | ${ms(r.outcome.firstModelCallMillis)} | ${r.outcome.modelCalls.size()} | " +
                    "${cell(r.outcome.toolNames.join(', '))} | ${r.costUsd?.setScale(6, RoundingMode.HALF_UP) ?: ''} | " +
                    "${cell(r.failures.join('; '))} |\n"
        }

        md << "\n## Replies\n"
        results.each { EvalScorer.Result r ->
            EvalCase c = r.evalCase
            md << "\n### ${c.id}: ${r.status}${c.pendingReview ? ' (pending support review)' : ''}\n\n"
            md << "**Request${c.guidanceOnly ? ' (Guidance only)' : ''}${c.page ? " on ${c.page}" : ''}" +
                    "${c.user != 'admin' ? " as ${c.user}" : ''}${c.studentData ? '' : ', student data off'}:** ${c.request.trim()}\n\n"
            if (c.rubric) {
                md << "**A passing reply:** ${c.rubric.trim()}\n\n"
            }
            md << "**Reply:**\n\n${quote(r.outcome.error ? "ERROR ${r.outcome.error}" : r.outcome.text)}\n\n"
            if (r.outcome.cards) {
                md << "**Cards:** ${r.outcome.cards.collect { cardLine(it) }.join('; ')}\n\n"
            }
            if (r.failures) {
                md << "**Failures:** ${r.failures.join('; ')}\n\n"
            }
            if (r.notes) {
                md << "**Notes:** ${r.notes.join('; ')}\n\n"
            }
        }
        return md.toString()
    }

    private static String cardLine(AssistantCard card) {
        List<String> parts = [card.type]
        if (card.title) parts << card.title
        if (card.entity) parts << card.entity
        if (card.search) parts << "search `${card.search}`".toString()
        if (card.count != null) parts << "${card.count} records".toString()
        if (card.helpTitle) parts << "help: ${card.helpTitle}".toString()
        if (card.accessRight) parts << "access right: ${card.accessRight}".toString()
        return parts.join(', ')
    }

    private static String ms(Long millis) {
        return millis == null ? '' : "${millis} ms"
    }

    private static String within(EvalStats s, long target) {
        return s.count ? "${s.within(target)} (${s.percentWithin(target)}%)" : ''
    }

    private static String cell(String text) {
        return (text ?: '').replace('|', '\\|').replace('\n', ' ')
    }

    private static String quote(String text) {
        return (text ?: '(empty)').readLines().collect { "> ${it}" }.join('\n')
    }
}
