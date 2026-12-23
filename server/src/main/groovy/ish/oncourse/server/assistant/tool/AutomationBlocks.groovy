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
import ish.oncourse.server.scripting.GroovyScriptService
import org.codehaus.groovy.ast.ModuleNode
import org.codehaus.groovy.ast.expr.ArgumentListExpression
import org.codehaus.groovy.ast.expr.BinaryExpression
import org.codehaus.groovy.ast.expr.ClosureExpression
import org.codehaus.groovy.ast.expr.ConstantExpression
import org.codehaus.groovy.ast.expr.Expression
import org.codehaus.groovy.ast.expr.MethodCallExpression
import org.codehaus.groovy.ast.expr.VariableExpression
import org.codehaus.groovy.ast.stmt.BlockStatement
import org.codehaus.groovy.ast.stmt.ExpressionStatement
import org.codehaus.groovy.ast.stmt.Statement
import org.codehaus.groovy.control.CompilerConfiguration
import org.codehaus.groovy.control.ErrorCollector
import org.codehaus.groovy.control.SourceUnit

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
     * Longer than any body of approved blocks can be (at most 10 blocks, each well under 6,000 characters): a longer
     * one isn't read at all (SST-264, F22)
     */
    static final int MAX_BODY_CHARS = 64000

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
    /**
     * Characters a person reviewing the card can't see, or that make a value read differently than it runs (SST-264):
     * <ul>
     *     <li>control characters but the newline, Unicode's included (e.g. U+0085), format characters (bidi controls
     *     such as U+202E, zero-width characters, U+FEFF, soft hyphens) and the line and paragraph separators U+2028 and
     *     U+2029;</li>
     *     <li>lone surrogates, private use and unassigned code points; the Hangul fillers and the braille blank, which
     *     show as nothing; the combining grapheme joiner, variation selectors, the overlay marks that strike a letter
     *     through, enclosing marks, and a combining mark with no letter before it; spaces other than the plain space
     *     (F23, pen test P3).</li>
     * </ul>
     * Letters of any script, accents on them (composed or not) and emoji without a variation selector are plain text.
     * Lone surrogates aren't in the pattern, because a matcher also starts inside a surrogate pair and would refuse
     * every emoji: {@link #invisible} checks them.
     */
    static final Pattern CONTROL = ~/[[\p{Cc}\p{Cf}\p{Co}\p{Cn}\p{Me}\u2028\u2029\u115F\u1160\u3164\uFFA0\u2800\u034F\u0334-\u0338\uFE00-\uFE0F\u180B-\u180F\x{E0100}-\x{E01EF}]&&[^\n]]|[\p{Zs}&&[^ ]]|(?:^|\s)\p{M}/
    /**
     * Whether a value holds a character of {@link #CONTROL} or a lone surrogate (SST-264, F23).
     */
    static boolean invisible(String value) {
        if (CONTROL.matcher(value).find()) {
            return true
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i)
            if (Character.isHighSurrogate(c) && i + 1 < value.length() && Character.isLowSurrogate(value.charAt(i + 1))) {
                i++
            } else if (Character.isSurrogate(c)) {
                return true
            }
        }
        return false
    }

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
        if (invisible(value) || codeChars.matcher(value).find() || value.contains(CARD_MARKER)) {
            String allowedQuotes = codeChars.is(AQL_CODE_CHARS) ? '' : ', quotes'
            return "${field} has characters an automation block can't hold: \$, backslashes${allowedQuotes}, braces, backticks, or invisible or control characters. Blocks hold plain values, never Groovy code.".toString()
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
        return value != null && (SECRET_WORDS.matcher(value).find() || holdsSecret(value))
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

    // possessive: the two alternatives never match the same text, so this matches what a greedy group matches, without
    // a stack frame per character (SST-264, F22)
    private static final Pattern QUERY_BLOCK = ~/\n${RECORDS} = query \{\n    entity "([A-Za-z]{1,40})"\n    query "((?:[^"\\\n]++|\\")*+)"\n  \}\n\n/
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
        if (body == null || body.empty || body.length() > MAX_BODY_CHARS) {
            return null
        }
        try {
            return parseBlocks(body)
        } catch (StackOverflowError ignored) {
            // a body the patterns can't read is refused, never an error: SST-264, F22
            return null
        }
    }

    private static List<Block> parseBlocks(String body) {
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

    // the script variable a report block sets and every later message block attaches
    static final String FILE_VARIABLE = 'file'
    private static final String RECORD = 'record'
    private static final String ATTACHMENT = 'attachment'
    // the name of the automation in the prefix the reader compiles: the guard checks the real name on its own
    // (AssistantScriptGuard), and a name it accepts can't change what the prefix does
    private static final String PREFIX_NAME = 'assistant'

    /**
     * The second, independent check of a script body: Groovy's own parser reads it, after the prefix onCourse adds
     * before every script it runs ({@link GroovyScriptService#scriptPrefix}), and only these statements are accepted,
     * each with fixed text values: {@code records = query {...}} with entity and query, {@code file = report {...}} with
     * keycode, an optional fileName and {@code record records}, and {@code message {...}} with template, from, to,
     * subject and content, {@code record records} (a template message only) and {@code attachment file}. Anything else
     * is refused: interpolated strings, other calls, properties, variables, declarations, classes, methods and imports.
     * <p>
     * The body is only parsed and converted to its syntax tree, never compiled further: no AST transformation runs
     * (e.g. {@code @Grab} or {@code @ASTTest}, which run code while a script compiles), and nothing of the body runs.
     * <p>
     * The values are checked as {@link #read} checks them. The layout isn't: whitespace, quotes and the order of the
     * fields may differ from {@link #render}, which is what lets the Automations screen's own rendering of the cards
     * be read back (see {@link #normalise}).
     *
     * @return the blocks, or null if the body is anything but approved blocks of plain values
     */
    static List<Block> compiledBlocks(String body) {
        if (body == null || !body.trim() || body.length() > MAX_BODY_CHARS) {
            return null
        }
        PrefixShape prefix = PrefixShape.get()
        ModuleNode module = syntaxTree(prefix.text + body)
        if (module == null || !prefix.sameOutside(module)) {
            return null
        }
        List<Statement> statements = module.statementBlock.statements
        if (statements.size() <= prefix.lastLines.size() || statements.size() - prefix.lastLines.size() > MAX_BLOCKS) {
            return null
        }
        // the prefix's own statements end where they end alone: the body doesn't continue the last one
        for (int i = 0; i < prefix.lastLines.size(); i++) {
            if (statements[i].lastLineNumber != prefix.lastLines[i] || statements[i].lastColumnNumber != prefix.lastColumns[i]) {
                return null
            }
        }
        List<Block> blocks = []
        for (Statement statement : statements.subList(prefix.lastLines.size(), statements.size())) {
            Block block = compiledBlock(statement)
            if (block == null || invalid(block) != null) {
                return null
            }
            blocks.add(block)
        }
        return blocks
    }

    /**
     * Both checks of a body: read as text ({@link #parse}) and by Groovy's parser ({@link #compiledBlocks}), it is the
     * same approved blocks.
     *
     * @return true if the body is exactly approved blocks as {@link #render} renders them, and Groovy reads it as them
     */
    static boolean compiledShapeAllowed(String body) {
        List<Block> blocks = parse(body)
        return blocks != null && blocks == compiledBlocks(body)
    }

    /**
     * The body of an automation of the assistant as onCourse saves it, from the body as it was sent: Groovy reads the
     * blocks ({@link #compiledBlocks}) and they are rendered again as {@link #render} renders them. This takes in the
     * Automations screen's own rendering of the cards and a body trimmed when it was saved, and never changes what the
     * blocks do.
     *
     * @return the body rendered from its blocks, or null if it isn't approved blocks
     */
    static String normalise(String body) {
        List<Block> blocks = compiledBlocks(body)
        if (blocks == null) {
            return null
        }
        String rendered = render(blocks)
        return compiledShapeAllowed(rendered) ? rendered : null
    }

    /**
     * @return the syntax tree of the text, only parsed and converted, or null if it doesn't parse
     */
    private static ModuleNode syntaxTree(String text) {
        CompilerConfiguration configuration = new CompilerConfiguration()
        SourceUnit unit = new SourceUnit('AssistantAutomation', text, configuration, null, new ErrorCollector(configuration))
        try {
            unit.parse()
            unit.completePhase()
            unit.convert()
            return unit.errorCollector.hasErrors() ? null : unit.AST
        } catch (Exception | StackOverflowError ignored) {
            // e.g. deeply nested parentheses: refused, never an error (SST-264, F22)
            return null
        }
    }

    /**
     * What the prefix alone has, to tell the prefix's statements from the body's.
     */
    private static final class PrefixShape {

        private static volatile PrefixShape shape

        final String text
        final List<Integer> lastLines = []
        final List<Integer> lastColumns = []
        final int imports
        final int starImports
        final int staticImports
        final int staticStarImports
        final int classes

        private PrefixShape(String text, ModuleNode module) {
            this.text = text
            module.statementBlock.statements.each { Statement it ->
                lastLines.add(it.lastLineNumber)
                lastColumns.add(it.lastColumnNumber)
            }
            imports = module.imports.size()
            starImports = module.starImports.size()
            staticImports = module.staticImports.size()
            staticStarImports = module.staticStarImports.size()
            classes = module.classes.size()
        }

        static PrefixShape get() {
            if (shape == null) {
                String text = GroovyScriptService.scriptPrefix(PREFIX_NAME)
                ModuleNode module = syntaxTree(text)
                if (module == null) {
                    throw new IllegalStateException('The prefix of scripts does not parse')
                }
                shape = new PrefixShape(text, module)
            }
            return shape
        }

        /**
         * @return true if the module has no imports, classes, methods or package of its own, only the prefix's
         */
        boolean sameOutside(ModuleNode module) {
            return module.imports.size() == imports && module.starImports.size() == starImports &&
                    module.staticImports.size() == staticImports && module.staticStarImports.size() == staticStarImports &&
                    module.methods.empty && module.package == null && module.classes.size() == classes
        }
    }

    /**
     * @return the block of one statement of the body, or null if it isn't one
     */
    private static Block compiledBlock(Statement statement) {
        if (statement.class != ExpressionStatement || statement.statementLabels) {
            return null
        }
        Expression expression = (statement as ExpressionStatement).expression
        if (expression.class == BinaryExpression) {
            BinaryExpression assignment = expression as BinaryExpression
            if (assignment.operation.text != '=' || assignment.leftExpression.class != VariableExpression) {
                return null
            }
            String variable = (assignment.leftExpression as VariableExpression).name
            if (variable == RECORDS) {
                ClosureExpression closure = closureOf(assignment.rightExpression, QUERY)
                return closure == null ? null : fieldsOf(QUERY, closure)
            }
            if (variable == FILE_VARIABLE) {
                ClosureExpression closure = closureOf(assignment.rightExpression, REPORT)
                return closure == null ? null : fieldsOf(REPORT, closure)
            }
            return null
        }
        ClosureExpression closure = closureOf(expression, MESSAGE)
        return closure == null ? null : fieldsOf(MESSAGE, closure)
    }

    /**
     * @return the closure of a call such as {@code query {...}} on the script itself, or null if the expression is
     * anything else
     */
    private static ClosureExpression closureOf(Expression expression, String method) {
        List<Expression> arguments = callArguments(expression, method)
        if (arguments == null || arguments.size() != 1 || arguments[0].class != ClosureExpression) {
            return null
        }
        ClosureExpression closure = arguments[0] as ClosureExpression
        return closure.parameterSpecified || closure.code.class != BlockStatement ? null : closure
    }

    /**
     * @return the arguments of a plain call of the method on the script or the block, e.g. {@code entity "Enrolment"},
     * or null if the expression is anything else
     */
    private static List<Expression> callArguments(Expression expression, String method) {
        if (expression.class != MethodCallExpression) {
            return null
        }
        MethodCallExpression call = expression as MethodCallExpression
        if (!call.implicitThis || call.safe || call.spreadSafe || call.genericsTypes != null ||
                call.objectExpression.class != VariableExpression || !(call.objectExpression as VariableExpression).thisExpression ||
                call.method.class != ConstantExpression || call.methodAsString != method ||
                call.arguments.class != ArgumentListExpression) {
            return null
        }
        return (call.arguments as ArgumentListExpression).expressions
    }

    /**
     * @return the block of a query, report or message closure, or null if a statement in it isn't one of its fields
     */
    private static Block fieldsOf(String type, ClosureExpression closure) {
        Map<String, String> fields = new LinkedHashMap<>()
        Set<String> variables = new HashSet<>()
        for (Statement statement : (closure.code as BlockStatement).statements) {
            if (statement.class != ExpressionStatement || statement.statementLabels) {
                return null
            }
            Expression expression = (statement as ExpressionStatement).expression
            if (expression.class != MethodCallExpression) {
                return null
            }
            String method = (expression as MethodCallExpression).methodAsString
            List<Expression> arguments = method == null ? null : callArguments(expression, method)
            if (arguments == null || arguments.size() != 1) {
                return null
            }
            Expression argument = arguments[0]
            String variable = variableFor(type, method)
            if (variable != null) {
                // record records, attachment file: once each, with that variable only
                if (argument.class != VariableExpression || (argument as VariableExpression).name != variable || !variables.add(method)) {
                    return null
                }
            } else {
                if (!FIELDS.get(type).contains(method) || fields.containsKey(method) || argument.class != ConstantExpression ||
                        !((argument as ConstantExpression).value instanceof String)) {
                    return null
                }
                fields.put(method, (argument as ConstantExpression).value as String)
            }
        }
        Block block = new Block(type, fields)
        // as render writes them: a report and a template message read the records, every message attaches the file
        Set<String> expected = new HashSet<>()
        if (type == REPORT || block.templateMessage) {
            expected.add(RECORD)
        }
        if (type == MESSAGE) {
            expected.add(ATTACHMENT)
        }
        return variables == expected ? block : null
    }

    /**
     * @return the variable a field of the block reads instead of a value, or null if it is a field with a value
     */
    private static String variableFor(String type, String method) {
        if (method == RECORD && type != QUERY) {
            return RECORDS
        }
        if (method == ATTACHMENT && type == MESSAGE) {
            return FILE_VARIABLE
        }
        return null
    }
}
