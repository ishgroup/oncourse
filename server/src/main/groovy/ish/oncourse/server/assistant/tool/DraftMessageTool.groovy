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

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.Phonenumber
import com.google.inject.Inject
import groovy.transform.CompileStatic
import ish.oncourse.server.PreferenceController

import javax.ws.rs.HttpMethod
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Shows a message the model drafted, e.g. to the students of a class, as a draft card under the reply with a Copy
 * button. It never sends anything, reads no records and opens no screen: the user copies the draft and sends it
 * themselves in onCourse, checked by their own permissions. While the college doesn't allow the assistant to read
 * student data, a draft with an email address or phone number is refused, so the model rewrites it with placeholders.
 * <p>
 * The phone check is privacy-first by design: a number it misses could put a student's contact details in a message,
 * while a false positive only makes the model rewrite the draft with a placeholder. So besides the numbers
 * libphonenumber finds, any 6 to 15 digits of a run of digits that make a valid number count, e.g. "0412 345 678 2 days"
 * or a date that reads as a 13 number, also right after a word, e.g. "Mob0412 345 678". A run that starts with + counts
 * when its length is possible for the country code, as some valid numbers aren't in libphonenumber's metadata. Every
 * run is scanned in full, so padding can't hide a number; the drafts' length limits bound the work.
 */
@CompileStatic
class DraftMessageTool implements AssistantTool {

    static final String NAME = 'draft_message'
    static final String RECIPIENTS = 'recipients'
    static final String SUBJECT = 'subject'
    static final String BODY = 'body'

    static final int MAX_RECIPIENTS_CHARS = 200
    static final int MAX_SUBJECT_CHARS = 200
    static final int MAX_BODY_CHARS = 3000

    static final String PERSONAL_DATA_REFUSED = "This college doesn't allow the onCourse Assistant to use student data, " +
            'so the draft must not hold phone numbers, email addresses or other personal details. Rewrite it with ' +
            'placeholders such as [phone], [email] and [first name] for the user to fill in. Long numbers that could be ' +
            'phone numbers, e.g. references, count too: write them as placeholders as well.'

    // a domain of labels without empty ones, ending in a dot and a top level domain of 2 or more letters; character
    // classes, not repeated groups, so that a long text doesn't overflow the stack
    private static final Pattern EMAIL = Pattern.compile(
            '[A-Za-z0-9._%+-]+@(?![A-Za-z0-9.-]*\\.\\.)[A-Za-z0-9][A-Za-z0-9.-]*\\.[A-Za-z]{2,}')

    // phone numbers as written in Australia, and international ones with their country code
    private static final String REGION = 'AU'

    // a run of digits joined by spaces, dots, dashes, slashes or brackets, with an optional leading + or (. A character
    // class, not a repeated group, so that a long run doesn't overflow the stack
    private static final Pattern DIGIT_RUN = Pattern.compile('\\+?\\(?\\d[\\d ./()-]*+')
    static final int MIN_DIGITS = 6
    static final int MAX_DIGITS = 15

    private final PreferenceController preferenceController

    @Inject
    DraftMessageTool(PreferenceController preferenceController) {
        this.preferenceController = preferenceController
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Shows a message you drafted as a card under your reply, with a Copy button: the user copies it and sends it \
themselves in onCourse. It never sends anything and never opens the send message window. Use it whenever you are \
asked to email, SMS or message students, tutors or anyone. recipients says who it is for in words, e.g. "Students \
enrolled in HLTAID011-04"; subject is "" for an SMS; body is plain text. Unless student data is allowed, never put \
personal details of students or contacts in it: use placeholders such as [first name]. In your reply, say that \
nothing was sent and the user can copy the draft; don't repeat it.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (RECIPIENTS): [type: 'string', description: 'Who the message is for, in words'] as Map<String, Object>,
                (SUBJECT)   : [type: 'string', description: 'Subject of an email, or "" for none'] as Map<String, Object>,
                (BODY)      : [type: 'string', description: 'The message, plain text'] as Map<String, Object>,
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
        String recipients = text(input.get(RECIPIENTS))
        if (!recipients) {
            return 'Give the recipients: who the message is for, in words.'
        }
        if (recipients.length() > MAX_RECIPIENTS_CHARS) {
            return "The recipients are too long, at most ${MAX_RECIPIENTS_CHARS} characters.".toString()
        }
        Object subject = input.get(SUBJECT)
        if (subject != null && !(subject instanceof String)) {
            return 'The subject must be text, or "".'
        }
        if (subject && text(subject).length() > MAX_SUBJECT_CHARS) {
            return "The subject is too long, at most ${MAX_SUBJECT_CHARS} characters.".toString()
        }
        String body = text(input.get(BODY))
        if (!body) {
            return 'Give the body: the text of the message.'
        }
        if (body.length() > MAX_BODY_CHARS) {
            return "The body is too long, at most ${MAX_BODY_CHARS} characters.".toString()
        }
        if ([recipients, text(subject), body].any { String it -> it && ShowStepsTool.hasMarkdown(it) }) {
            return 'Write the draft as plain text, without markdown.'
        }
        if (!preferenceController.assistantStudentDataAllowed
                && [recipients, text(subject), body].any { String it -> it && hasContactDetails(it) }) {
            return PERSONAL_DATA_REFUSED
        }
        return null
    }

    /**
     * @return true if the text has an email address or a phone number
     */
    static boolean hasContactDetails(String text) {
        if (EMAIL.matcher(text).find()) {
            return true
        }
        PhoneNumberUtil phones = PhoneNumberUtil.instance
        if (phones.findNumbers(text, REGION, PhoneNumberUtil.Leniency.VALID, Long.MAX_VALUE).iterator().hasNext()) {
            return true
        }
        // privacy-first: a valid number inside a longer run of digits counts too, see the class comment
        // each window is checked once, e.g. in a long run of the same digits
        Set<String> checked = new HashSet<String>()
        Matcher run = DIGIT_RUN.matcher(text)
        while (run.find()) {
            boolean international = run.group().startsWith('+')
            String digits = run.group().replaceAll('\\D', '')
            for (int start = 0; start < digits.length(); start++) {
                for (int length = MIN_DIGITS; length <= MAX_DIGITS && start + length <= digits.length(); length++) {
                    String window = (international && start == 0 ? '+' : '') + digits.substring(start, start + length)
                    if (checked.add(window) && isPhoneNumber(phones, window)) {
                        return true
                    }
                }
            }
        }
        return false
    }

    /**
     * @return true if the digits make a valid number, or, starting with + and a country code, a number of a possible
     * length for that country
     */
    private static boolean isPhoneNumber(PhoneNumberUtil phones, String number) {
        try {
            Phonenumber.PhoneNumber parsed = phones.parse(number, REGION)
            return number.startsWith('+') ? phones.isPossibleNumber(parsed) : phones.isValidNumber(parsed)
        } catch (NumberParseException ignored) {
            return false
        }
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    /**
     * @return the draft card and what the model is told about it, without the draft
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        String subject = text(input.get(SUBJECT))
        AssistantCard card = AssistantCard.forDraft(text(input.get(RECIPIENTS)), subject ?: null, text(input.get(BODY)))
        return new AssistantLink(card, [
                shown: 'draft card with a Copy button. Nothing was sent: the user copies it and sends it themselves.',
                sent : false,
        ] as Map<String, Object>)
    }

    private static String text(Object value) {
        return value instanceof String ? (value as String).trim() : null
    }
}
