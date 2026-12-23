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

    // what a block over several lines, or an unfinished one, may hold: the longest suggestions with their separators,
    // and some room
    private static final int BLOCK_MAX = 2 * MAX_SUGGESTIONS * (MAX_LENGTH + 1)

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
     * Takes the suggestions blocks out of the model's reply. The suggestions come from the last complete block; an
     * unfinished block at the end is taken out too and gives none. Anything else, a literal tag in the prose included,
     * stays in the reply text as it was.
     * <p>
     * A complete block is closed on the line it opens on, wherever it is, or starts a line and closes at the end of a
     * later one (e.g. a suggestion per line), as short as a block and with no blank line in it. Neither has another
     * opening tag in it, so a literal tag in the prose, e.g. explaining the format, never pairs with the closing tag of a
     * block after it. An unfinished block, e.g. of a reply cut short, is the last tag of the reply that starts a line,
     * with nothing closing it, as short as a block and with no blank line up to the end.
     * <p>
     * The tags are found with plain string search, not a regular expression: a reply of any length can't overflow the
     * stack.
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
        int open = reply.indexOf(OPEN_TAG)
        while (open >= 0) {
            int inside = open + OPEN_TAG.length()
            int next = reply.indexOf(OPEN_TAG, inside)
            int close = reply.indexOf(CLOSE_TAG, inside)
            if (close >= 0 && (next < 0 || close < next) && isBlock(reply, open, close)) {
                int start = startsLine(reply, open) ? lineStart(reply, open) : open
                text.append(reply, from, start)
                last = reply.substring(inside, close)
                from = close + CLOSE_TAG.length()
            }
            open = next
        }
        int unfinished = reply.lastIndexOf(OPEN_TAG)
        int end = reply.length()
        if (unfinished >= from && startsLine(reply, unfinished)
                && reply.indexOf(CLOSE_TAG, unfinished) < 0
                && end - unfinished - OPEN_TAG.length() <= BLOCK_MAX
                && !hasBlankLine(reply, unfinished, end)) {
            end = lineStart(reply, unfinished)
        }
        text.append(reply, from, end)
        return new Parsed(text.toString().stripTrailing(), validate(last))
    }

    // closed on its line, or starts a line and closes at the end of a later one, short and with no blank line
    private static boolean isBlock(String reply, int open, int close) {
        if (reply.indexOf('\n', open) < 0 || reply.indexOf('\n', open) > close) {
            return true
        }
        int after = close + CLOSE_TAG.length()
        int lineEnd = reply.indexOf('\n', after)
        return startsLine(reply, open) &&
                close - open - OPEN_TAG.length() <= BLOCK_MAX &&
                !hasBlankLine(reply, open, close) &&
                reply.substring(after, lineEnd < 0 ? reply.length() : lineEnd).trim().isEmpty()
    }

    // only spaces or tabs between the start of its line and the index
    private static boolean startsLine(String reply, int index) {
        int i = index - 1
        while (i >= 0 && (reply.charAt(i) == (char) ' ' || reply.charAt(i) == (char) '\t')) {
            i--
        }
        return i < 0 || reply.charAt(i) == (char) '\n'
    }

    private static int lineStart(String reply, int index) {
        return reply.lastIndexOf('\n', index - 1) + 1
    }

    // a line with nothing but spaces, tabs or a carriage return between the two indexes
    private static boolean hasBlankLine(String reply, int from, int to) {
        int newLine = reply.indexOf('\n', from)
        while (newLine >= 0 && newLine < to) {
            int i = newLine + 1
            // a Windows line break puts \r before the \n
            while (i < to && (reply.charAt(i) == (char) ' ' || reply.charAt(i) == (char) '\t'
                    || reply.charAt(i) == (char) '\r')) {
                i++
            }
            if (i < to && reply.charAt(i) == (char) '\n') {
                return true
            }
            newLine = reply.indexOf('\n', newLine + 1)
        }
        return false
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
