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
 * with) negated by the word right before it, e.g. "don't copy the tutors". An exclusion cue is negated by any of the
 * three words before it, within the clause: "don't leave out the tutors" keeps them. An inclusion verb with no
 * negator right before it keeps the parts ("don't forget to copy the tutors", "no keep the tutors"), and "why not"
 * isn't a negator ("why not keep the tutors"). A comma right after a cue ends it ("No, the tutors stay"). "except"
 * after a leave-out cue keeps the parts after it ("leave out everything except the tutors"). Phrasings outside this list, e.g. "everything but the tutors", aren't taken.
 * Across the conversation the user's last mention of a part decides: "without tutors", then "actually keep the
 * tutors", keeps them.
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
                                                 "didn't", "can't", 'without', 'nothing'] as Set<String>
    // after a leave-out cue in the sentence, e.g. "leave out everything except the tutors", keeps the parts after it
    private static final String EXCEPT = 'except'
    // a short answer, e.g. "No, keep them", rather than a request about what follows "except"
    private static final Set<String> ANSWER_CUES = ['no', 'not'] as Set<String>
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
        // whether a cue earlier in the sentence asked to leave parts out
        boolean leaving = false
        // whether a part came after the latest cue, so that a comma continues its list
        boolean partSinceCue = false
        int i = 0
        while (i < words.size()) {
            String word = words[i]
            List<Object> name = nameAt(words, i)
            if (name != null) {
                if (mode != null && name[1] == part) {
                    last = mode
                }
                partSinceCue = true
                i += (name[0] as List).size()
                continue
            }
            if (word in GAP_WORDS && (word != ',' || partSinceCue)) {
                i++
                continue
            }
            mode = null
            partSinceCue = false
            if (word in LEAVE_WORDS) {
                // "leave out the tutors", or "leave the tutors out"
                if (i + 1 < words.size() && words[i + 1] in OUT_WORDS) {
                    mode = negated(words, i) ? KEEP : LEAVE
                    leaving = leaving || mode == LEAVE
                    i += 2
                    continue
                }
                int end = afterParts(words, i + 1)
                if (end > i + 1 && end < words.size() && words[end] in OUT_WORDS) {
                    String leave = negated(words, i) ? KEEP : LEAVE
                    leaving = leaving || leave == LEAVE
                    if (partsBetween(words, i + 1, end).contains(part)) {
                        last = leave
                    }
                    i = end + 1
                    continue
                }
            } else if (word == EXCEPT && leaving) {
                mode = KEEP
            } else if (word in EXCLUSION_CUES) {
                mode = negated(words, i) ? KEEP : LEAVE
                leaving = leaving || (mode == LEAVE && !(word in ANSWER_CUES))
            } else if (word in INCLUSION_CUES) {
                // "don't copy the tutors" leaves them out, "don't forget to copy the tutors" keeps them
                mode = negatedRightBefore(words, i) ? LEAVE : KEEP
                leaving = leaving || mode == LEAVE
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
            if (isNegator(words, j)) {
                return true
            }
        }
        return false
    }

    /**
     * @return true if the word right before the cue is a negator, e.g. "don't copy", other than "no" ("no keep them"
     * answers no to something else)
     */
    private static boolean negatedRightBefore(List<String> words, int cue) {
        return cue > 0 && words[cue - 1] != 'no' && isNegator(words, cue - 1)
    }

    // "why not keep the tutors" suggests keeping them
    private static boolean isNegator(List<String> words, int index) {
        return words[index] in NEGATORS && !(index > 0 && words[index - 1] == 'why')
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
