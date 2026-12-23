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
import ish.oncourse.aql.ImplicitRead
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.exp.parser.ASTAdd
import org.apache.cayenne.exp.parser.ASTAnd
import org.apache.cayenne.exp.parser.ASTBetween
import org.apache.cayenne.exp.parser.ASTCurrentDate
import org.apache.cayenne.exp.parser.ASTCurrentTime
import org.apache.cayenne.exp.parser.ASTCurrentTimestamp
import org.apache.cayenne.exp.parser.ASTDbPath
import org.apache.cayenne.exp.parser.ASTDivide
import org.apache.cayenne.exp.parser.ASTEnum
import org.apache.cayenne.exp.parser.ASTEqual
import org.apache.cayenne.exp.parser.ASTFalse
import org.apache.cayenne.exp.parser.ASTGreater
import org.apache.cayenne.exp.parser.ASTGreaterOrEqual
import org.apache.cayenne.exp.parser.ASTIn
import org.apache.cayenne.exp.parser.ASTLess
import org.apache.cayenne.exp.parser.ASTLessOrEqual
import org.apache.cayenne.exp.parser.ASTLike
import org.apache.cayenne.exp.parser.ASTLikeIgnoreCase
import org.apache.cayenne.exp.parser.ASTList
import org.apache.cayenne.exp.parser.ASTMod
import org.apache.cayenne.exp.parser.ASTMultiply
import org.apache.cayenne.exp.parser.ASTNamedParameter
import org.apache.cayenne.exp.parser.ASTNegate
import org.apache.cayenne.exp.parser.ASTNot
import org.apache.cayenne.exp.parser.ASTNotBetween
import org.apache.cayenne.exp.parser.ASTNotEqual
import org.apache.cayenne.exp.parser.ASTNotIn
import org.apache.cayenne.exp.parser.ASTNotLike
import org.apache.cayenne.exp.parser.ASTNotLikeIgnoreCase
import org.apache.cayenne.exp.parser.ASTObjPath
import org.apache.cayenne.exp.parser.ASTOr
import org.apache.cayenne.exp.parser.ASTPath
import org.apache.cayenne.exp.parser.ASTScalar
import org.apache.cayenne.exp.parser.ASTSubtract
import org.apache.cayenne.exp.parser.ASTTrue
import org.apache.cayenne.exp.parser.SimpleNode
import org.apache.cayenne.map.DbEntity
import org.apache.cayenne.map.DbRelationship
import org.apache.cayenne.map.EntityResolver
import org.apache.cayenne.map.ObjEntity
import org.apache.cayenne.map.ObjRelationship

/**
 * Which records an AQL search reads: its root entity, every entity its paths go through, from the compiled
 * Cayenne expression, and the entities of the tags, custom fields and synthetic attributes it names, which the compiler
 * reports as {@link ImplicitRead}s as some of them compile into lists of ids. An AQL search can filter on fields of
 * related records, so a count of classes can still tell whether a contact with some email is enrolled. Tags and custom
 * fields belong to their entity: a tag of a contact is student data. The expression's nodes are checked against a list
 * of the node types AQL builds, so a node the check doesn't know refuses the search. Every entity is classified by
 * explicit lists:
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
            'Tag', 'CustomFieldType', 'Country', 'Language', 'FundingSource',
    ] as Set<String>

    /**
     * Synthetic attributes of tags and checklists: they read the tags of their entity.
     */
    static final Set<String> TAGGING_ATTRIBUTES = ['tags', 'taggingRelations', 'checkedTasks', 'uncheckedTasks',
                                                   'completedChecklists', 'notCompletedChecklists'] as Set<String>

    /**
     * Other synthetic attributes the assistant may search, by entity and name, with the entities they read beside their
     * own. Any other synthetic attribute runs queries the check can't see, so it refuses the search.
     */
    static final Map<String, List<String>> SYNTHETIC_ATTRIBUTES = [
            'CourseClass.enrolmentCount' : ['Enrolment'],
            'CourseClass.isMaxEnrolments': ['Enrolment'],
            'CourseClass.isMinEnrolments': ['Enrolment'],
            'CourseClass.sessionsCount'  : ['Session'],
    ].asImmutable()

    /**
     * Entities whose records belong to a record of another entity, e.g. ContactCustomField to Contact: a path from
     * that entity into them reads its data, so they are classified as it. A path into one of these bases itself, e.g.
     * from a custom field type to its custom fields, reads records of any entity, so it can't be checked.
     */
    static final Set<String> OWNED_ENTITIES = ['CustomField', 'TagRelation'] as Set<String>

    /**
     * Node types of a compiled AQL search the check understands, beside paths: their children are other nodes.
     */
    private static final Set<Class> KNOWN_NODES = [
            ASTAnd, ASTOr, ASTNot,
            ASTEqual, ASTNotEqual, ASTLess, ASTLessOrEqual, ASTGreater, ASTGreaterOrEqual,
            ASTIn, ASTNotIn, ASTBetween, ASTNotBetween,
            ASTLike, ASTNotLike, ASTLikeIgnoreCase, ASTNotLikeIgnoreCase,
            ASTAdd, ASTSubtract, ASTMultiply, ASTDivide, ASTMod, ASTNegate,
            ASTTrue, ASTFalse, ASTCurrentDate, ASTCurrentTime, ASTCurrentTimestamp,
    ] as Set<Class>

    /**
     * Value nodes: they hold values, which read no records.
     */
    private static final Set<Class> VALUE_NODES = [ASTScalar, ASTList, ASTEnum, ASTNamedParameter] as Set<Class>

    /**
     * @param root the entity searched
     * @param expression the compiled search, or null for all records or an invalid search
     * @return what the search reads
     */
    static ToolDataAccess of(ObjEntity root, Expression expression, EntityResolver resolver) {
        return of(root, expression, Collections.<ImplicitRead>emptySet(), resolver)
    }

    /**
     * @param root the entity searched
     * @param expression the compiled search, or null for all records or an invalid search
     * @param implicitReads the tags, custom fields and synthetic attributes the search reads, from its compilation
     * @return what the search reads
     */
    static ToolDataAccess of(ObjEntity root, Expression expression, Set<ImplicitRead> implicitReads, EntityResolver resolver) {
        Set<String> entities = new LinkedHashSet<>()
        entities.add(root.name)
        boolean resolved = expression == null || collect(expression, root, resolver, entities)
        for (ImplicitRead read : implicitReads) {
            boolean readResolved = addImplicitRead(read, entities)
            resolved = resolved && readResolved
        }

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
        return new ToolDataAccess(null, null, null, studentData, new TreeSet<String>(entities))
    }

    /**
     * Adds the entities the paths of the expression go through.
     *
     * @return false if a path can't be resolved
     */
    private static boolean collect(Expression expression, ObjEntity root, EntityResolver resolver, Set<String> entities) {
        if (expression.class == ASTObjPath || expression.class == ASTDbPath) {
            return addPath(expression as ASTPath, root, resolver, entities)
        }
        if (VALUE_NODES.contains(expression.class)) {
            return true
        }
        // anything else, e.g. a lazy node left unresolved, a subquery or a function, can't be checked
        if (!KNOWN_NODES.contains(expression.class)) {
            return false
        }
        SimpleNode node = expression as SimpleNode
        boolean resolved = true
        for (int i = 0; i < node.jjtGetNumChildren(); i++) {
            Object child = node.jjtGetChild(i)
            boolean childResolved = child instanceof Expression && collect(child as Expression, root, resolver, entities)
            resolved = resolved && childResolved
        }
        return resolved
    }

    /**
     * Adds the entity of a tag, custom field or synthetic attribute, and the entities the synthetic attribute reads.
     *
     * @return false if it reads data the check doesn't know
     */
    private static boolean addImplicitRead(ImplicitRead read, Set<String> entities) {
        if (read.kind == ImplicitRead.Kind.TAG || read.kind == ImplicitRead.Kind.CUSTOM_FIELD
                || TAGGING_ATTRIBUTES.contains(read.attribute)) {
            entities.add(read.entity)
            return true
        }
        List<String> reads = SYNTHETIC_ATTRIBUTES.get(read.entity + '.' + read.attribute)
        if (reads == null) {
            return false
        }
        entities.add(read.entity)
        entities.addAll(reads)
        return true
    }

    /**
     * @return true if the entity is one of {@link #OWNED_ENTITIES} for a single entity, e.g. ContactCustomField
     */
    private static boolean owned(ObjEntity entity) {
        for (ObjEntity it = entity.superEntity; it != null; it = it.superEntity) {
            if (OWNED_ENTITIES.contains(it.name)) {
                return true
            }
        }
        return false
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
                if (OWNED_ENTITIES.contains(entity.name)) {
                    return false
                }
                // a custom field or tag relation is classified as its record, which is already added
                if (!owned(entity)) {
                    entities.add(entity.name)
                }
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
                // the table of custom fields or tag relations holds those of every entity, so it can't be checked
                if (mapped.any { ObjEntity it -> OWNED_ENTITIES.contains(it.name) || owned(it) }) {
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
