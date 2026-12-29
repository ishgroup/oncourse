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

import groovy.text.SimpleTemplateEngine
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * A drafted template is rendered by the engine onCourse renders templates with (TemplateService): what passes the
 * check comes out as the text the user saw, with only the placeholders filled in.
 */
class PrefillNewEmailTemplateToolTest {

    private static final Map<String, Object> BINDINGS = [
            to        : [firstName: 'Jane', lastName: 'Smith', fullName: 'Jane Smith'],
            preference: [college: [name: 'ish College']],
            enrolment : [courseClass: [uniqueCode: 'ATT1-123', course: [name: 'Basic computer skills', code: 'ATT1']]],
            invoice   : [invoiceNumber: 304, amountOwing: '185.00'],
            courseClass: [uniqueCode: 'ATT1-123', course: [name: 'Basic computer skills', code: 'ATT1']],
    ]

    private static String render(String template) {
        return new SimpleTemplateEngine().createTemplate(template).make(new HashMap<String, Object>(BINDINGS)).toString()
    }

    @Test
    void plainTextIsRenderedAsItIs() {
        // quotes, triple quotes, braces, percent signs, angle brackets and the like are only text
        String text = 'Hi "there" """ \'\'\' {braces} } 100% <b>bold</b> < % a&b # @ ~ ` \n\nBye'

        Assertions.assertNull(PrefillNewEmailTemplateTool.codeProblem('body', text, 'Enrolment'))
        Assertions.assertEquals(text, render(text))
        String html = PrefillNewEmailTemplateTool.html(text)
        Assertions.assertNull(PrefillNewEmailTemplateTool.codeProblem('body', html, 'Enrolment'))
        Assertions.assertEquals(html, render(html))
    }

    @Test
    void everyPlaceholderAllowedOnlyReadsItsValue() {
        PrefillNewEmailTemplateTool.PLACEHOLDERS.each { String entity, List<String> placeholders ->
            (placeholders + PrefillNewEmailTemplateTool.COMMON_PLACEHOLDERS).each { String placeholder ->
                String text = "Dear ${placeholder}}".toString()
                Assertions.assertNull(PrefillNewEmailTemplateTool.codeProblem('body', text, entity), "${entity} ${placeholder}".toString())
                Assertions.assertFalse(render(text).contains('$'), "${entity} ${placeholder}".toString())
            }
        }
        Assertions.assertEquals('Dear Jane, from ish College about ATT1-123.',
                render('Dear ${to.firstName}, from ${preference.college.name} about ${enrolment.courseClass.uniqueCode}.'))
    }

    @Test
    void anythingTheEngineWouldRunIsRefused() {
        ['$50', '$to', '${to}', '${to.firstName }', '${ to.firstName}', '${to.firstName.toUpperCase()}', '$ {x}',
         '<% x %>', '<%= x %>', '%>', 'a\\b', '\\u0024{x}', '${invoice.invoiceNumber}', 'x\u200Bx', 'x\u202Ex'].each { String text ->
            Assertions.assertNotNull(PrefillNewEmailTemplateTool.codeProblem('body', "Hello ${text}".toString(), 'Enrolment'), text)
        }
        // allowed for an invoice template only
        Assertions.assertNull(PrefillNewEmailTemplateTool.codeProblem('body', 'Invoice ${invoice.invoiceNumber}', 'Invoice'))
    }

    @Test
    void htmlBodyIsTheTextEscapedInParagraphs() {
        Assertions.assertEquals('<p>One<br>\nTwo &lt;b&gt;</p>\n<p>Three</p>', PrefillNewEmailTemplateTool.html('One\nTwo <b>\n\n\nThree'))
    }
}
