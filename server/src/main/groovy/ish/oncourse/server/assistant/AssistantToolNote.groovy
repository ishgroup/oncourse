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
 * The note that tells the AI model which tools ran for its earlier answer, such as
 * {@code <tools_run>count_records, prefill_screen</tools_run>}, as the conversation doesn't keep the tool calls. The
 * server writes it from the calls it ran, before the user's next message to the model. It has only the names of the
 * tools: never their input or results, which may hold personal data. One the model writes itself says nothing, and is
 * taken out of its reply.
 */
@CompileStatic
class AssistantToolNote {

    static final String OPEN_TAG = '<tools_run>'
    static final String CLOSE_TAG = '</tools_run>'

    /**
     * @param toolsRun names of the tools that ran for the answer
     * @return the note to put before the user's message, empty when no tool ran
     */
    static String render(List<String> toolsRun) {
        return toolsRun ? "${OPEN_TAG}${toolsRun.join(', ')}${CLOSE_TAG}\n\n".toString() : ''
    }

    /**
     * Takes every note, and every tag of one, out of the model's reply. An opening tag that isn't closed within its
     * paragraph goes with the rest of its line. The tags are found with plain string search, as those of
     * {@link AssistantSuggestions} are.
     *
     * @return the reply without the notes; the same text when it has none
     */
    static String strip(String reply) {
        String text = reply
        // again from the start each time: taking a tag out may join the parts of another
        while (text != null && (text.contains(OPEN_TAG) || text.contains(CLOSE_TAG))) {
            int start = text.indexOf(OPEN_TAG)
            int close = text.indexOf(CLOSE_TAG, Math.max(start, 0))
            int end
            if (start < 0) {
                start = close
                end = close + CLOSE_TAG.length()
            } else if (close >= 0 && !text.substring(start, close).contains('\n\n')) {
                end = close + CLOSE_TAG.length()
            } else {
                int lineEnd = text.indexOf('\n', start)
                end = lineEnd < 0 ? text.length() : lineEnd
            }
            text = (text.substring(0, start) + text.substring(end)).trim()
        }
        return text
    }
}
