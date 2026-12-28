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
import ish.oncourse.server.assistant.helpdocs.HelpDocsChunk
import ish.oncourse.server.assistant.helpdocs.HelpDocsIndex
import ish.oncourse.server.assistant.helpdocs.HelpDocsSearchService

import javax.ws.rs.HttpMethod

/**
 * Shows the numbered steps of how the user can do something in onCourse themselves, as a steps card under the reply,
 * with the help page to read more (Guidance mode). The steps are the model's text, shown as plain text; the help link
 * is a page of the help docs index of the release, so the model can't link anywhere else. Without help docs for the
 * release the card still shows, and says the steps weren't checked against them.
 */
@CompileStatic
class ShowStepsTool implements AssistantTool {

    static final String NAME = 'show_steps'
    static final String TITLE = 'title'
    static final String STEPS = 'steps'
    static final String HELP_URL = 'helpUrl'
    static final String CAN_DO_FOR_USER = 'canDoForUser'

    static final int MAX_STEPS = 10
    static final int MAX_STEP_CHARS = 400
    static final int MAX_TITLE_CHARS = 120
    static final int MAX_URL_CHARS = 2000

    static final String NOT_A_HELP_PAGE = 'The helpUrl is not a page of the onCourse help docs. Give the URL of a ' +
            'passage search_help_docs returned, or "" if no passage matches.'

    private final HelpDocsSearchService searchService

    @Inject
    ShowStepsTool(HelpDocsSearchService searchService) {
        this.searchService = searchService
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Shows numbered steps of how the user can do something in onCourse themselves, as a card under your reply, with the \
help page to read more. Use it for how-to questions, after search_help_docs: base the steps on its passages and use \
their exact menu, screen, field and button names. Fill the steps in with the user's own records where you know them, \
e.g. the class code and date, and call link_to_record for those records so the user can open them. Each step is one \
short sentence of plain text, without its number, markdown or URLs.
helpUrl is the URL of the passage the steps come from, or "" if none matches. It shows as "Read more" with the page's \
title. Don't repeat the steps or the URL in your reply: introduce them in one sentence. For a warning of what else \
happens, e.g. who gets notified, call check_side_effects when it covers the action and state only what it returns; \
otherwise don't give numbers or say who is notified. If the result says docsAvailable is false, also tell the user you couldn't check the steps against \
the help docs of their onCourse release.
canDoForUser is true only if you could do it for the user yourself with one of your tools, e.g. prefill_screen has \
the screen for it: the card then offers "Do it for me". It is false for anything you can only explain, e.g. opening \
a screen, changing settings or preferences, or creating, changing or deleting a record no tool of yours prefills or \
proposes. Judge it only by what your tools can do, also while Guidance only is on: the card itself doesn't offer \
it then.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (TITLE)   : [type: 'string', description: 'What the steps do, a few words, e.g. "Cancel a class"'] as Map<String, Object>,
                (STEPS)   : [type       : 'array',
                             description: "The steps in order, from 1 to ${MAX_STEPS}, each one short sentence".toString(),
                             items      : [type: 'string'] as Map<String, Object>] as Map<String, Object>,
                (HELP_URL): [type: 'string', description: 'URL of the help page from search_help_docs, or "" if none matches'] as Map<String, Object>,
                (CAN_DO_FOR_USER): [type: 'boolean', description: 'true only if one of your tools could do it for the user, so the card offers "Do it for me"'] as Map<String, Object>,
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
        String title = text(input.get(TITLE))
        if (!title) {
            return 'Give the title: what the steps do, e.g. "Cancel a class".'
        }
        if (title.length() > MAX_TITLE_CHARS) {
            return "The title is too long, at most ${MAX_TITLE_CHARS} characters.".toString()
        }
        Object steps = input.get(STEPS)
        if (!(steps instanceof List) || (steps as List).empty) {
            return 'Give the steps: a list of short sentences, in order.'
        }
        List list = steps as List
        if (list.size() > MAX_STEPS) {
            return "Give at most ${MAX_STEPS} steps: join or leave out the obvious ones.".toString()
        }
        if (list.any { !text(it) }) {
            return 'Each step must be a sentence of text.'
        }
        if (list.any { text(it).length() > MAX_STEP_CHARS }) {
            return "A step is too long. Keep each step at most ${MAX_STEP_CHARS} characters.".toString()
        }
        // shown as plain text: links go in helpUrl and link_to_record, never in the text
        if (([title] + list).any { hasUrl(text(it)) }) {
            return 'Write the title and the steps without URLs: give the help page as helpUrl, and link records with link_to_record.'
        }
        if (([title] + list).any { hasMarkdown(text(it)) }) {
            return 'Write the title and the steps as plain text, without markdown.'
        }
        Object url = input.get(HELP_URL)
        if (url != null && !(url instanceof String)) {
            return 'The helpUrl must be the URL of a help page, or "".'
        }
        if (url && (url as String).length() > MAX_URL_CHARS) {
            return NOT_A_HELP_PAGE
        }
        // absent for a refusal, which shares these checks and never offers to do it
        Object canDoForUser = input.get(CAN_DO_FOR_USER)
        if (canDoForUser != null && !(canDoForUser instanceof Boolean)) {
            return 'canDoForUser must be true or false.'
        }
        return null
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    /**
     * @return the steps card and what the model is told about it
     * @throws AssistantToolException if the help URL isn't a page of the help docs index
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        String title = text(input.get(TITLE))
        List<String> steps = (input.get(STEPS) as List).collect { Object it -> withoutListMark(text(it)) }
        String helpUrl = text(input.get(HELP_URL))
        boolean canDoForUser = Boolean.TRUE == input.get(CAN_DO_FOR_USER)

        HelpDocsIndex index = searchService.index()
        if (index == null) {
            String release = searchService.release
            AssistantCard card = AssistantCard.forSteps(title, steps, null, null, release, false, canDoForUser)
            return new AssistantLink(card, [
                    shown        : "steps card with ${steps.size()} steps".toString(),
                    docsAvailable: false,
                    message      : "No onCourse help docs are indexed for release ${release}. The card says the steps weren't checked against them; tell the user too.".toString(),
            ] as Map<String, Object>)
        }
        HelpPage page = null
        if (helpUrl) {
            page = helpPage(index, helpUrl)
            if (page == null) {
                throw new AssistantToolException(NOT_A_HELP_PAGE)
            }
        }
        AssistantCard card = AssistantCard.forSteps(title, steps, page?.url, page?.title, index.release, true, canDoForUser)
        Map<String, Object> result = [
                shown        : "steps card with ${steps.size()} steps".toString(),
                docsAvailable: true,
        ] as Map<String, Object>
        result.readMore = page ? page.title : 'no help page'
        return new AssistantLink(card, result)
    }

    static class HelpPage {
        final String url
        final String title

        HelpPage(String url, String title) {
            this.url = url
            this.title = title
        }
    }

    /**
     * Finds the help page of the URL in the index: a passage's own URL (with its section), or the page a passage is on.
     * Only https pages count, as the client opens them in a new tab.
     *
     * @return the page with the URL and title from the index, or null if the URL isn't a page of the index
     */
    static HelpPage helpPage(HelpDocsIndex index, String url) {
        HelpDocsChunk exact = index.chunks.find { HelpDocsChunk it -> it.url == url }
        if (exact != null) {
            return https(exact.url) ? new HelpPage(exact.url, exact.section ? "${exact.title}: ${exact.section}".toString() : exact.title) : null
        }
        String page = withoutFragment(url)
        HelpDocsChunk onPage = index.chunks.find { HelpDocsChunk it -> it.url && withoutFragment(it.url) == page }
        return onPage != null && https(page) ? new HelpPage(page, onPage.title) : null
    }

    private static boolean https(String url) {
        return url != null && url.toLowerCase(Locale.ROOT).startsWith('https://')
    }

    private static String withoutFragment(String url) {
        int hash = url.indexOf('#')
        return hash < 0 ? url : url.substring(0, hash)
    }

    static boolean hasUrl(String text) {
        return text ==~ /(?is).*(\b[a-z][a-z0-9+.-]*:\/\/|\bwww\.).*/
    }

    /**
     * @return true for markdown the client would show as it is: bold or code marks, links and headings. A number or
     * bullet a step starts with isn't refused, {@link #withoutListMark} drops it
     */
    static boolean hasMarkdown(String text) {
        return text.contains('**') || text.contains('`') || text ==~ /(?s).*\]\(.*/ || text ==~ /(?s)\s*#{1,6}\s.*/
    }

    /**
     * @return the step without the number or bullet it starts with, as the card numbers the steps itself
     */
    static String withoutListMark(String step) {
        String plain = step.replaceFirst(/^(\d+[.)]|[-*+•])\s+/, '').trim()
        return plain ?: step
    }

    private static String text(Object value) {
        return value instanceof String ? (value as String).trim() : null
    }
}
