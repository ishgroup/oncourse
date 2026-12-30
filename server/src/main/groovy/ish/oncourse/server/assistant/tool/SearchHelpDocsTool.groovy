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
import ish.oncourse.server.assistant.helpdocs.HelpDocsHit
import ish.oncourse.server.assistant.helpdocs.HelpDocsSearchResult
import ish.oncourse.server.assistant.helpdocs.HelpDocsSearchService

import javax.ws.rs.HttpMethod

/**
 * Searches the public onCourse help docs of the release the server runs, for how-to questions. It reads no records,
 * so it uses the permission of sending a message to the assistant, which every user the assistant is available to
 * has. A release without indexed docs gets an explicit result that says so.
 */
@CompileStatic
class SearchHelpDocsTool implements AssistantTool {

    static final String NAME = 'search_help_docs'
    static final String QUERY = 'query'
    static final String LIMIT = 'limit'

    static final int MAX_LIMIT = 5
    static final int DEFAULT_LIMIT = 3
    static final int MAX_QUERY_CHARS = 500

    /**
     * Longest passage text in a result. Passages are at most 1500 characters already
     */
    static final int MAX_PASSAGE_CHARS = 1500

    private final HelpDocsSearchService searchService

    @Inject
    SearchHelpDocsTool(HelpDocsSearchService searchService) {
        this.searchService = searchService
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Searches the onCourse help docs of the onCourse release this college runs, for how to do something in onCourse. \
Returns the best passages with the page title, section and URL. Use it before you explain how to do something, \
base the steps on the passages, use their exact screen and button names, and give the URL of the page to show_steps \
as the link to read more. Search with a short description of the task, e.g. "cancel a class" or "transfer an enrolment".
If docsAvailable is false, there are no help docs for this release: tell the user you couldn't check the help docs \
for their onCourse release, and don't present steps as coming from the help docs. If no passage matches, say the \
help docs don't cover it rather than guess.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (QUERY): [type: 'string', description: 'What to look up in the help docs, a few words'] as Map<String, Object>,
                (LIMIT): [type: 'integer', description: "How many passages to return, from 1 to ${MAX_LIMIT}, ${DEFAULT_LIMIT} if not given".toString()] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.GUIDANCE
    }

    @Override
    String getApiPath() {
        return '/v1/assistant/message'
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.POST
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
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        String query = query(input)
        if (!query) {
            return 'Give the query: what to look up in the help docs, e.g. "cancel a class".'
        }
        if (query.length() > MAX_QUERY_CHARS) {
            return "The query is too long. Search with a few words, at most ${MAX_QUERY_CHARS} characters.".toString()
        }
        // the limit is optional: without one the tool returns DEFAULT_LIMIT passages
        Object limit = input.get(LIMIT)
        if (limit != null && !(limit instanceof Number)) {
            return "The limit must be a number of passages, from 1 to ${MAX_LIMIT}.".toString()
        }
        return null
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        String query = query(input)
        if (!query) {
            throw new AssistantToolException('Give the query: what to look up in the help docs')
        }
        HelpDocsSearchResult result = searchService.search(query, limit(input))
        if (!result.docsAvailable) {
            return [
                    release      : result.release,
                    docsAvailable: false,
                    message      : "No onCourse help docs are indexed for release ${result.release}, so they can't be searched.".toString(),
            ] as Map<String, Object>
        }
        Map<String, Object> output = [
                release      : result.release,
                docsAvailable: true,
                ranking      : result.semantic ? 'keywords and meaning' : 'keywords only',
                passages     : result.hits.collect { HelpDocsHit hit -> passage(hit) },
        ] as Map<String, Object>
        if (result.hits.empty) {
            output.message = 'No passage of the help docs matches the query.'
        }
        return output
    }

    private static Map<String, Object> passage(HelpDocsHit hit) {
        String text = hit.chunk.text
        if (text.length() > MAX_PASSAGE_CHARS) {
            text = text.substring(0, MAX_PASSAGE_CHARS) + '...'
        }
        Map<String, Object> passage = [title: hit.chunk.title] as Map<String, Object>
        if (hit.chunk.section) {
            passage.section = hit.chunk.section
        }
        passage.url = hit.chunk.url
        passage.text = text
        return passage
    }

    /**
     * @return the limit from 1 to {@link #MAX_LIMIT}, {@link #DEFAULT_LIMIT} if not given: a model that asks for more
     * gets the most allowed
     */
    static int limit(Map<String, Object> input) {
        Object limit = input.get(LIMIT)
        int value = limit instanceof Number ? (limit as Number).intValue() : DEFAULT_LIMIT
        return Math.max(1, Math.min(MAX_LIMIT, value))
    }

    private static String query(Map<String, Object> input) {
        Object query = input.get(QUERY)
        return query instanceof String ? (query as String).trim() : null
    }
}
