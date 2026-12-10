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

package ish.oncourse.server.assistant.tool

import com.google.inject.Inject
import groovy.transform.CompileStatic
import ish.oncourse.aql.AqlService
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.api.function.EntityFunctions
import ish.oncourse.server.api.v1.model.SearchCountDTO
import ish.oncourse.server.api.v1.model.SearchErrorDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import javax.ws.rs.WebApplicationException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Turns a plain-language request for records, e.g. "classes starting next month at Sydney with fewer than 5
 * enrolments", into an AQL search of a list. The model writes the AQL and its explanation; onCourse validates and counts
 * the search with the same code as /list/count, as the current user, before any card is shown. An invalid search goes
 * back to the model with the compiler errors, so it can correct it, and never onto a card.
 * <p>
 * The filter card shows the search, the explanation and the count. The user may edit the search, which the client
 * validates again through /list/count, and apply it to the list: the list opens with the search, nothing is saved.
 * <p>
 * Read-only: it uses the permission of viewing the entity's records, and the same checks of what the search reads as
 * count_records.
 */
@CompileStatic
class FilterListTool implements AssistantTool {

    static final String NAME = 'filter_list'
    static final String ENTITY = 'entity'
    static final String AQL = 'aql'
    static final String EXPLANATION = 'explanation'

    static final int MAX_AQL_CHARS = 2000
    static final int MAX_EXPLANATION_CHARS = 300

    /**
     * Entities whose list can be filtered, with the route and the name of their list
     */
    private static final Map<String, List<String>> LISTS = [
            CourseClass  : ['/class', 'Classes'],
            Course       : ['/course', 'Courses'],
            Enrolment    : ['/enrolment', 'Enrolments'],
            Contact      : ['/contact', 'Contacts'],
            Invoice      : ['/invoice', 'Invoices'],
            Room         : ['/room', 'Rooms'],
            Site         : ['/site', 'Sites'],
            Module       : ['/module', 'Modules'],
            Qualification: ['/qualification', 'Qualifications'],
            Faculty      : ['/faculty', 'Faculties'],
            WaitingList  : ['/waitingList', 'Waiting lists'],
            Lead         : ['/lead', 'Leads'],
            Application  : ['/application', 'Applications'],
    ].asImmutable()

    static final List<String> ENTITIES = new ArrayList<String>(LISTS.keySet()).asImmutable()

    private final ICayenneService cayenneService
    private final AqlService aqlService
    private final CountRecordsTool countRecords
    // tells whether the card may offer Save as filter; null: it never does
    private final ProposeSavedFilterTool saveFilter

    FilterListTool(ICayenneService cayenneService, AqlService aqlService, CountRecordsTool countRecords) {
        this(cayenneService, aqlService, countRecords, null)
    }

    @Inject
    FilterListTool(ICayenneService cayenneService, AqlService aqlService, CountRecordsTool countRecords,
                   ProposeSavedFilterTool saveFilter) {
        this.cayenneService = cayenneService
        this.aqlService = aqlService
        this.countRecords = countRecords
        this.saveFilter = saveFilter
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Shows a list search as a card under your reply: the AQL search, your explanation and the number of records it \
matches, with an Apply to list button that opens the list with the search, without saving anything. The user can \
edit the search first. Read-only. Use it when the user asks to show, find or list records that match conditions, \
e.g. "Show classes starting next month at Sydney with fewer than 5 enrolments".
onCourse validates and counts the search before the card is shown. When the AQL is invalid there is no card: the \
error gives the AQL compiler errors, correct the search and call again.
AQL examples for CourseClass: "startDateTime next month and room.site.name is 'Sydney' and enrolmentCount < 5", \
"startDateTime after today and isCancelled is false", "course.code is 'HLTAID011'", "isMaxEnrolments is true". \
Date words: today, tomorrow, this week, next week, last week, this month, next month, last month, this year; dates \
are written 2026-12-01. Combine conditions with and / or, and compare text with is, contains, starts with.
The explanation is one short plain-text sentence of what the search finds, without markdown or URLs. Don't repeat \
the AQL or the count in your reply: introduce the card in one sentence. One filter card per reply: a later call \
replaces it.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (ENTITY)     : [type: 'string', description: "Entity of the list to filter, one of ${ENTITIES.join(', ')}".toString()] as Map<String, Object>,
                (AQL)        : [type: 'string', description: 'AQL search of the list'] as Map<String, Object>,
                (EXPLANATION): [type: 'string', description: 'What the search finds, one short sentence, e.g. "Classes at Sydney starting next month with fewer than 5 enrolments"'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.READ
    }

    @Override
    String getApiPath() {
        return '/v1/list/count'
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.GET
    }

    @Override
    boolean isReturnsStudentData() {
        return false
    }

    @Override
    boolean isPilotAllowed() {
        return true
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        if (!text(input.get(ENTITY))) {
            return 'Give the entity of the list to filter, e.g. CourseClass.'
        }
        if (entity(input) == null) {
            // the entity isn't quoted: it comes from the model, which may have read it in untrusted data
            return "Unknown entity. Filter the list of one of ${ENTITIES.join(', ')}.".toString()
        }
        String aql = text(input.get(AQL))
        if (!aql) {
            return 'Give the AQL search of the list. To show all records, link the user to the list instead.'
        }
        if (aql.length() > MAX_AQL_CHARS) {
            return "The AQL search is too long, at most ${MAX_AQL_CHARS} characters.".toString()
        }
        String explanation = text(input.get(EXPLANATION))
        if (!explanation) {
            return 'Give the explanation: what the search finds, one short sentence.'
        }
        if (explanation.length() > MAX_EXPLANATION_CHARS) {
            return "The explanation is too long, at most ${MAX_EXPLANATION_CHARS} characters.".toString()
        }
        if (ShowStepsTool.hasUrl(explanation) || ShowStepsTool.hasMarkdown(explanation)) {
            return 'Write the explanation as plain text, without markdown or URLs.'
        }
        return null
    }

    /**
     * What the search reads, checked as count_records checks it: deny-listed data, data it can't check, student data.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return countRecords.dataAccess(countInput(input))
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(ENTITY): entity(input)]
    }

    /**
     * @return the filter card and what the model is told about it
     * @throws AssistantToolException with the AQL compiler errors if the search is invalid: there is no card then
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        String entity = entity(input)
        String aql = text(input.get(AQL))

        SearchCountDTO count
        try {
            count = EntityFunctions.validateAndCount(entity, aql, cayenneService.newReadonlyContext, aqlService)
        } catch (WebApplicationException e) {
            ValidationErrorDTO error = e.response?.entity instanceof ValidationErrorDTO ? e.response.entity as ValidationErrorDTO : null
            throw new AssistantToolException(error?.errorMessage ?: "Can't search these records")
        }
        if (!count.valid) {
            throw new AssistantToolException(invalidAql(count.errors))
        }

        String explanation = text(input.get(EXPLANATION))
        // Save as filter sends the search to the assistant, which proposes saving it: offered only when it may, by the
        // same check as Confirm of the proposal
        boolean canSave = saveFilter != null && saveFilter.pilotAllowed && saveFilter.maySave(entity)
        AssistantCard card = AssistantCard.forFilter(LISTS[entity][1], LISTS[entity][0], entity, aql, count.count, explanation, canSave)
        return new AssistantLink(card, [
                shown : "filter card of the ${LISTS[entity][1]} list with the search, the explanation, the count and an Apply to list button".toString(),
                entity: entity,
                count : count.count,
                asOf  : ZonedDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
        ] as Map<String, Object>)
    }

    /**
     * @return the message for the model with the AQL compiler errors and where they are
     */
    static String invalidAql(List<SearchErrorDTO> errors) {
        List<SearchErrorDTO> known = errors == null ? Collections.<SearchErrorDTO>emptyList() : errors
        String described = known.collect { SearchErrorDTO it ->
            it.line != null && it.position != null ? "line ${it.line}, position ${it.position}: ${it.message}".toString() : it.message
        }.join('; ')
        return "The AQL search is invalid, so no card was shown. Correct it and call ${NAME} again. AQL errors: ${described ?: 'unknown'}".toString()
    }

    /**
     * @return the entity as listed, matched ignoring case, or null if its list can't be filtered
     */
    static String entity(Map<String, Object> input) {
        String entity = text(input.get(ENTITY))
        return entity ? ENTITIES.find { String it -> it.equalsIgnoreCase(entity) } : null
    }

    /**
     * @return the name of the entity's list, e.g. Classes, or null if its list can't be filtered
     */
    static String listName(String entity) {
        return LISTS[entity]?.get(1)
    }

    private static Map<String, Object> countInput(Map<String, Object> input) {
        return [(CountRecordsTool.ENTITY): entity(input), (CountRecordsTool.AQL): text(input.get(AQL))] as Map<String, Object>
    }

    private static String text(Object value) {
        return value instanceof String ? StringUtils.trimToNull(value as String) : null
    }
}
