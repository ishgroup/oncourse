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
import ish.oncourse.aql.AqlService
import ish.oncourse.aql.CompilationResult
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.api.function.EntityFunctions
import ish.oncourse.server.api.v1.model.SearchCountDTO
import ish.oncourse.server.api.v1.model.SearchErrorDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.util.EntityUtil
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.map.ObjEntity
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import javax.ws.rs.WebApplicationException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Counts the records of an entity that match an AQL search, like GET /list/count. It counts only the entities in
 * {@link #COUNTABLE}. A count itself holds no personal data, but a search can filter on personal data or follow
 * relations into other records, so {@link #dataAccess} reports every entity the search reads (see {@link AqlDataAccess}).
 */
@CompileStatic
class CountRecordsTool implements AssistantTool {

    static final String NAME = 'count_records'
    static final String ENTITY = 'entity'
    static final String AQL = 'aql'

    /**
     * Entities the tool counts. Counts of the ones with personal data (see {@link AqlDataAccess#STUDENT_DATA}) are
     * student data.
     */
    static final List<String> COUNTABLE = ['CourseClass', 'Course', 'Session', 'Room', 'Site', 'Module',
                                           'Qualification', 'Faculty', 'Enrolment', 'Contact', 'Invoice',
                                           'WaitingList', 'Lead', 'Application'].asImmutable()

    private final ICayenneService cayenneService
    private final AqlService aqlService

    @Inject
    CountRecordsTool(ICayenneService cayenneService, AqlService aqlService) {
        this.cayenneService = cayenneService
        this.aqlService = aqlService
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Counts the onCourse records of an entity that match an AQL search, as the current user. Read-only. \
Returns the count, or the AQL errors when the search is invalid, so you can correct it and call again.
AQL examples for CourseClass: "startDateTime next week", "startDateTime after today and isCancelled is false", \
"course.code is 'HLTAID011'", "room.site.name is 'Sydney'". Other date words: today, tomorrow, this week, \
next month; dates are written 2026-12-01. Combine conditions with and / or. Use an empty aql to count all records.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (ENTITY): [type: 'string', description: "onCourse entity to count, one of ${COUNTABLE.join(', ')}".toString()] as Map<String, Object>,
                (AQL)   : [type: 'string', description: 'AQL search the records must match, or an empty string for all records'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.READ
    }

    @Override
    String getApiPath() {
        return '/v1/list/count'
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.GET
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
    String invalidInput(Map<String, Object> input) {
        String entity = entity(input)
        if (!entity) {
            return 'Give the entity to count, e.g. CourseClass.'
        }
        if (objEntity(entity, cayenneService.newReadonlyContext) == null) {
            return "Unknown entity: '${entity}'. Count one of ${COUNTABLE.join(', ')}.".toString()
        }
        return null
    }

    /**
     * The entity, and every entity the search reads through its paths. Compiled with the same compiler as the count,
     * so it sees the same search. An invalid search still reads the entity: the count only returns its errors, but
     * a count of a student-data entity must still be refused while the college doesn't allow student data.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        ObjectContext context = cayenneService.newReadonlyContext
        ObjEntity root = objEntity(entity(input), context)
        if (!COUNTABLE.contains(root.name)) {
            return new ToolDataAccess(null, null, "count_records can't count ${root.name} records. It counts ${COUNTABLE.join(', ')}.".toString(),
                    new TreeSet<String>())
        }
        String aql = aql(input)
        Expression expression = null
        if (aql?.trim()) {
            CompilationResult compiled = aqlService.compile(aql, root.javaClass, context)
            if (compiled.lexerErrors || compiled.errors || !compiled.cayenneExpression.present) {
                return AqlDataAccess.of(root, null, context.entityResolver)
            }
            expression = compiled.cayenneExpression.get()
        }
        return AqlDataAccess.of(root, expression, context.entityResolver)
    }

    // the same lookup as /list/count: EntityUtil also resolves classes that aren't mapped Cayenne entities
    private static ObjEntity objEntity(String entity, ObjectContext context) {
        if (!(entity ==~ /[A-Za-z]+/)) {
            return null
        }
        try {
            Class clzz = EntityUtil.entityClassForName(entity.capitalize())
            return clzz == null ? null : context.entityResolver.getObjEntity(clzz)
        } catch (RuntimeException ignored) {
            return null
        }
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(ENTITY): entity(input)]
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        String entity = entity(input)
        if (!entity) {
            throw new AssistantToolException('Give the entity to count, e.g. CourseClass')
        }
        String aql = aql(input)

        SearchCountDTO count
        try {
            count = EntityFunctions.validateAndCount(entity, aql, cayenneService.newReadonlyContext, aqlService)
        } catch (WebApplicationException e) {
            // unknown entity, or a search is required for it
            ValidationErrorDTO error = e.response?.entity instanceof ValidationErrorDTO ? e.response.entity as ValidationErrorDTO : null
            throw new AssistantToolException(error?.errorMessage ?: "Can't count ${entity} records".toString())
        }

        Map<String, Object> result = [entity: entity] as Map<String, Object>
        if (count.valid) {
            result.count = count.count
            result.asOf = ZonedDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        } else {
            result.validAql = false
            result.errors = count.errors.collect { SearchErrorDTO it ->
                [message: it.message, line: it.line, position: it.position]
            }
        }
        return result
    }

    private static String aql(Map<String, Object> input) {
        return input.get(AQL) instanceof String ? (input.get(AQL) as String) : null
    }

    private static String entity(Map<String, Object> input) {
        Object entity = input.get(ENTITY)
        return entity instanceof String ? StringUtils.trimToNull(entity as String) : null
    }
}
