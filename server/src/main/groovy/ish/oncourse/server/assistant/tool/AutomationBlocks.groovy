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
import groovy.transform.EqualsAndHashCode

import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * The approved blocks an automation of the onCourse Assistant is built from: the query, message and report cards of
 * the Automations screen's script editor. The trigger isn't a block of the script: it is a field of the automation
 * (see {@link ProposeAutomationTool}).
 * <p>
 * The script body is rendered as the editor renders its cards (client-html
 * {@code containers/automation/containers/scripts/constants/index.ts}: getQueryTemplate, getMessageTemplate and
 * getReportTemplate), so the automation opens as the same cards on the Automations screen and edits normally.
 * <p>
 * The structural check: a block is only one of these types with only its own fields, and every value is checked so it
 * stays a plain string inside the script, never code: no Groovy interpolation ({@code $}), no quotes or backslashes that
 * would end the string, no braces, no imports, and nothing that looks like a credential. {@link #parse} reads a body
 * back into blocks and accepts only a body that is exactly blocks, rendered as this class renders them: any other
 * Groovy, an import included, is refused. There is no input for free-form Groovy, imports, options or variables.
 */
@CompileStatic
final class AutomationBlocks {

    static final String QUERY = 'query'
    static final String MESSAGE = 'message'
    static final String REPORT = 'report'

    static final List<String> TYPES = [QUERY, MESSAGE, REPORT].asImmutable()

    // fields of each block, in the order they are rendered
    static final String ENTITY = 'entity'
    static final String AQL = 'query'
    static final String TEMPLATE = 'template'
    static final String FROM = 'from'
    static final String TO = 'to'
    static final String SUBJECT = 'subject'
    static final String CONTENT = 'content'
    static final String KEYCODE = 'keycode'
    static final String FILE_NAME = 'fileName'

    static final Map<String, List<String>> FIELDS = [
            (QUERY)  : [ENTITY, AQL],
            (MESSAGE): [TEMPLATE, FROM, TO, SUBJECT, CONTENT],
            (REPORT) : [KEYCODE, FILE_NAME],
    ].asImmutable()

    static final int MAX_BLOCKS = 10
    static final int MAX_TEXT_CHARS = 200
    static final int MAX_AQL_CHARS = 1000
    static final int MAX_CONTENT_CHARS = 4000

    /**
     * The variable the query block sets and the message and report blocks read, as the editor names it by default.
     * onCourse binds it to the triggering record, or to no records, before the script runs.
     */
    static final String RECORDS = 'records'

    static final Pattern KEY_CODE = ~/[A-Za-z0-9._-]{1,80}/
    static final Pattern EMAIL = ~/[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,}/
    static final Pattern FILE = ~/[A-Za-z0-9 _.-]{1,100}/

    // never inside a value: Groovy interpolation, the end of the string, braces of a block, backticks
    private static final Pattern CODE_CHARS = ~/[\$\\"'{}`]/
    // AQL keeps its quotes: they are escaped as the editor escapes them
    private static final Pattern AQL_CODE_CHARS = ~/[\$\\{}`]/
    private static final Pattern CONTROL = ~/[\p{Cntrl}&&[^\n]]/
    /**
     * Exactly the characters JavaScript's \s matches, which the editor's regular expressions use: ECMAScript's
     * WhiteSpace (tab, vertical tab, form feed, U+FEFF and every Zs space separator: space, U+00A0, U+1680,
     * U+2000-U+200A, U+202F, U+205F, U+3000) and LineTerminator (LF, CR, U+2028, U+2029). Java's \s, even with (?U),
     * leaves out U+FEFF, so it isn't used here.
     */
    static final String JS_WHITESPACE = '[\\t\\n\\u000B\\f\\r\\u0020\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]'
    // the editor reads "import x.y" anywhere in the body as an import (importsRegexp, /import(\s+static)?\s+.../), and
    // these markers as its own cards
    private static final Pattern IMPORT = Pattern.compile("(?i)import${JS_WHITESPACE}")
    // the editor opens a message whose text matches /template\s+/ without "record records" as a Groovy card
    // (messageFilter), not a message card
    private static final Pattern TEMPLATE_WORD = Pattern.compile("(?i)template${JS_WHITESPACE}")
    private static final String CARD_MARKER = 'CLOSURE-'
    // getMessageTemplate leaves out its own "attachment file" line when the message's fields include
    // "attachment file" (a case-sensitive includes); refused here in any case and with any whitespace between them
    private static final Pattern ATTACHMENT_WORDS = Pattern.compile("(?i)attachment${JS_WHITESPACE}+file")

    /**
     * Words and values of credentials: an automation never holds a secret, it uses a message template or an
     * integration instead. The words alone are checked only in a message's content, where a secret would be written
     * out; a subject such as "Password reset" or a name is fine. In the subject, the name and the description a word is
     * refused only when a value follows it, e.g. "Temp password: Abc123" (see SECRET_ASSIGNMENT). The values are checked
     * in every free-text field and in the AQL search. Key codes, addresses and file names are checked by their own
     * patterns instead.
     */
    private static final Pattern SECRET_WORDS = ~/(?i)\b(passwords?|passwd|passphrase|secrets?|tokens?|api[ _-]?keys?|access[ _-]?keys?|private[ _-]?keys?|bearer|credentials?|client[ _-]?secret)\b/
    // an AWS access key id, a PEM block, or a long run of letters and digits such as an API key
    private static final Pattern SECRET_VALUES = ~/(AKIA[0-9A-Z]{16}|-----BEGIN|\b(?=[A-Za-z0-9+_=]*[0-9])(?=[A-Za-z0-9+_=]*[A-Za-z])[A-Za-z0-9+_=]{32,}\b)/

    // a credential's word, then ":", "=" or the word "is", then a value, e.g. "password: Abc123" or "API key is x1";
    // never "Password reset", "Password issues" or "Token issuer"
    private static final Pattern SECRET_ASSIGNMENT = ~/(?i)\b(passwords?|passwd|passcodes?|passphrase|secrets?|tokens?|api[ _-]?keys?|access[ _-]?keys?|private[ _-]?keys?|client[ _-]?secret)(?:\s*[:=]\s*|\s+is\s+)\S/

    static final String SECRET_REFUSED = "An automation never holds passwords, tokens, keys or other credentials. " +
            'Leave them out: a message template or an integration holds them.'

    private AutomationBlocks() {
    }

    /**
     * One approved block with its fields, as the editor's card has them.
     */
    @EqualsAndHashCode
    static final class Block {

        final String type

        /**
         * Its fields in the order they are rendered, only those given
         */
        final Map<String, String> fields

        Block(String type, Map<String, String> fields) {
            this.type = type
            Map<String, String> ordered = new LinkedHashMap<>()
            FIELDS.get(type).each { String field ->
                if (fields.get(field) != null) {
                    ordered.put(field, fields.get(field))
                }
            }
            this.fields = Collections.unmodifiableMap(ordered)
        }

        String get(String field) {
            return fields.get(field)
        }

        boolean isTemplateMessage() {
            return type == MESSAGE && fields.containsKey(TEMPLATE)
        }

        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>()
            map.put('type', type)
            map.putAll(fields)
            return map
        }

        @Override
        String toString() {
            // the values may hold personal data, keep them out of logs
            return "Block{${type}}"
        }
    }

    /**
     * Reads the blocks of the assistant's input, or of a change set's target: a list of objects, each with a type and
     * the fields of that type only. Entities and key codes are checked against the records by the tool.
     *
     * @return the blocks
     * @throws AssistantToolException if anything isn't an approved block, for the model; it never quotes the input
     */
    static List<Block> read(Object input) throws AssistantToolException {
        if (!(input instanceof List) || (input as List).empty) {
            throw new AssistantToolException('Give the blocks of the automation: a list of query, message and report blocks.')
        }
        List items = input as List
        if (items.size() > MAX_BLOCKS) {
            throw new AssistantToolException("An automation has at most ${MAX_BLOCKS} blocks.".toString())
        }
        List<Block> blocks = []
        items.eachWithIndex { Object item, int index ->
            blocks.add(readBlock(item, index + 1))
        }
        return blocks
    }

    private static Block readBlock(Object item, int number) throws AssistantToolException {
        if (!(item instanceof Map)) {
            throw new AssistantToolException("Block ${number} isn't an object with a type and its fields.".toString())
        }
        Map<String, Object> map = item as Map<String, Object>
        Object type = map.get('type')
        if (!(type instanceof String) || !TYPES.contains(type as String)) {
            // the type isn't quoted: it comes from the model, which may have read it in untrusted data
            throw new AssistantToolException("Block ${number} has a type that isn't an approved block. An automation is built only from ${TYPES.join(', ')} blocks, never from free-form Groovy.".toString())
        }
        List<String> allowed = FIELDS.get(type as String)
        Map<String, String> fields = new LinkedHashMap<>()
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            // the fields a block doesn't use may be given empty, as the tool's strict schema asks for all of them
            if (entry.key == 'type' || entry.value == null || (entry.value instanceof String && !(entry.value as String).trim())) {
                continue
            }
            if (!allowed.contains(entry.key)) {
                throw new AssistantToolException("Block ${number} (${type}) has a field it doesn't have. A ${type} block has only ${allowed.join(', ')}.".toString())
            }
            if (!(entry.value instanceof String)) {
                throw new AssistantToolException("Block ${number} (${type}): ${entry.key} must be text.".toString())
            }
            String value = (entry.value as String).trim()
            if (value) {
                fields.put(entry.key, value)
            }
        }
        Block block = new Block(type as String, fields)
        String invalid = invalid(block)
        if (invalid) {
            throw new AssistantToolException("Block ${number} (${type}): ${invalid}".toString())
        }
        return block
    }

    /**
     * @return what is wrong with the block's fields, or null if it is an approved block of plain values
     */
    static String invalid(Block block) {
        switch (block.type) {
            case QUERY:
                if (!block.get(ENTITY) || !(block.get(ENTITY) ==~ /[A-Za-z]{1,40}/)) {
                    return 'give the entity of the records it finds, e.g. Enrolment.'
                }
                if (!block.get(AQL)) {
                    return 'give the AQL search of the records it finds.'
                }
                return aqlValue(block.get(AQL))
            case MESSAGE:
                if (block.templateMessage) {
                    if ([TO, SUBJECT, CONTENT].any { String it -> block.get(it) != null }) {
                        return 'a message sends either a template (template and an optional from) or a plain email (to, subject, content and an optional from), not both.'
                    }
                    if (!(block.get(TEMPLATE) ==~ KEY_CODE)) {
                        return 'give the key code of an email template, e.g. ish.email.enrolmentConfirmation.'
                    }
                } else {
                    if (!block.get(TO) || !block.get(SUBJECT) || !block.get(CONTENT)) {
                        return 'give a template, or to, subject and content of a plain email.'
                    }
                    if (!(block.get(TO) ==~ EMAIL)) {
                        return 'to must be one email address.'
                    }
                    String problem = textValue(SUBJECT, block.get(SUBJECT)) ?: contentValue(block.get(CONTENT))
                    if (problem) {
                        return problem
                    }
                    if (TEMPLATE_WORD.matcher(block.get(SUBJECT)).find() || TEMPLATE_WORD.matcher(block.get(CONTENT)).find()) {
                        return 'leave out the word template followed by whitespace: the Automations screen would not open the message as a message card. Reword it, or send an email template instead.'
                    }
                    // the only message fields that can hold spaces: to, from and template are an email or a key code
                    if (ATTACHMENT_WORDS.matcher(block.get(SUBJECT)).find() || ATTACHMENT_WORDS.matcher(block.get(CONTENT)).find()) {
                        return 'leave out the words attachment file: the Automations screen would then leave out the message\'s own attachment line, and the card would not read back as approved. Reword it.'
                    }
                }
                if (block.get(FROM) != null && !(block.get(FROM) ==~ EMAIL)) {
                    return 'from must be one email address.'
                }
                return null
            case REPORT:
                if (!(block.get(KEYCODE) ==~ KEY_CODE)) {
                    return 'give the key code of a PDF report, e.g. ish.onCourse.classReport.'
                }
                if (block.get(FILE_NAME) != null && !(block.get(FILE_NAME) ==~ FILE)) {
                    return "fileName may have only letters, numbers, spaces, '.', '-' and '_'."
                }
                if (block.get(FILE_NAME) != null && IMPORT.matcher(block.get(FILE_NAME)).find()) {
                    return 'fileName has the word import followed by whitespace, which the Automations screen would read as a Groovy import. Reword it.'
                }
                return null
            default:
                return "it isn't an approved block."
        }
    }

    /**
     * @return what is wrong with a short text value, e.g. a subject or a name, or null if it is plain text
     */
    static String textValue(String field, String value) {
        if (value.length() > MAX_TEXT_CHARS) {
            return "${field} is too long, at most ${MAX_TEXT_CHARS} characters.".toString()
        }
        if (value.contains('\n')) {
            return "${field} must be one line.".toString()
        }
        return plain(field, value, CODE_CHARS) ?: (holdsSecret(value) ? SECRET_REFUSED : null)
    }

    private static String contentValue(String value) {
        if (value.length() > MAX_CONTENT_CHARS) {
            return "content is too long, at most ${MAX_CONTENT_CHARS} characters.".toString()
        }
        return plain(CONTENT, value, CODE_CHARS) ?: (looksSecret(value) ? SECRET_REFUSED : null)
    }

    private static String aqlValue(String value) {
        if (value.length() > MAX_AQL_CHARS) {
            return "the AQL search is too long, at most ${MAX_AQL_CHARS} characters.".toString()
        }
        if (value.contains('\n')) {
            return 'the AQL search must be one line.'
        }
        return plain('the AQL search', value, AQL_CODE_CHARS) ?: (holdsSecretValue(value) ? SECRET_REFUSED : null)
    }

    private static String plain(String field, String value, Pattern codeChars) {
        if (CONTROL.matcher(value).find() || codeChars.matcher(value).find() || value.contains(CARD_MARKER)) {
            String allowedQuotes = codeChars.is(AQL_CODE_CHARS) ? '' : ', quotes'
            return "${field} has characters an automation block can't hold: \$, backslashes${allowedQuotes}, braces, backticks or control characters. Blocks hold plain values, never Groovy code.".toString()
        }
        if (IMPORT.matcher(value).find()) {
            return "${field} has the word import followed by whitespace, which the Automations screen would read as a Groovy import. Reword it.".toString()
        }
        return null
    }

    /**
     * For a message's content, where a secret would be written out.
     *
     * @return true if the text names or holds a credential, e.g. "password", "API key" or a long random-looking value
     */
    static boolean looksSecret(String value) {
        return value != null && (SECRET_WORDS.matcher(value).find() || holdsSecretValue(value))
    }

    /**
     * For the subject, the name and the description: a credential's value, or a credential's word with a value after it.
     *
     * @return true if the text holds what looks like a credential, e.g. "Temp password: Abc123", but not "Password reset"
     */
    static boolean holdsSecret(String value) {
        return value != null && (SECRET_ASSIGNMENT.matcher(value).find() || holdsSecretValue(value))
    }

    /**
     * For every free-text field (the name, description, subject and content) and the AQL search.
     *
     * @return true if the text holds what looks like a credential's value, e.g. an AWS access key id, a PEM block or a
     * long random-looking value, whatever the words around it
     */
    static boolean holdsSecretValue(String value) {
        return value != null && SECRET_VALUES.matcher(value).find()
    }

    /**
     * Renders the script body, card after card, as the Automations screen's editor renders them.
     */
    static String render(List<Block> blocks) {
        StringBuilder body = new StringBuilder()
        blocks.each { Block block -> body.append(renderBlock(block)) }
        return body.toString()
    }

    // getQueryTemplate, getMessageTemplate and getReportTemplate of the editor
    private static String renderBlock(Block block) {
        switch (block.type) {
            case QUERY:
                return "\n${RECORDS} = query {\n    entity \"${block.get(ENTITY)}\"\n    query \"${block.get(AQL).replace('"', '\\"')}\"\n  }\n\n".toString()
            case MESSAGE:
                String lines = block.fields.entrySet().collect { Map.Entry<String, String> it ->
                    it.key == CONTENT ? "${it.key} \"\"\"${it.value}\"\"\"".toString() : "${it.key} \"${it.value}\"".toString()
                }.join('\n\t\t')
                String record = block.templateMessage ? "\n\t\trecord ${RECORDS}".toString() : ''
                // the editor's getMessageTemplate writes "attachment file" in every message card, with or without a report
                // card: its fields never include an attachment, and the values here can't hold those words. Without a report,
                // onCourse binds file to null before the script runs, and the message has no attachment
                return "\nmessage {\n    ${lines}${record}\n    attachment file\n  }\n\n".toString()
            case REPORT:
                String lines = block.fields.entrySet().collect { Map.Entry<String, String> it -> "${it.key} \"${it.value}\"".toString() }.join('\n\t\t')
                return "\nfile = report {\n    ${lines}\n    record ${RECORDS}\n  }\n\n".toString()
            default:
                throw new IllegalArgumentException('Not an approved block')
        }
    }

    private static final Pattern QUERY_BLOCK = ~/\n${RECORDS} = query \{\n    entity "([A-Za-z]{1,40})"\n    query "((?:[^"\\\n]|\\")*)"\n  \}\n\n/
    private static final Pattern MESSAGE_BLOCK = ~/\nmessage \{\n    ([^{}]*?)\n    attachment file\n  \}\n\n/
    private static final Pattern REPORT_BLOCK = ~/\nfile = report \{\n    ([^{}]*?)\n    record ${RECORDS}\n  \}\n\n/
    private static final Pattern FIELD_LINE = ~/(?s)([A-Za-z]+) (?:"""([^"]*)"""|"([^"]*)")/

    /**
     * The structural check of a script body: reads it back into blocks, accepting only a body that is exactly approved
     * blocks with plain values, rendered as {@link #render} renders them. Anything else, e.g. Groovy before, between or
     * after the blocks, an import, a field a block doesn't have or a value that isn't plain, is refused.
     *
     * @return the blocks, or null if the body is anything but approved blocks
     */
    static List<Block> parse(String body) {
        if (body == null || body.empty) {
            return null
        }
        List<Block> blocks = []
        int position = 0
        while (position < body.length()) {
            Block block = null
            Matcher query = QUERY_BLOCK.matcher(body).region(position, body.length())
            Matcher message = MESSAGE_BLOCK.matcher(body).region(position, body.length())
            Matcher report = REPORT_BLOCK.matcher(body).region(position, body.length())
            if (query.lookingAt()) {
                block = new Block(QUERY, [(ENTITY): query.group(1), (AQL): query.group(2).replace('\\"', '"')] as Map<String, String>)
                position = query.end()
            } else if (message.lookingAt()) {
                block = fieldsBlock(MESSAGE, message.group(1), true)
                position = message.end()
            } else if (report.lookingAt()) {
                block = fieldsBlock(REPORT, report.group(1), false)
                position = report.end()
            }
            if (block == null || invalid(block) != null || blocks.size() >= MAX_BLOCKS) {
                return null
            }
            blocks.add(block)
        }
        // the same body again, so nothing in it is anything but the blocks: order, spacing and lines included
        return render(blocks) == body ? blocks : null
    }

    /**
     * @param lines the field lines of a message or report block, joined as the editor joins them
     * @param message true for a message block: a template message ends with its records
     * @return the block, or null if a line isn't one of its fields
     */
    private static Block fieldsBlock(String type, String lines, boolean message) {
        List<String> parts = lines.split('\n\t\t', -1).toList()
        if (message && parts.last() == "record ${RECORDS}".toString()) {
            parts = parts.subList(0, parts.size() - 1)
        }
        Map<String, String> fields = new LinkedHashMap<>()
        for (String part : parts) {
            Matcher line = FIELD_LINE.matcher(part)
            if (!line.matches()) {
                return null
            }
            String field = line.group(1)
            boolean tripleQuoted = line.group(2) != null
            if (!FIELDS.get(type).contains(field) || fields.containsKey(field) || tripleQuoted != (field == CONTENT)) {
                return null
            }
            fields.put(field, tripleQuoted ? line.group(2) : line.group(3))
        }
        return new Block(type, fields)
    }
}
