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
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import java.util.regex.Pattern

/**
 * The approved blocks of an automation of the onCourse Assistant: rendered as the Automations screen's editor renders
 * its cards, read back only when the body is exactly those blocks, and every value kept a plain string, never Groovy.
 */
@CompileStatic
class AutomationBlocksTest {

    /**
     * The body the editor's getQueryTemplate, getMessageTemplate and getReportTemplate render for these cards; the
     * client test AutomationDraftBody.test.ts opens the same body as cards.
     */
    static final String GOLDEN_BODY = '\nrecords = query {\n    entity "Enrolment"\n    query "status is SUCCESS and courseClass.course.code is \\"HLTAID011\\""\n  }\n\n' +
            '\nfile = report {\n    keycode "ish.onCourse.enrolmentReport"\n\t\tfileName "Enrolments"\n    record records\n  }\n\n' +
            '\nmessage {\n    template "ish.email.enrolmentConfirmation"\n\t\tfrom "office@example.edu"\n\t\trecord records\n    attachment file\n  }\n\n' +
            '\nmessage {\n    to "manager@example.edu"\n\t\tsubject "Weekly enrolments"\n\t\tcontent """Hello,\nthe enrolments of the week are attached."""\n    attachment file\n  }\n\n'

    static List<Object> goldenInput() {
        return [
                [type: 'query', entity: 'Enrolment', query: 'status is SUCCESS and courseClass.course.code is "HLTAID011"'],
                [type: 'report', keycode: 'ish.onCourse.enrolmentReport', fileName: 'Enrolments'],
                [type: 'message', template: 'ish.email.enrolmentConfirmation', from: 'office@example.edu'],
                [type: 'message', to: 'manager@example.edu', subject: 'Weekly enrolments', content: 'Hello,\nthe enrolments of the week are attached.'],
        ] as List<Object>
    }

    @Test
    void blocksRenderAsTheAutomationsScreenRendersTheirCards() {
        List<AutomationBlocks.Block> blocks = AutomationBlocks.read(goldenInput())

        Assertions.assertEquals(GOLDEN_BODY, AutomationBlocks.render(blocks))
        // no imports, no def, no other Groovy
        Assertions.assertFalse(AutomationBlocks.render(blocks).contains('import'))
    }

    @Test
    void bodyOfApprovedBlocksReadsBackIntoTheSameBlocks() {
        List<AutomationBlocks.Block> blocks = AutomationBlocks.read(goldenInput())

        Assertions.assertEquals(blocks, AutomationBlocks.parse(GOLDEN_BODY))
    }

    /**
     * getMessageTemplate writes "attachment file" in every message card, with or without a report card; the server
     * binds file to null when no report sets it.
     */
    @Test
    void messageWithoutAReportRendersAsTheEditorRendersIt() {
        List<AutomationBlocks.Block> blocks = AutomationBlocks.read([
                [type: 'query', entity: 'Enrolment', query: 'status is SUCCESS'],
                [type: 'message', template: 'ish.email.enrolmentConfirmation'],
                [type: 'message', to: 'manager@example.edu', subject: 'Weekly enrolments', content: 'Hello'],
        ] as List<Object>)
        String body = '\nrecords = query {\n    entity "Enrolment"\n    query "status is SUCCESS"\n  }\n\n' +
                '\nmessage {\n    template "ish.email.enrolmentConfirmation"\n\t\trecord records\n    attachment file\n  }\n\n' +
                '\nmessage {\n    to "manager@example.edu"\n\t\tsubject "Weekly enrolments"\n\t\tcontent """Hello"""\n    attachment file\n  }\n\n'

        Assertions.assertEquals(body, AutomationBlocks.render(blocks))
        Assertions.assertEquals(blocks, AutomationBlocks.parse(body))
    }

    @Test
    void bodyWithAnyFreeFormGroovyIsRefused() {
        [
                // Groovy before, between and after the blocks
                'System.exit(0)\n' + GOLDEN_BODY,
                GOLDEN_BODY + 'new File("/etc/passwd").text\n',
                GOLDEN_BODY.replace('\nfile = report', '\ndef x = "ls".execute()\nfile = report'),
                // an import, as the editor's import card writes it
                'import groovy.json.JsonSlurper\n' + GOLDEN_BODY,
                // a value that leaves its string: Groovy interpolation and a closed quote
                GOLDEN_BODY.replace('Weekly enrolments', 'Weekly ${Runtime.runtime.exec("id")}'),
                GOLDEN_BODY.replace('subject "Weekly enrolments"', 'subject "Weekly" + "".execute()'),
                // a field the block doesn't have, or a block of another kind
                GOLDEN_BODY.replace('fileName "Enrolments"', 'background "x"'),
                '\nrecords = query {\n    entity "Enrolment"\n    query "status is SUCCESS"\n    context args.context\n  }\n\n',
                '\nemail {\n    to "a@example.edu"\n  }\n\n',
                // other spacing than the editor's: not the editor's card
                GOLDEN_BODY.replace('\n    entity', '\n  entity'),
                '',
                null,
        ].collect { it as String }.each { String body ->
            Assertions.assertNull(AutomationBlocks.parse(body), String.valueOf(body))
        }
    }

    @Test
    void onlyApprovedBlockTypesAreRead() {
        ['script', 'groovy', 'code', 'import', 'trigger', 'Query', null].each { String type ->
            AssistantToolException e = Assertions.assertThrows(AssistantToolException, {
                AutomationBlocks.read([[type: type, content: 'println "hi"']])
            } as Executable, String.valueOf(type))
            Assertions.assertTrue(e.message.contains('never from free-form Groovy'), e.message)
        }
    }

    @Test
    void blocksHaveOnlyTheirOwnFields() {
        [
                [type: 'query', entity: 'Enrolment', query: 'status is SUCCESS', script: 'System.exit(0)'],
                [type: 'query', entity: 'Enrolment', query: 'status is SUCCESS', context: 'args.context'],
                [type: 'message', template: 'ish.email.x', record: 'records'],
                [type: 'message', template: 'ish.email.x', attachment: 'file'],
                [type: 'report', keycode: 'ish.report', background: 'x'],
        ].collect { it as Map<String, Object> }.each { Map<String, Object> block ->
            AssistantToolException e = Assertions.assertThrows(AssistantToolException, {
                AutomationBlocks.read([block])
            } as Executable, block.toString())
            Assertions.assertTrue(e.message.contains("has a field it doesn't have"), e.message)
        }
    }

    @Test
    void valuesNeverHoldGroovy() {
        [
                [type: 'query', entity: 'Enrolment', query: 'status is ${System.exit(0)}'],
                [type: 'query', entity: 'Enrolment', query: 'status is SUCCESS\\" + "x'],
                [type: 'query', entity: 'Enrolment', query: 'status is SUCCESS }\nSystem.exit(0)\nrecords = query {'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi "there"', content: 'x'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: '"""\nSystem.exit(0)\n"""'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'Total: $5'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'Please import java.io.File now'],
                [type: 'message', to: 'a@example.edu; b@example.edu', subject: 'Hi', content: 'x'],
                [type: 'message', to: 'records', subject: 'Hi', content: 'x'],
                [type: 'message', template: 'ish.email.x"; System.exit(0); "'],
                [type: 'report', keycode: 'ish.report', fileName: '../etc/passwd'],
                [type: 'message', template: 'ish.email.x', to: 'a@example.edu'],
                // the editor reads these words as an import or as a template message, so the card wouldn't open
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'We will reimport the data'],
                [type: 'message', to: 'a@example.edu', subject: 'Use the template below', content: 'x'],
                // any whitespace the client's JavaScript \s matches after the word, not only a space
                [type: 'message', to: 'a@example.edu', subject: 'Use the template\tbelow', content: 'x'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'Use the template\nbelow'],
                [type: 'message', to: 'a@example.edu', subject: 'Use the template\u00A0below', content: 'x'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'Please import\u00A0java.io.File now'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'Please import\tjava.io.File now'],
                // a byte order mark and other separators JavaScript's \s matches but Java's \s, even with (?U), may not
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'Please import\uFEFFjava.io.File now'],
                [type: 'message', to: 'a@example.edu', subject: 'Use the template\uFEFFbelow', content: 'x'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'Use the template\u2028below'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'Please import\u3000java.io.File now'],
                [type: 'report', keycode: 'ish.report', fileName: 'import data'],
        ].collect { it as Map<String, Object> }.each { Map<String, Object> block ->
            Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read([block]) } as Executable, block.toString())
        }
    }

    /**
     * getMessageTemplate leaves out its own attachment line when the message's fields include "attachment file", so
     * the card wouldn't read back the same.
     */
    @Test
    void messageValuesNeverHoldTheWordsAttachmentFile() {
        [
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'See the attachment file below'],
                [type: 'message', to: 'a@example.edu', subject: 'Attachment File', content: 'x'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'See the attachment  file below'],
                [type: 'message', to: 'a@example.edu', subject: 'Hi', content: 'See the attachment\nfile below'],
        ].collect { it as Map<String, Object> }.each { Map<String, Object> block ->
            AssistantToolException e = Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read([block]) } as Executable, block.toString())
            Assertions.assertTrue(e.message.contains('attachment file'), e.message)
            Assertions.assertFalse(e.message.contains('characters an automation block'), e.message)
        }
        // U+FEFF and U+00A0 between the words are refused as invisible characters (SST-264, F23), before the words are checked
        ['attachment\uFEFFfile', 'attachment\u00A0file'].each { String subject ->
            AssistantToolException e = Assertions.assertThrows(AssistantToolException, {
                AutomationBlocks.read([[type: 'message', to: 'a@example.edu', subject: subject, content: 'x']])
            } as Executable)
            Assertions.assertTrue(e.message.contains('characters an automation block'), e.message)
        }
        // the words apart are fine
        Assertions.assertEquals(1, AutomationBlocks.read([[type: 'message', to: 'a@example.edu', subject: 'Your file',
                                                           content: 'The file is in the attachment.']]).size())
    }

    /**
     * The class holds exactly the characters JavaScript's \s matches (ECMAScript WhiteSpace and LineTerminator).
     */
    @Test
    void whitespaceIsWhatJavaScriptReadsAsWhitespace() {
        Pattern ws = Pattern.compile(AutomationBlocks.JS_WHITESPACE)
        List<Integer> js = [0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x20, 0xA0, 0x1680] + (0x2000..0x200A).toList() +
                [0x2028, 0x2029, 0x202F, 0x205F, 0x3000, 0xFEFF]
        List<Integer> matched = (0..0xFFFF).findAll { int c -> ws.matcher(new String(Character.toChars(c))).matches() }

        Assertions.assertEquals(js, matched)
    }

    @Test
    void valuesNeverHoldCredentials() {
        [
                [type: 'message', to: 'a@example.edu', subject: 'Login', content: 'The password is hunter2'],
                [type: 'message', to: 'a@example.edu', subject: 'Access', content: 'Use the API key below.'],
                [type: 'message', to: 'a@example.edu', subject: 'Keys', content: 'AKIAABCDEFGHIJKLMNOP'],
                [type: 'message', to: 'a@example.edu', subject: 'Keys', content: 'sk3a9f0c2b7e4d1a8b6c5d4e3f2a1b0c9d8e7f6'],
                // a credential's value in the subject, whatever the words around it
                [type: 'message', to: 'a@example.edu', subject: 'Key AKIAABCDEFGHIJKLMNOP', content: 'x'],
                [type: 'message', to: 'a@example.edu', subject: 'Ref sk3a9f0c2b7e4d1a8b6c5d4e3f2a1b0c9d8e7f6', content: 'x'],
                // a credential's word with a value after it, in the subject
                [type: 'message', to: 'a@example.edu', subject: 'Temp password: Abc123!', content: 'x'],
                [type: 'message', to: 'a@example.edu', subject: 'Token=abc', content: 'x'],
                [type: 'message', to: 'a@example.edu', subject: 'Your passcode is 4821', content: 'x'],
                [type: 'message', to: 'a@example.edu', subject: 'Login', content: 'Your passcode is 4821'],
                // a credential's value in the AQL search
                [type: 'query', entity: 'Contact', query: 'notes contains "AKIAABCDEFGHIJKLMNOP"'],
                [type: 'query', entity: 'Contact', query: 'notes contains "sk3a9f0c2b7e4d1a8b6c5d4e3f2a1b0c9d8e7f6"'],
        ].collect { it as Map<String, Object> }.each { Map<String, Object> block ->
            AssistantToolException e = Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read([block]) } as Executable, block.toString())
            Assertions.assertTrue(e.message.contains(AutomationBlocks.SECRET_REFUSED), e.message)
        }
        // plain words and links are fine
        Assertions.assertEquals(1, AutomationBlocks.read([[type: 'message', to: 'a@example.edu', subject: 'First aid refresher',
                                                           content: 'See the first-aid-and-cpr-refresher-course-page for dates.']]).size())
    }

    /**
     * The words of credentials are checked only in a message's content, where a secret would be written out: a subject,
     * a search or a key code may name them. Key codes and file names are checked only by their own patterns.
     */
    @Test
    void credentialWordsOutsideTheContentAndLongKeyCodesAreFine() {
        String longKeyCode = 'ish.email.reminder2026StudentsWithoutLoginEnrolledOnline'
        Assertions.assertTrue(longKeyCode.length() > 32)
        List<AutomationBlocks.Block> blocks = AutomationBlocks.read([
                [type: 'query', entity: 'Contact', query: 'email is "x" and tags.name is "Password reset"'],
                [type: 'report', keycode: 'ish.onCourse.passwordReset2026ReportForAllStudentsByCourse', fileName: 'Password reset'],
                [type: 'message', template: longKeyCode],
                [type: 'message', to: 'a@example.edu', subject: 'Password reset', content: 'Your login was reset: sign in on the portal.'],
                // the words alone, or "is" starting another word, outside the content
                [type: 'query', entity: 'Contact', query: 'password is "x" and token is "abc"'],
                [type: 'message', to: 'a@example.edu', subject: 'Password issues and Token issuer', content: 'See the portal.'],
        ])

        Assertions.assertEquals(6, blocks.size())
        Assertions.assertEquals(blocks, AutomationBlocks.parse(AutomationBlocks.render(blocks)))
    }

    /**
     * The tool's strict schema asks for every field of a block: those it doesn't use come empty and are left out.
     */
    @Test
    void emptyFieldsABlockDoesNotUseAreLeftOut() {
        List<AutomationBlocks.Block> blocks = AutomationBlocks.read([[type: 'query', entity: 'Enrolment', query: 'status is SUCCESS',
                                                                      template: '', from: '', to: '', subject: '', content: '',
                                                                      keycode: '', fileName: '']])

        Assertions.assertEquals([entity: 'Enrolment', query: 'status is SUCCESS'], blocks[0].fields)
    }

    @Test
    void atLeastOneAndAtMostTenBlocks() {
        Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read([]) } as Executable)
        Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read('records = query { }') } as Executable)
        List<Object> eleven = (1..11).collect { [type: 'report', keycode: 'ish.report'] as Object }
        Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read(eleven) } as Executable)
    }

    /**
     * Pen test P3: characters that show as nothing, strike a letter through or pad a value were accepted in the subject,
     * the content, the description and the AQL. They are refused there now; letters of any script, accents and emoji
     * aren't (SST-264, F23).
     */
    @Test
    void invisibleAndBlankCharactersAreRefusedInEveryFreeTextField() {
        List<String> invisible = ['\u3164', '\u115F', '\u1160', '\uFFA0', '\u2800', '\u034F', '\uFE0F', '\u180B',
                                  new String(Character.toChars(0xE0100)), '\u0336', '\u20E0', '\u3000', '\u2003', '\u00A0',
                                  '\uD800', '\uDC00', '\uE000', '\u0378', '\u202E', new String(Character.toChars(0xE0041))]
        invisible.each { String c ->
            String value = "Weekly report${c} for the office".toString()
            String label = String.format('U+%04X', value.codePointAt(13))
            Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read([[type: 'message', to: 'a@b.co', subject: value, content: 'x']]) } as Executable, 'subject ' + label)
            Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read([[type: 'message', to: 'a@b.co', subject: 'x', content: value]]) } as Executable, 'content ' + label)
            Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read([[type: 'query', entity: 'Enrolment', query: "createdOn last week${c}".toString()]]) } as Executable, 'AQL ' + label)
            Assertions.assertTrue(AutomationBlocks.invisible(value), 'description ' + label)
        }
        // a combining mark with no letter before it
        Assertions.assertThrows(AssistantToolException, { AutomationBlocks.read([[type: 'message', to: 'a@b.co', subject: 'x \u0301x', content: 'x']]) } as Executable)

        ['Café', 'Cafe\u0301', '\u6BCE\u9031\u306E\u5831\u544A', '\u062A\u0642\u0631\u064A\u0631', 'Weekly report \uD83D\uDE00',
         'Привет', 'Ünïcödé, plain'].each { String value ->
            AutomationBlocks.read([[type: 'message', to: 'a@b.co', subject: value, content: value]])
            Assertions.assertFalse(AutomationBlocks.invisible(value), value)
        }
    }

    /**
     * Pen test P8: deeply nested parentheses overflowed the stack of Groovy's parser, so saving one threw
     * StackOverflowError instead of refusing it. Both readers refuse such a body now, and a body longer than any of
     * approved blocks isn't read (SST-264, F22).
     */
    @Test
    void oddBodiesAreRefusedNeverThrown() {
        String nested = '\nrecords = query {\n    entity "Enrolment"\n    query "x"\n  }\n\n' + '(' * 20000 + ')' * 20000
        Assertions.assertNull(AutomationBlocks.parse(nested))
        Assertions.assertNull(AutomationBlocks.compiledBlocks(nested))
        Assertions.assertNull(AutomationBlocks.normalise(nested))
        Assertions.assertFalse(AutomationBlocks.compiledShapeAllowed(nested))

        String oversized = AutomationBlocks.render(AutomationBlocks.read([[type: 'message', to: 'a@b.co', subject: 'x', content: 'y' * 4000]])) * 20
        Assertions.assertTrue(oversized.length() > AutomationBlocks.MAX_BODY_CHARS)
        Assertions.assertNull(AutomationBlocks.parse(oversized))
        Assertions.assertNull(AutomationBlocks.compiledBlocks(oversized))

        // the longest AQL a query block holds, read in a thread with a small stack
        String aql = 'id > 0 and ' * 90 + 'id > 0'
        String body = AutomationBlocks.render(AutomationBlocks.read([[type: 'query', entity: 'Enrolment', query: aql]]))
        Object[] outcome = new Object[1]
        Thread small = new Thread(null, { ->
            try {
                outcome[0] = AutomationBlocks.parse(body)
            } catch (Throwable t) {
                outcome[0] = t
            }
        } as Runnable, 'small stack', 256 * 1024)
        small.start()
        small.join()
        Assertions.assertTrue(outcome[0] instanceof List, String.valueOf(outcome[0]))
        Assertions.assertEquals(aql, ((outcome[0] as List)[0] as AutomationBlocks.Block).get(AutomationBlocks.AQL))
    }
}
