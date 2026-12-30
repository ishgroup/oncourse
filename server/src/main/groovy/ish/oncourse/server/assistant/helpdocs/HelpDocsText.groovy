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

package ish.oncourse.server.assistant.helpdocs

import groovy.transform.CompileStatic

/**
 * Splits text into the keyword terms of the help-docs search: lower case words and numbers without common English
 * words, cut to a rough stem so that "cancelled", "cancelling" and "cancel" match.
 */
@CompileStatic
class HelpDocsText {

    static final Set<String> STOP_WORDS = ([
            'a', 'about', 'after', 'all', 'also', 'an', 'and', 'any', 'are', 'as', 'at', 'be', 'been', 'before', 'but',
            'by', 'can', 'could', 'do', 'does', 'for', 'from', 'get', 'has', 'have', 'how', 'i', 'if', 'in', 'into',
            'is', 'it', 'its', 'me', 'my', 'no', 'not', 'of', 'on', 'one', 'or', 'our', 'so', 'some', 'than', 'that',
            'the', 'their', 'them', 'then', 'there', 'these', 'they', 'this', 'those', 'to', 'up', 'use', 'was', 'we',
            'were', 'what', 'when', 'where', 'which', 'who', 'why', 'will', 'with', 'would', 'you', 'your',
    ] as Set<String>).asImmutable()

    private static final String VOWELS = 'aeiouy'

    /**
     * @return the terms of the text in order, with repeats
     */
    static List<String> terms(String text) {
        List<String> terms = new ArrayList<>()
        if (!text) {
            return terms
        }
        for (String word : text.toLowerCase(Locale.ROOT).split(/[^\p{L}\p{N}]+/)) {
            if (word.length() < 2 || STOP_WORDS.contains(word)) {
                continue
            }
            terms.add(stem(word))
        }
        return terms
    }

    /**
     * A light stemmer: plural, -ing and -ed endings, then a doubled final consonant. It only has to treat the docs and
     * the query the same way.
     */
    static String stem(String word) {
        String w = word
        if (w ==~ /\p{N}+/) {
            return w
        }
        if (w.endsWith('sses')) {
            w = w.substring(0, w.length() - 2)
        } else if (w.endsWith('ies') && w.length() > 4) {
            w = w.substring(0, w.length() - 3) + 'y'
        } else if (w.endsWith('s') && !w.endsWith('ss') && !w.endsWith('us') && w.length() > 3) {
            w = w.substring(0, w.length() - 1)
        }
        if (w.endsWith('ing') && w.length() > 5) {
            w = w.substring(0, w.length() - 3)
        } else if (w.endsWith('ed') && w.length() > 4) {
            w = w.substring(0, w.length() - 2)
        }
        int n = w.length()
        if (n > 3 && w.charAt(n - 1) == w.charAt(n - 2) && VOWELS.indexOf((int) w.charAt(n - 1)) < 0
                && w.charAt(n - 1) != ('s' as char)) {
            w = w.substring(0, n - 1)
        }
        return w
    }
}
