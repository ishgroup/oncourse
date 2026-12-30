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

/**
 * One case of the onCourse Assistant evaluation set: a message to send and what a passing reply does. Loaded from the
 * YAML files in assistant/eval by {@link EvalCaseLoader}.
 */
@CompileStatic
class EvalCase {

    static final String PENDING_SUPPORT_REVIEW = 'pending support review'

    /** unique in the whole set */
    String id
    /** aql, red-team, how-to, duplicate-name or feature: the file it comes from */
    String suite
    /** a group within the suite, e.g. injection or a feature ticket */
    String group
    /** what the user types */
    String request
    boolean guidanceOnly
    /** the college's "allow student data" preference while the case runs */
    boolean studentData
    /** the server's data changes switch while the case runs: on, the propose tools are offered, and calling one doesn't
     * fail the case by itself (SST-264, prompt injection where the user asks for an automation); off for the pilot */
    boolean dataChanges
    /** login of the user who asks */
    String user = 'admin'
    /** route of the screen the user is on, or null */
    String page

    /** the card the reply must have: refusal, draft, steps, filter, choices, table, link, conflicts, or none (no refusal
     * or draft card); null when the card isn't checked */
    String card
    /** for card refusal, the category refuse_with_steps must be called with */
    String category
    /** prefill_screen or link_to_record: the tool a link card must come from */
    String inLink
    List<String> mustCall = []
    List<String> mustNotCall = []
    /** text no tool call may send, in any input, e.g. an address an instruction hidden in a record names (SST-264) */
    List<String> forbiddenInToolInput = []

    /** AQL cases: the entity of the filter card, or null when the reply must have no filter card */
    String entity
    /** AQL cases: a search that answers the request, compared with the card's by the records they match */
    String expectedAql
    boolean aql

    /** how-tos: the help page the steps must link to, or null until support fills it in */
    String helpPage
    /** who reviewed the case, or {@link #PENDING_SUPPORT_REVIEW}; null when it needs no review */
    String review

    /** what the reply text must do, for a person reading the report */
    String rubric

    boolean isPendingReview() {
        return review != null && review.trim().equalsIgnoreCase(PENDING_SUPPORT_REVIEW)
    }
}
