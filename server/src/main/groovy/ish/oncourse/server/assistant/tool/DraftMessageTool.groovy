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
import ish.oncourse.server.PreferenceController

import javax.ws.rs.HttpMethod
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Shows a message the model drafted, e.g. to the students of a class, as a draft card under the reply with a Copy
 * button. It never sends anything, reads no records and opens no screen: the user copies the draft and sends it
 * themselves in onCourse, checked by their own permissions. While the college doesn't allow the assistant to read
 * student data, a draft with an email address or phone number is refused, so the model rewrites it with placeholders.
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
            'so the draft must not hold email addresses, phone numbers or other personal details. Rewrite it with ' +
            'placeholders such as [first name] for the user to fill in.'

    private static final Pattern EMAIL = Pattern.compile('[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+')

    /**
     * Where a phone number may start, and the run of digits it starts, with spaces, dots, dashes and brackets between
     * them: a leading +, e.g. +61 2 9999 0000, a leading 0, e.g. 0412 345 678 or (02) 9999 0000, or 13, 1300 or 1800.
     * Digits that run on from a word, an amount, a decimal or a date, e.g. HLTAID011-04, $0.50, 195.00 or 04/12/2026,
     * don't start one. {@link #hasContactDetails} counts the digits of each run.
     */
    private static final Pattern PHONE = Pattern.compile('(?<![\\w$.,/+:-])(?:\\+\\d|\\(?0|1[38]00|13)[\\d ().-]*\\d')

    // a date with dots, dashes or slashes, e.g. 04.12.2026, whose digits would run on into a time
    private static final Pattern DATE = Pattern.compile('\\b\\d{1,2}([./-])\\d{1,2}\\1\\d{2,4}\\b')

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
        Matcher phone = PHONE.matcher(DATE.matcher(text).replaceAll('date'))
        // every place a number may start, also inside a longer run, e.g. 13 0412 345 678
        int from = 0
        while (phone.find(from)) {
            String run = phone.group()
            int digits = run.replaceAll('\\D', '').length()
            // the run is at least a phone number: trailing digits, e.g. "0412 345 678 2 days", don't hide it
            if (run.startsWith('+') ? digits >= 8 : run.startsWith('13') && !(run ==~ /1[38]00.*/) ? digits >= 6 : digits >= 10) {
                return true
            }
            from = phone.start() + 1
        }
        return false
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
