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

import groovy.transform.CompileStatic

/**
 * Tells whether the user asked to leave a part of the classes out of their copies, e.g. "without the tutors", for
 * {@link PrefillDuplicateClassesTool}: only what the user asked for is unticked in the Duplicate dialog (L-06). Strict by
 * design: a wrong refusal costs the model one more call with nothing left out, a wrong consent drops the part from
 * every copy.
 * <p>
 * The text is read sentence by sentence, word by word (no regular expression scans it, so a long pasted text costs
 * one pass). A part counts as left out when a cue comes before it in the same sentence, with only articles, commas,
 * "and", "or" and other parts between: an exclusion cue (without, except, excluding, skip, omit, drop, remove, minus,
 * no, not, leave out, "leave the tutors out") not negated, or an inclusion verb (copy, include, keep, bring, retain,
 * with) negated, e.g. "don't copy the tutors". A negator is one of the three words before the cue, within the clause:
 * "don't leave out the tutors" keeps them. Phrasings outside this list, e.g. "everything but the tutors", aren't
 * taken. Across the conversation the user's last mention of a part decides: "without tutors", then "actually keep
 * the tutors", keeps them.
 */
@CompileStatic
final class LeaveOutRequest {

    static final String LEAVE = 'leave'
    static final String KEEP = 'keep'

    /**
     * How the user may name each part of {@link PrefillDuplicateClassesTool#OPTIONS}, as whole words
     */
    static final Map<String, List<String>> PART_NAMES = [
            'tutors'                : ['tutors', 'tutor'],
            'tutor roster overrides': ['tutor roster overrides', 'tutor roster override', 'roster overrides',
                                       'roster override', 'rosters', 'roster'],
            'sites and rooms'       : ['sites and rooms', 'site and room', 'sites', 'site', 'rooms', 'room', 'venues', 'venue'],
            'budget'                : ['budgets', 'budget', 'costs', 'cost'],
            'training plan'         : ['training plans', 'training plan'],
            'discounts'             : ['discounts', 'discount'],
            'VET fields'            : ['vet fields', 'vet data', 'vet'],
            'assessment tasks'      : ['assessment tasks', 'assessment task', 'assessments', 'assessment'],
            'class notes'           : ['class notes', 'class note', 'notes', 'note'],
    ].asImmutable()

    private static final Set<String> EXCLUSION_CUES = ['without', 'except', 'excluding', 'exclude', 'skip', 'skipping',
                                                       'omit', 'omitting', 'drop', 'dropping', 'remove', 'removing',
                                                       'minus', 'no', 'not'] as Set<String>
    private static final Set<String> INCLUSION_CUES = ['copy', 'copying', 'include', 'including', 'keep', 'keeping',
                                                       'bring', 'retain', 'with'] as Set<String>
    private static final Set<String> LEAVE_WORDS = ['leave', 'leaving'] as Set<String>
    private static final Set<String> OUT_WORDS = ['out', 'off'] as Set<String>
    private static final Set<String> NEGATORS = ["don't", 'dont', 'not', 'never', 'no', "doesn't", "shouldn't", "won't",
                                                 "didn't", "can't", 'without'] as Set<String>
    // words that may come between a cue and the parts it applies to
    private static final Set<String> GAP_WORDS = [',', 'the', 'a', 'an', 'any', 'their', 'its', 'all', 'and', 'or',
                                                  'nor'] as Set<String>
    private static final int NEGATION_WINDOW = 3

    // every name of every part, as words, longest first, with its part
    private static final List<List<Object>> NAMES = names()

    private LeaveOutRequest() {
    }

    private static List<List<Object>> names() {
        List<List<Object>> names = new ArrayList<List<Object>>()
        PART_NAMES.each { String part, List<String> partNames ->
            partNames.each { String name -> names.add([name.split(' ').toList(), part] as List<Object>) }
        }
        // the longest first, e.g. "tutor roster overrides" before "tutors"
        names.sort { List<Object> it -> -(it[0] as List).size() }
        return names
    }

    /**
     * @param texts what the user wrote in the conversation, oldest first
     * @return true if the user's last mention of the part asks to leave it out
     */
    static boolean asked(List<String> texts, String part) {
        String last = null
        for (String text : texts) {
            String said = said(text, part)
            if (said != null) {
                last = said
            }
        }
        return last == LEAVE
    }

    /**
     * @return {@link #LEAVE} or {@link #KEEP} as the text's last mention of the part with a cue asks, or null when the
     * text doesn't say
     */
    static String said(String text, String part) {
        String last = null
        String normalised = (text ?: '').toLowerCase(Locale.ENGLISH).replace('\u2019', "'").replace('\u2018', "'")
        for (String sentence : normalised.split(/[.;:!?\n\r]+/)) {
            String inSentence = saidInSentence(tokens(sentence), part)
            if (inSentence != null) {
                last = inSentence
            }
        }
        return last
    }

    private static List<String> tokens(String sentence) {
        List<String> found = []
        java.util.regex.Matcher matcher = sentence =~ /[a-z0-9]+(?:'[a-z]+)?|,/
        while (matcher.find()) {
            found.add(matcher.group())
        }
        return found
    }

    private static String saidInSentence(List<String> words, String part) {
        String last = null
        // what the latest cue asks for the parts after it, while only gap words and parts follow it
        String mode = null
        int i = 0
        while (i < words.size()) {
            String word = words[i]
            List<Object> name = nameAt(words, i)
            if (name != null) {
                if (mode != null && name[1] == part) {
                    last = mode
                }
                i += (name[0] as List).size()
                continue
            }
            if (word in GAP_WORDS) {
                i++
                continue
            }
            mode = null
            if (word in LEAVE_WORDS) {
                // "leave out the tutors", or "leave the tutors out"
                if (i + 1 < words.size() && words[i + 1] in OUT_WORDS) {
                    mode = negated(words, i) ? KEEP : LEAVE
                    i += 2
                    continue
                }
                int end = afterParts(words, i + 1)
                if (end > i + 1 && end < words.size() && words[end] in OUT_WORDS) {
                    String leave = negated(words, i) ? KEEP : LEAVE
                    if (partsBetween(words, i + 1, end).contains(part)) {
                        last = leave
                    }
                    i = end + 1
                    continue
                }
            } else if (word in EXCLUSION_CUES) {
                mode = negated(words, i) ? KEEP : LEAVE
            } else if (word in INCLUSION_CUES) {
                mode = negated(words, i) ? LEAVE : KEEP
            }
            i++
        }
        return last
    }

    /**
     * @return true if a negator is one of the words before the cue, within its clause (not across a comma)
     */
    private static boolean negated(List<String> words, int cue) {
        for (int j = cue - 1; j >= 0 && j >= cue - NEGATION_WINDOW; j--) {
            if (words[j] == ',') {
                return false
            }
            if (words[j] in NEGATORS) {
                return true
            }
        }
        return false
    }

    /**
     * @return the index after the gap words and parts that start at the index
     */
    private static int afterParts(List<String> words, int start) {
        int i = start
        while (i < words.size()) {
            List<Object> name = nameAt(words, i)
            if (name != null) {
                i += (name[0] as List).size()
            } else if (words[i] in GAP_WORDS) {
                i++
            } else {
                break
            }
        }
        return i
    }

    private static Set<String> partsBetween(List<String> words, int start, int end) {
        Set<String> parts = new HashSet<String>()
        int i = start
        while (i < end) {
            List<Object> name = nameAt(words, i)
            if (name != null) {
                parts.add(name[1] as String)
                i += (name[0] as List).size()
            } else {
                i++
            }
        }
        return parts
    }

    /**
     * @return the longest name of a part that starts at the index, as [words, part], or null
     */
    private static List<Object> nameAt(List<String> words, int index) {
        return NAMES.find { List<Object> name ->
            List<String> nameWords = name[0] as List<String>
            index + nameWords.size() <= words.size() && words.subList(index, index + nameWords.size()) == nameWords
        }
    }
}
