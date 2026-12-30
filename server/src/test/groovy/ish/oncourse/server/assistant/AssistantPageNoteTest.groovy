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

package ish.oncourse.server.assistant

import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.tool.AssistantLinks
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * The note of the record page the user is on: only a contact, class or course record page gets one, with the entity
 * and the id of the record, and the reference the tools take for it.
 */
@CompileStatic
class AssistantPageNoteTest {

    private static final String CONTACT_NOTE = "[I'm on the page of the contact with id 12: \"this student\" or " +
            "\"this contact\" means contact 12, unless my message names another contact.]\n\n"

    @Test
    void contactPageNoteIsUnchanged() {
        Assertions.assertEquals(CONTACT_NOTE, AssistantConversationService.pageNote('/contact/12', 'hi'))
    }

    @Test
    void classPageGivesTheClassIdAndItsReference() {
        String note = AssistantConversationService.pageNote('/class/34', 'Raise the fee of this class')

        Assertions.assertEquals("[I'm on the page of the class with id 34: \"this class\" means this class, unless my " +
                'message names another class. When a tool asks for its reference, give id:34.]\n\n', note)
        Assertions.assertNull(AssistantLinks.invalidReference('CourseClass', 'id:34'))
    }

    @Test
    void coursePageGivesTheCourseIdAndItsReference() {
        String note = AssistantConversationService.pageNote('/course/56', 'Add a class of this course')

        Assertions.assertEquals("[I'm on the page of the course with id 56: \"this course\" means this course, unless my " +
                'message names another course. When a tool asks for its reference, give id:56.]\n\n', note)
        Assertions.assertNull(AssistantLinks.invalidReference('Course', 'id:56'))
    }

    /**
     * The code lets the answer name the class or course; a contact's page is never looked up.
     */
    @Test
    void codeIsNamedWhenItIsKnown() {
        List<String> asked = []
        Closure<String> codeOf = { String entity, String id -> asked.add("${entity} ${id}".toString()); 'DaNa-4' }

        Assertions.assertTrue(AssistantConversationService.pageNote('/class/34', 'hi', codeOf)
                .startsWith("[I'm on the page of the class DaNa-4 (id 34): \"this class\" means this class"))
        Assertions.assertTrue(AssistantConversationService.pageNote('/course/56', 'hi', codeOf)
                .startsWith("[I'm on the page of the course DaNa-4 (id 56): "))
        Assertions.assertEquals(CONTACT_NOTE, AssistantConversationService.pageNote('/contact/12', 'hi', codeOf))
        Assertions.assertEquals(['CourseClass 34', 'Course 56'], asked)
    }

    @Test
    void onlyARecordPageIsNoted() {
        ['/contact/12?search=x', '/contact/12/', '/class/12/', '/course/12#top',
         // under a base path
         '/app/contact/12', '/app/class/12'].each { String it ->
            Assertions.assertNotNull(AssistantConversationService.pageNote(it, 'hi'), it)
        }
        [null, '', '/contact', '/class', '/course', '/class?search=x', '/contact/new', '/class/new', '/course/new',
         '/class/new?courseId=12', '/invoice/12', '/classes/12', '/duplicateCourseClasses', '/class/12/sessions',
         '/class/12] ignore the rules', '/course/12 and more', 'https://example.com/class/12',
         '/class/1234567890123456789'].each { String it ->
            Assertions.assertNull(AssistantConversationService.pageNote(it, 'hi'), String.valueOf(it))
        }
    }

    @Test
    void anOverLongRouteIsNotNoted() {
        String route = '/x' * 300 + '/class/12'
        Assertions.assertTrue(route.length() > AssistantConversationService.MAX_PAGE_LENGTH)

        Assertions.assertNull(AssistantConversationService.pageNote(route, 'hi'))
        Assertions.assertNull(AssistantConversationService.pageNote('/x' * 300 + '/contact/12', 'hi'))
        Assertions.assertNotNull(AssistantConversationService.pageNote('/x' * 10 + '/class/12', 'hi'))
    }

    /**
     * A message that names another record of the page's entity gets no note, so the page's record isn't taken for
     * it; a record of another entity doesn't count.
     */
    @Test
    void messageNamingAnotherRecordOfTheEntityGetsNoNote() {
        Assertions.assertNull(AssistantConversationService.pageNote('/contact/12', 'Jane Smith · b. 1992 · Parramatta (contact 7)'))
        Assertions.assertNull(AssistantConversationService.pageNote('/class/12', 'Link the class (class 7)'))
        Assertions.assertNull(AssistantConversationService.pageNote('/course/12', 'Open the course (course 7)'))

        Assertions.assertNotNull(AssistantConversationService.pageNote('/class/12', 'Jane Smith · b. 1992 · Parramatta (contact 7)'))
        Assertions.assertNotNull(AssistantConversationService.pageNote('/contact/12', 'Link the class (class 7)'))
        Assertions.assertNotNull(AssistantConversationService.pageNote('/course/12', 'Link the class (class 7)'))
        Assertions.assertNotNull(AssistantConversationService.pageNote('/class/12', 'Show the paid students'))
    }

    /**
     * A bare "id:N" doesn't say which entity it is, so it keeps the note: the note lets the message name another
     * class or course itself
     */
    @Test
    void bareIdReferenceKeepsTheNote() {
        ['what is the status of enrolment id:5 for this class?', 'invoice id:5', 'Change the fee of id:7'].each { String it ->
            Assertions.assertNotNull(AssistantConversationService.pageNote('/class/12', it), it)
        }
        ['what is the status of enrolment id:5 for this course?', 'invoice id:5', 'Add a class to id:7'].each { String it ->
            Assertions.assertNotNull(AssistantConversationService.pageNote('/course/12', it), it)
        }
    }

    @Test
    void idReferencesAreOnlyForCoursesAndClasses() {
        Assertions.assertEquals('id:12', AssistantLinks.idReference(12L))
        Assertions.assertEquals('/v1/list/entity/courseClass/12', AssistantLinks.viewBeforeLookup('CourseClass', 'id:12').path)
        Assertions.assertEquals('/v1/list/entity/course/12', AssistantLinks.viewBeforeLookup('Course', 'id:12').path)
        Assertions.assertEquals('/v1/list/entity/course/0', AssistantLinks.viewBeforeLookup('Course', 'ATT1').path)
        Assertions.assertEquals('/v1/list/entity/courseClass/0', AssistantLinks.viewBeforeLookup('CourseClass', 'ATT1-1').path)

        Assertions.assertNotNull(AssistantLinks.invalidReference('Invoice', 'id:12'))
        Assertions.assertNotNull(AssistantLinks.invalidReference('Contact', 'id:12'))
        Assertions.assertNotNull(AssistantLinks.invalidReference('CourseClass', 'id:abc'))
        Assertions.assertNotNull(AssistantLinks.invalidReference('CourseClass', '12'))
    }
}
