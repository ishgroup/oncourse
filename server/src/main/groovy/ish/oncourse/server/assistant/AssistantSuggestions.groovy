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
     * unfinished block at the end, e.g. of a reply cut short, is taken out too and gives none. The reply text keeps
     * everything else as it was.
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
        while (true) {
            int open = reply.indexOf(OPEN_TAG, from)
            if (open < 0) {
                text.append(reply, from, reply.length())
                break
            }
            text.append(reply, from, open)
            int close = reply.indexOf(CLOSE_TAG, open + OPEN_TAG.length())
            if (close < 0) {
                // unfinished: the rest of the reply is the block
                break
            }
            last = reply.substring(open + OPEN_TAG.length(), close)
            from = close + CLOSE_TAG.length()
        }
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
        for (String part : block.split(/\|/)) {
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
