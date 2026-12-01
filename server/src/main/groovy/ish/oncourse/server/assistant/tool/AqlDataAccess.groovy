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
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.exp.parser.ASTDbPath
import org.apache.cayenne.exp.parser.ASTObjPath
import org.apache.cayenne.exp.parser.ASTPath
import org.apache.cayenne.map.DbEntity
import org.apache.cayenne.map.DbRelationship
import org.apache.cayenne.map.EntityResolver
import org.apache.cayenne.map.ObjEntity
import org.apache.cayenne.map.ObjRelationship

/**
 * Which records an AQL search reads: its root entity and every entity its paths go through, from the compiled
 * Cayenne expression. An AQL search can filter on fields of related records, so a count of classes can still tell
 * whether a contact with some email is enrolled. Every entity is classified by explicit lists:
 * <ul>
 *     <li>deny-listed ({@link AssistantDenyList#ENTITIES}): refused for every user;</li>
 *     <li>student data: personal data of students and other contacts, read only when the college allows it;</li>
 *     <li>other data the assistant may read;</li>
 *     <li>anything else, or a path that can't be resolved: refused, as it can't be checked.</li>
 * </ul>
 */
@CompileStatic
class AqlDataAccess {

    /**
     * Entities with personal data of students, tutors or other contacts.
     */
    static final Set<String> STUDENT_DATA = [
            'Contact', 'Student', 'Tutor', 'ContactRelation', 'StudentConcession', 'ContactTagRelation',
            'Enrolment', 'EnrolmentTagRelation', 'Attendance', 'TutorAttendance', 'AssessmentSubmission',
            'AssessmentClassTutor',
            'AbstractInvoice', 'Invoice', 'Quote', 'AbstractInvoiceLine', 'InvoiceLine', 'QuoteLine', 'InvoiceDueDate',
            'AbstractInvoiceTagRelation',
            'WaitingList', 'WaitingListSite', 'WaitingListTagRelation',
            'Lead', 'LeadItem', 'LeadSite', 'LeadTagRelation',
            'Application', 'ApplicationTagRelation',
    ] as Set<String>

    /**
     * Entities without personal data the assistant may read: the schedule and its reference data.
     */
    static final Set<String> OTHER_DATA = [
            'CourseClass', 'CourseClassTagRelation', 'CourseClassTutor', 'DefinedTutorRole',
            'Course', 'CourseTagRelation', 'CourseModule', 'CourseUnavailableRuleRelation',
            'Session', 'SessionModule',
            'Room', 'RoomTagRelation', 'RoomUnavailableRuleRelation',
            'Site', 'SiteTagRelation', 'SiteUnavailableRuleRelation',
            'Faculty', 'FacultyTagRelation',
            'Module', 'Qualification', 'TrainingPackage',
            'Assessment', 'AssessmentClass', 'AssessmentClassModule',
            'UnavailableRule', 'UnavailableRuleRelation',
            'Tag', 'TagRelation', 'Country', 'Language', 'FundingSource',
    ] as Set<String>

    /**
     * @param root the entity searched
     * @param expression the compiled search, or null for all records
     * @return what the search reads
     */
    static ToolDataAccess of(ObjEntity root, Expression expression, EntityResolver resolver) {
        Set<String> entities = new LinkedHashSet<>()
        entities.add(root.name)
        boolean resolved = expression == null || collect(expression, root, resolver, entities)

        SortedSet<String> studentData = new TreeSet<>()
        SortedSet<String> unknown = new TreeSet<>()
        for (String entity : entities) {
            String denied = AssistantDenyList.ENTITIES.get(entity.toLowerCase())
            if (denied) {
                return new ToolDataAccess(denied, entity, null, studentData)
            }
            if (STUDENT_DATA.contains(entity)) {
                studentData.add(entity)
            } else if (!OTHER_DATA.contains(entity)) {
                unknown.add(entity)
            }
        }
        if (!resolved) {
            return new ToolDataAccess(null, null, 'The search uses fields the onCourse Assistant can\'t check. ' +
                    'Search with plain fields and relations of the entity.', studentData)
        }
        if (unknown) {
            return new ToolDataAccess(null, null, "The search reads ${unknown.join(', ')} records, which the onCourse " +
                    'Assistant can\'t search. Search without them.', studentData)
        }
        return new ToolDataAccess(null, null, null, studentData)
    }

    /**
     * Adds the entities the paths of the expression go through.
     *
     * @return false if a path can't be resolved
     */
    private static boolean collect(Expression expression, ObjEntity root, EntityResolver resolver, Set<String> entities) {
        if (expression instanceof ASTPath) {
            return addPath(expression as ASTPath, root, resolver, entities)
        }
        boolean resolved = true
        for (int i = 0; i < expression.operandCount; i++) {
            Object operand = expression.getOperand(i)
            if (operand instanceof Expression) {
                boolean operandResolved = collect(operand as Expression, root, resolver, entities)
                resolved = resolved && operandResolved
            }
        }
        return resolved
    }

    private static boolean addPath(ASTPath path, ObjEntity root, EntityResolver resolver, Set<String> entities) {
        List<String> segments = segments(path)
        if (segments == null) {
            return false
        }
        if (path instanceof ASTObjPath) {
            return addObjPath(segments, root, entities)
        }
        if (path instanceof ASTDbPath) {
            return addDbPath(segments, root.dbEntity, resolver, entities)
        }
        return false
    }

    /**
     * @return names in the path, with aliases replaced by their paths and outer join marks removed, or null
     */
    private static List<String> segments(ASTPath path) {
        String value = path.path
        if (!value) {
            return null
        }
        List<String> segments = []
        for (String segment : value.split('\\.')) {
            String name = segment.endsWith('+') ? segment.substring(0, segment.length() - 1) : segment
            String alias = path.pathAliases?.get(name)
            if (alias != null) {
                segments.addAll(alias.split('\\.').collect { String it -> it.endsWith('+') ? it.substring(0, it.length() - 1) : it })
            } else {
                segments.add(name)
            }
        }
        return segments.any { String it -> !it } ? null : segments
    }

    private static boolean addObjPath(List<String> segments, ObjEntity root, Set<String> entities) {
        ObjEntity entity = root
        for (int i = 0; i < segments.size(); i++) {
            ObjRelationship relationship = entity.getRelationship(segments[i])
            if (relationship != null) {
                entity = relationship.targetEntity as ObjEntity
                if (entity == null) {
                    return false
                }
                entities.add(entity.name)
            } else if (entity.getAttribute(segments[i]) != null) {
                // an attribute ends the path
                return i == segments.size() - 1
            } else {
                return false
            }
        }
        return true
    }

    private static boolean addDbPath(List<String> segments, DbEntity root, EntityResolver resolver, Set<String> entities) {
        DbEntity entity = root
        for (int i = 0; i < segments.size(); i++) {
            DbRelationship relationship = entity?.getRelationship(segments[i])
            if (relationship != null) {
                entity = relationship.targetEntity as DbEntity
                if (entity == null) {
                    return false
                }
                // every entity stored in the table: a table may hold several, e.g. invoices and quotes
                Collection<ObjEntity> mapped = resolver.objEntities.findAll { ObjEntity it -> it.dbEntityName == entity.name }
                if (mapped.isEmpty()) {
                    return false
                }
                mapped.each { ObjEntity it -> entities.add(it.name) }
            } else if (entity?.getAttribute(segments[i]) != null) {
                return i == segments.size() - 1
            } else {
                return false
            }
        }
        return true
    }
}
