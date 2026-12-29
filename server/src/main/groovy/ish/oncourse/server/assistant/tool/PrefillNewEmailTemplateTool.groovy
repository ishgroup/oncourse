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
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.cayenne.EmailTemplate
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect

import javax.ws.rs.HttpMethod
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Opens the new email template screen (Automations > Message templates) prefilled with a template the AI model drafts:
 * its name, the records it is for, the subject and the body. The values travel on the card (see
 * {@link AssistantPrefillTool}). Nothing is saved: the user reviews the template, completes it and saves it.
 * <p>
 * onCourse renders a template's subject and bodies with Groovy's SimpleTemplateEngine: ${...}, $name and <% %> in them
 * run as Groovy code, with the server's full rights, whenever a message is sent. So a drafted subject or body may hold
 * no code at all: only plain text and the whole placeholders of {@link #PLACEHOLDERS} (and {@link #COMMON_PLACEHOLDERS}),
 * each a fixed property path that only reads a value. Anything else that the engine would evaluate is refused, rather
 * than escaped, so the user sees on the screen exactly the text that will be sent: any other $, <%, %> and backslashes
 * (which Groovy reads as Unicode escapes before it parses), and invisible or control characters (SST-264, F23).
 */
@CompileStatic
class PrefillNewEmailTemplateTool implements AssistantPrefillTool {

    static final String NAME = 'prefill_new_email_template'
    static final String SCREEN = 'new_email_template'
    static final String ROUTE = '/automation/email-template/new'

    static final String TEMPLATE_NAME = 'name'
    static final String ENTITY = 'entity'
    static final String SUBJECT = 'subject'
    static final String BODY = 'body'

    // the operation of the template screen's Save of a new template
    static final LinkOperation CREATE = new LinkOperation('/v1/list/entity/emailTemplate', HttpMethod.POST)

    // as the template screen checks a name on Save (AutomationApiService): at most 100 characters, no quotation marks
    static final int MAX_NAME_CHARS = 100
    static final int MAX_SUBJECT_CHARS = 200
    static final int MAX_BODY_CHARS = 5000
    static final int MAX_KEY_CODE_CHARS = 80
    static final String KEY_CODE_PREFIX = 'custom.'

    static final String TYPE = 'Email'

    /**
     * Placeholders every template may hold: the contact the message goes to, and the college's name.
     */
    static final List<String> COMMON_PLACEHOLDERS = [
            '${to.firstName}', '${to.lastName}', '${to.fullName}', '${preference.college.name}',
    ].asImmutable()

    /**
     * The records a drafted template may be for, each with the placeholders of its record it may hold besides
     * {@link #COMMON_PLACEHOLDERS}. Each is linked by {@link AssistantLinks}, so the user's view of it is checked, and
     * none is in a deny-listed area.
     */
    static final Map<String, List<String>> PLACEHOLDERS = Collections.unmodifiableMap([
            Contact    : Collections.<String>emptyList(),
            Enrolment  : ['${enrolment.courseClass.course.name}', '${enrolment.courseClass.course.code}',
                          '${enrolment.courseClass.uniqueCode}'].asImmutable(),
            CourseClass: ['${courseClass.course.name}', '${courseClass.course.code}', '${courseClass.uniqueCode}'].asImmutable(),
            Invoice    : ['${invoice.invoiceNumber}', '${invoice.amountOwing}'].asImmutable(),
            Lead       : Collections.<String>emptyList(),
    ] as LinkedHashMap<String, List<String>>)

    static final List<String> ENTITIES = new ArrayList<String>(PLACEHOLDERS.keySet()).asImmutable()

    // a placeholder, whole, as the engine would read it
    private static final Pattern PLACEHOLDER = ~/\$\{[^}]*}/
    // what the engine evaluates or Groovy unescapes, outside the placeholders allowed
    private static final Pattern CODE = ~/[\$\\]|<%|%>/

    private final ICayenneService cayenneService

    @Inject
    PrefillNewEmailTemplateTool(ICayenneService cayenneService) {
        this.cayenneService = cayenneService
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        String placeholders = PLACEHOLDERS.collect { Map.Entry<String, List<String>> it ->
            "${it.key}: ${(it.value + COMMON_PLACEHOLDERS).join(' ')}".toString()
        }.join('\n')
        return """\
Links to the new email template screen (Automations > Message templates) prefilled with a template you draft: a card \
under your reply that opens it when the user clicks it. Use it when the user asks you to create, write or set up an email template or \
message template. It never saves or sends anything: the user reviews the template, completes it and saves it. To \
write one message to people now, e.g. "email the students of HLTAID011-04", use draft_message instead. onCourse \
builds the link: never write URLs yourself. It is refused when the user's role can't create email templates.
name: the template's name, at most ${MAX_NAME_CHARS} characters, without quotation marks.
entity: the records the template is for, e.g. Enrolment for a message to students about their enrolment.
subject and body: plain text. The body may have paragraphs separated by blank lines. Where the message names the \
recipient or the record, use only these placeholders, exactly as written, for the template's entity; no other \$, \
\${...}, <% %> or backslashes, as templates run them as code. Write amounts and other values without a dollar sign.
${placeholders}""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (TEMPLATE_NAME): [type: 'string', description: 'The template name'] as Map<String, Object>,
                (ENTITY)       : [type: 'string', enum: ENTITIES, description: 'The records the template is for'] as Map<String, Object>,
                (SUBJECT)      : [type: 'string', description: 'The subject: plain text and the placeholders listed'] as Map<String, Object>,
                (BODY)         : [type: 'string', description: 'The body: plain text and the placeholders listed'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.LINK
    }

    /**
     * Not used: see {@link #operations}
     */
    @Override
    String getApiPath() {
        return CREATE.path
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

    /**
     * Checks the shape of all of the input, as the tool isn't strict, and the values that need no records. The
     * subject and body are checked for code in {@link #link}, whose error may quote them to the model as untrusted data.
     */
    @Override
    String invalidInput(Map<String, Object> input) {
        if (input == null) {
            return 'Give the name, entity, subject and body of the template.'
        }
        Object name = input.get(TEMPLATE_NAME)
        if (!(name instanceof String) || !(name as String).trim()) {
            return 'Give the template name, as text.'
        }
        String trimmed = (name as String).trim()
        if (trimmed.length() > MAX_NAME_CHARS || trimmed.contains('"') || trimmed.contains('\n') || AutomationBlocks.invisible(trimmed)) {
            return "The template name must be one line of plain text, at most ${MAX_NAME_CHARS} characters, without quotation marks.".toString()
        }
        if (entityOf(input) == null) {
            return "Give the records the template is for, one of ${ENTITIES.join(', ')}.".toString()
        }
        Object subject = input.get(SUBJECT)
        if (!(subject instanceof String) || !(subject as String).trim()) {
            return 'Give the subject, as text.'
        }
        if ((subject as String).trim().length() > MAX_SUBJECT_CHARS || (subject as String).trim().contains('\n')) {
            return "The subject must be one line, at most ${MAX_SUBJECT_CHARS} characters.".toString()
        }
        Object body = input.get(BODY)
        if (!(body instanceof String) || !(body as String).trim()) {
            return 'Give the body, as text.'
        }
        if ((body as String).trim().length() > MAX_BODY_CHARS) {
            return "The body can't be longer than ${MAX_BODY_CHARS} characters.".toString()
        }
        return null
    }

    /**
     * The template is the model's own draft, for the user to review: it holds no code, qualification, fee or policy
     * value to check against what the user wrote.
     */
    @Override
    String notGivenByUser(Map<String, Object> input, AssistantRequest request) {
        return null
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    /**
     * Creating an email template, and viewing the records it is for, as a template for records the user can't view
     * would show them their data once sent.
     */
    @Override
    List<LinkOperation> operations(Map<String, Object> input) {
        return [CREATE, AssistantLinks.view(entityOf(input), AssistantLinks.ANY_ID)]
    }

    @Override
    AssistantLink link(Map<String, Object> input) throws AssistantToolException {
        String name = (input.get(TEMPLATE_NAME) as String).trim()
        String entity = entityOf(input)
        String subject = (input.get(SUBJECT) as String).trim()
        String body = text(input.get(BODY) as String)
        String problem = codeProblem('subject', subject, entity) ?: codeProblem('body', body, entity)
        if (problem) {
            throw new AssistantToolException(problem)
        }
        ObjectContext context = cayenneService.newReadonlyContext
        if (ObjectSelect.query(EmailTemplate).where(EmailTemplate.NAME.eq(name)).selectFirst(context) != null) {
            throw new AssistantToolException('A message template with that name already exists, and names are unique. ' +
                    'Choose another name.')
        }
        Map<String, String> values = new LinkedHashMap<String, String>()
        values.put('name', name)
        values.put('keyCode', keyCode(name, context))
        values.put('entity', entity)
        values.put('type', TYPE)
        values.put('subject', subject)
        values.put('plainBody', body)
        // an email template needs its HTML body to be saved: the same text, escaped
        values.put('body', html(body))
        List<String> fields = ['name', 'keyCode', 'entity', 'subject', 'plainBody', 'body']
        AssistantCard card = new AssistantCard("Open a new email template: ${name}".toString(), ROUTE, SCREEN, null, null,
                fields, values)
        return new AssistantLink(card, [
                screen         : SCREEN,
                prefilledFields: fields,
                shown          : 'A link to the new email template screen, prefilled, is shown to the user under your ' +
                        'reply. Nothing is saved or sent until the user reviews and saves it. Mention it briefly; never ' +
                        'write its URL. ' + AssistantLinks.NOT_OPENED,
        ] as Map<String, Object>)
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        return link(input).result
    }

    /**
     * Whether the text holds anything the template engine would run beyond the placeholders allowed for the entity.
     *
     * @return what is wrong, for the model, or null if the text is plain with only allowed placeholders
     */
    static String codeProblem(String field, String text, String entity) {
        if (AutomationBlocks.invisible(text)) {
            return "The ${field} has invisible or control characters. Write plain text.".toString()
        }
        List<String> allowed = new ArrayList<String>(PLACEHOLDERS.get(entity) ?: Collections.<String>emptyList())
        allowed.addAll(COMMON_PLACEHOLDERS)
        Matcher placeholders = PLACEHOLDER.matcher(text)
        StringBuilder rest = new StringBuilder()
        int end = 0
        while (placeholders.find()) {
            if (!(placeholders.group() in allowed)) {
                return "The ${field} has the placeholder ${placeholders.group()}, which a ${entity} template can't hold. ".toString() +
                        "Use only these, exactly as written: ${allowed.join(' ')}.".toString()
            }
            rest.append(text, end, placeholders.start()).append(' ')
            end = placeholders.end()
        }
        rest.append(text, end, text.length())
        if (CODE.matcher(rest).find()) {
            return "The ${field} has \$, <%, %> or a backslash outside the placeholders allowed. Templates run them as ".toString() +
                    'code, so write plain text: amounts without a dollar sign, and no other placeholders.'
        }
        return null
    }

    /**
     * @return the body with its lines' trailing spaces and its blank lines at the start and end removed
     */
    private static String text(String body) {
        return body.replace('\r\n', '\n').split('\n', -1).collect { String it -> it.replaceAll(/\s+$/, '') }.join('\n').trim()
    }

    /**
     * The HTML body of a plain text body: each paragraph a p element, its line breaks br elements, the text escaped.
     * The placeholders allowed hold no character that is escaped.
     */
    static String html(String body) {
        return body.split(/\n{2,}/).collect { String paragraph ->
            '<p>' + escape(paragraph.trim()).replace('\n', '<br>\n') + '</p>'
        }.join('\n')
    }

    private static String escape(String text) {
        return text.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;').replace('"', '&quot;')
                .replace("'", '&#39;')
    }

    /**
     * @return a key code for the template, which the template screen requires: custom. and the name, unique
     */
    static String keyCode(String name, ObjectContext context) {
        String slug = name.toLowerCase().replaceAll(/[^a-z0-9]+/, '-').replaceAll(/^-+|-+$/, '') ?: 'template'
        String base = (KEY_CODE_PREFIX + slug).take(MAX_KEY_CODE_CHARS - 4)
        String keyCode = base
        for (int i = 2; ObjectSelect.query(EmailTemplate).where(EmailTemplate.KEY_CODE.eq(keyCode)).selectFirst(context) != null; i++) {
            keyCode = "${base}-${i}".toString()
        }
        return keyCode
    }

    /**
     * @return the entity as listed, matched ignoring case, or null if a drafted template can't be for it
     */
    static String entityOf(Map<String, Object> input) {
        Object entity = input?.get(ENTITY)
        return entity instanceof String ? ENTITIES.find { String it -> it.equalsIgnoreCase((entity as String).trim()) } : null
    }
}
