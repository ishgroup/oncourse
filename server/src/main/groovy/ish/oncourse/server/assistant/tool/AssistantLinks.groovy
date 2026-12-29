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
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Enrolment
import ish.oncourse.server.cayenne.Invoice
import ish.oncourse.server.cayenne.Lead
import ish.oncourse.server.cayenne.Room
import ish.oncourse.server.cayenne.Site
import org.apache.cayenne.Cayenne
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.Persistent
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * The records the onCourse Assistant links to: their routes in the app, the REST API operation that views them, and
 * how the model refers to them. Records of other entities are never linked; deny-listed ones are not in the list.
 */
@CompileStatic
class AssistantLinks {

    /**
     * The id a view operation is checked with before the record is looked up: the permission depends on the entity only
     */
    static final String ANY_ID = '0'

    static final String ENTITY = 'entity'
    static final String REFERENCE = 'reference'

    static final int MAX_REFERENCE_LENGTH = 100

    /**
     * For the result of every link tool: the model said it had opened the screen
     */
    static final String NOT_OPENED = "Nothing is open yet: say that the link below opens it, never that you opened it."

    /**
     * Linked entities, with their route and API path segment
     */
    private static final Map<String, List<String>> RECORDS = [
            Contact    : ['/contact', 'contact'],
            Course     : ['/course', 'course'],
            CourseClass: ['/class', 'courseClass'],
            Invoice    : ['/invoice', 'invoice'],
            Enrolment  : ['/enrolment', 'enrolment'],
            Lead       : ['/lead', 'lead'],
            Room       : ['/room', 'room'],
            Site       : ['/site', 'site'],
    ]

    static final List<String> ENTITIES = new ArrayList<String>(RECORDS.keySet()).asImmutable()

    /**
     * How the model refers to the records of each entity, for the tools' descriptions
     */
    static final String REFERENCES = 'Invoice: the invoice number, e.g. 304; Course: the course code, e.g. HLTAID011; ' +
            'CourseClass: the class code, course code and class code joined by a dash, e.g. HLTAID011-3; ' +
            'Course and CourseClass also: id: and the record id, e.g. id:12, as a page note gives it; ' +
            'Contact, Enrolment, Lead, Room and Site: the record id.'

    /**
     * A reference of a course or class by its id, e.g. id:12, as the note of the user's page gives it. A course code
     * can't hold a colon, nor a class reference, so it is never taken for one
     */
    private static final Pattern ID_REFERENCE = ~/^id:(\d{1,18})$/

    /**
     * @return the reference of a course or class by its id, e.g. id:12
     */
    static String idReference(Long id) {
        return "id:${id}".toString()
    }

    /**
     * @return the entity as listed, matched ignoring case, or null if it isn't linked
     */
    static String entity(Object value) {
        String entity = value instanceof String ? StringUtils.trimToNull(value as String) : null
        return entity ? ENTITIES.find { String it -> it.equalsIgnoreCase(entity) } : null
    }

    static String reference(Object value) {
        return value instanceof String || value instanceof Number ? StringUtils.trimToNull(value.toString()) : null
    }

    /**
     * Checks the reference's form, without reading records.
     *
     * @return what is wrong with it, for the model, or null if it is valid. It doesn't quote the reference
     */
    static String invalidReference(String entity, String reference) {
        if (!reference) {
            return "Give the reference of the ${entity} record. ${REFERENCES}".toString()
        }
        if (reference.length() > MAX_REFERENCE_LENGTH) {
            return 'The reference is too long.'
        }
        if (idOf(entity, reference) != null) {
            return null
        }
        switch (entity) {
            case 'Course':
                return null
            case 'CourseClass':
                return reference.contains('-') ? null : "Give the class code as the course code and the class code joined by a dash, e.g. HLTAID011-3."
            case 'Invoice':
                return reference ==~ /\d{1,18}/ ? null : 'Give the invoice number, e.g. 304.'
            default:
                return reference ==~ /\d{1,18}/ ? null : "Give the id of the ${entity} record, a number.".toString()
        }
    }

    /**
     * @return the route that opens the record, e.g. /invoice/12
     */
    static String route(String entity, Long id) {
        return "${RECORDS[entity][0]}/${id}".toString()
    }

    /**
     * The REST API operation that views a record: its permission is the one of opening the record.
     *
     * @param id the record's id, or {@link #ANY_ID} before it is looked up
     */
    static LinkOperation view(String entity, String id) {
        return new LinkOperation("/v1/list/entity/${RECORDS[entity][1]}/${id}".toString(), HttpMethod.GET)
    }

    /**
     * The view operation to check before the record is looked up: with its id when the reference is one.
     */
    static LinkOperation viewBeforeLookup(String entity, String reference) {
        if (byId(entity)) {
            return view(entity, reference ==~ /\d{1,18}/ ? reference : ANY_ID)
        }
        return view(entity, idOf(entity, reference) ?: ANY_ID)
    }

    /**
     * @return the id of a course or class reference by its id, e.g. 12 of id:12, or null if it isn't one
     */
    private static String idOf(String entity, String reference) {
        if (reference == null || !(entity in ['Course', 'CourseClass'])) {
            return null
        }
        Matcher matcher = ID_REFERENCE.matcher(reference)
        return matcher.matches() ? matcher.group(1) : null
    }

    private static boolean byId(String entity) {
        return !(entity in ['Course', 'CourseClass', 'Invoice'])
    }

    /**
     * Looks up the record by the model's reference.
     *
     * @throws AssistantToolException if there is no such record
     */
    static Persistent find(String entity, String reference, ObjectContext context) throws AssistantToolException {
        Persistent record = lookup(entity, reference, context)
        if (record == null) {
            throw new AssistantToolException("There is no ${entity} record ${reference}. ${REFERENCES}".toString())
        }
        return record
    }

    private static Persistent lookup(String entity, String reference, ObjectContext context) {
        String id = idOf(entity, reference)
        if (id != null) {
            return SelectById.query(entity == 'Course' ? Course : CourseClass, Long.valueOf(id)).selectOne(context) as Persistent
        }
        switch (entity) {
            case 'Invoice':
                return ObjectSelect.query(Invoice).where(Invoice.INVOICE_NUMBER.eq(Long.valueOf(reference))).selectFirst(context)
            case 'Course':
                return ObjectSelect.query(Course).where(Course.CODE.eq(reference)).selectFirst(context)
            case 'CourseClass':
                // course codes may have dashes too: try each place the course code may end
                for (int dash = reference.indexOf('-'); dash > 0 && dash < reference.length() - 1; dash = reference.indexOf('-', dash + 1)) {
                    CourseClass courseClass = ObjectSelect.query(CourseClass)
                            .where(CourseClass.COURSE.dot(Course.CODE).eq(reference.substring(0, dash)))
                            .and(CourseClass.CODE.eq(reference.substring(dash + 1)))
                            .selectFirst(context)
                    if (courseClass != null) {
                        return courseClass
                    }
                }
                return null
            default:
                return SelectById.query(entityClass(entity), Long.valueOf(reference)).selectOne(context) as Persistent
        }
    }

    private static Class<? extends Persistent> entityClass(String entity) {
        switch (entity) {
            case 'Contact':
                return Contact
            case 'Enrolment':
                return Enrolment
            case 'Lead':
                return Lead
            case 'Room':
                return Room
            case 'Site':
                return Site
            default:
                throw new IllegalArgumentException("Not linked by id: ${entity}")
        }
    }

    static Long id(Persistent record) {
        return Cayenne.longPKForObject(record)
    }

    /**
     * @return what the record is called on its card, e.g. "Invoice 304" or a contact's name. It may be personal data,
     * which only the user sees. A record without what it is called by, e.g. a room without a name, is called by its
     * entity and id, e.g. "room 12"
     */
    static String name(Persistent record) {
        String name = null
        switch (record) {
            case Contact:
                name = named((record as Contact).fullName)
                break
            case Course:
                Course course = record as Course
                name = named(course.code, course.name)
                break
            case CourseClass:
                name = named('class', (record as CourseClass).uniqueCode)
                break
            case Invoice:
                name = named('Invoice', (record as Invoice).invoiceNumber?.toString())
                break
            case Enrolment:
                Enrolment enrolment = record as Enrolment
                name = named('enrolment of', enrolment.student?.contact?.fullName, 'in', enrolment.courseClass?.uniqueCode)
                break
            case Lead:
                name = named('lead of', (record as Lead).customer?.fullName)
                break
            case Room:
                name = named('room', (record as Room).name)
                break
            case Site:
                name = named('site', (record as Site).name)
                break
        }
        return name ?: "${LABELS[record.objectId.entityName] ?: record.objectId.entityName} ${id(record)}".toString()
    }

    /**
     * How a record without a name is called, with its id
     */
    private static final Map<String, String> LABELS = [
            Contact    : 'contact',
            Course     : 'course',
            CourseClass: 'class',
            Invoice    : 'invoice',
            Enrolment  : 'enrolment',
            Lead       : 'lead',
            Room       : 'room',
            Site       : 'site',
    ]

    /**
     * @return the parts joined by spaces, or null if any of them is blank
     */
    private static String named(String... parts) {
        return parts.any { String it -> StringUtils.isBlank(it) } ? null : parts*.trim().join(' ')
    }
}
