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

import groovy.transform.CompileStatic

import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * The next steps the AI model suggests at the end of its reply, in a block such as
 * {@code <suggestions>Show the class|Check its conflicts</suggestions>}. They are shown as chips under the reply, and
 * a chip only sends its text as the user's next message, so they are model output like the reply itself: never trusted
 * to do anything else.
 */
@CompileStatic
class AssistantSuggestions {

    static final String OPEN_TAG = '<suggestions>'
    static final String CLOSE_TAG = '</suggestions>'
    static final String SEPARATOR = '|'

    static final int MAX_SUGGESTIONS = 3
    static final int MAX_LENGTH = 80

    // what an unfinished block may hold: the longest suggestions with their separators, and some room
    private static final int UNFINISHED_MAX = 2 * MAX_SUGGESTIONS * (MAX_LENGTH + 1)

    // markup and links aren't for a message the user sends
    private static final List<String> FORBIDDEN = ['<', '>', '`', '[', ']', '{', '}', '*', 'http://', 'https://', 'www.']

    /**
     * A reply without its suggestions block, and the valid suggestions from it.
     */
    static class Parsed {
        final String text
        final List<String> suggestions

        Parsed(String text, List<String> suggestions) {
            this.text = text
            this.suggestions = Collections.unmodifiableList(new ArrayList<String>(suggestions))
        }
    }

    /**
     * A complete block: one closed on the line it opens on, wherever it is, or one that starts a line and closes on a
     * later one (e.g. a suggestion per line) with no blank line and no other opening tag before it closes. A literal tag
     * in the prose, e.g. explaining the format, isn't one: it doesn't start a line and nothing closes it on its line, or
     * the next tag that starts a line opens the real block
     */
    private static final Pattern BLOCK = Pattern.compile(
            '<suggestions>([^\\n]*?)</suggestions>' +
                    '|(?:(?<=\\n)|^)[ \\t]*<suggestions>((?:(?!<suggestions>|\\n[ \\t]*\\n).)*?)</suggestions>',
            Pattern.DOTALL)

    /**
     * An unfinished block, e.g. of a reply cut short: a tag that starts a line, with nothing closing it up to the end.
     * It is as short as the suggestions are, with no blank line and no other tag in it: a literal tag before more prose
     * isn't one
     */
    private static final Pattern UNFINISHED = Pattern.compile(
            '(?:^|\\n)[ \\t]*<suggestions>(?:(?!</?suggestions>|\\n[ \\t]*\\n).){0,' + UNFINISHED_MAX + '}$',
            Pattern.DOTALL)

    /**
     * Takes the suggestions blocks out of the model's reply. The suggestions come from the last complete block; an
     * unfinished block at the end is taken out too and gives none. Anything else, a literal tag in the prose included,
     * stays in the reply text as it was.
     *
     * @param reply the model's reply
     * @return the reply without the blocks, and at most {@link #MAX_SUGGESTIONS} valid suggestions; none when the
     * reply has no complete block
     */
    static Parsed parse(String reply) {
        if (reply == null || !reply.contains(OPEN_TAG)) {
            return new Parsed(reply, [])
        }
        StringBuilder text = new StringBuilder()
        String last = null
        int from = 0
        Matcher block = BLOCK.matcher(reply)
        while (block.find()) {
            text.append(reply, from, block.start())
            last = block.group(1) != null ? block.group(1) : block.group(2)
            from = block.end()
        }
        String rest = reply.substring(from)
        Matcher unfinished = UNFINISHED.matcher(rest)
        text.append(unfinished.find() ? rest.substring(0, unfinished.start()) : rest)
        return new Parsed(text.toString().stripTrailing(), validate(last))
    }

    /**
     * @param block what is between the tags of a block, or null
     * @return the valid suggestions of the block, in its order: trimmed, without blank, too long, duplicate or
     * multi-line ones (any control character) and ones with markup or links, at most {@link #MAX_SUGGESTIONS}
     */
    static List<String> validate(String block) {
        List<String> valid = []
        if (block == null) {
            return valid
        }
        Set<String> seen = new HashSet<>()
        // the model may also write a suggestion per line
        for (String part : block.split(/[|\n]/)) {
            String suggestion = part.trim()
            if (!suggestion || suggestion.length() > MAX_LENGTH
                    || suggestion.chars().anyMatch { int c -> Character.isISOControl(c) }
                    || FORBIDDEN.any { String it -> suggestion.toLowerCase().contains(it) }) {
                continue
            }
            if (seen.add(suggestion.toLowerCase())) {
                valid.add(suggestion)
                if (valid.size() == MAX_SUGGESTIONS) {
                    break
                }
            }
        }
        return valid
    }

    /**
     * The reply as the model gets it back in the conversation, with its suggestions block, so that the model sees it
     * wrote one and keeps writing them. The same reply always gives the same text, for the prompt cache.
     *
     * @param text the reply without the block
     * @param suggestions the valid suggestions of the reply
     */
    static String render(String text, List<String> suggestions) {
        return suggestions ? "${text}\n\n${OPEN_TAG}${suggestions.join(SEPARATOR)}${CLOSE_TAG}".toString() : text
    }
}
