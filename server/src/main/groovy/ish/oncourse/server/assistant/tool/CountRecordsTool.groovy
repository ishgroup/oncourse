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
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.api.function.EntityFunctions
import ish.oncourse.server.api.v1.model.SearchCountDTO
import ish.oncourse.server.api.v1.model.SearchErrorDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.util.EntityUtil
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import javax.ws.rs.WebApplicationException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Counts the records of an entity that match an AQL search, like GET /list/count. A count holds no personal data,
 * whatever the entity.
 */
@CompileStatic
class CountRecordsTool implements AssistantTool {

    static final String NAME = 'count_records'
    static final String ENTITY = 'entity'
    static final String AQL = 'aql'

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
                (ENTITY): [type: 'string', description: 'onCourse entity to count, e.g. CourseClass, Course, Session, Enrolment, Contact, Room, Site'] as Map<String, Object>,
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
        if (!isEntity(entity)) {
            return "Unknown entity: '${entity}'. Use an onCourse entity name, e.g. CourseClass, Enrolment or Room.".toString()
        }
        return null
    }

    // the same lookup as /list/count: EntityUtil also resolves classes that aren't mapped Cayenne entities
    private boolean isEntity(String entity) {
        if (!(entity ==~ /[A-Za-z]+/)) {
            return false
        }
        try {
            Class clzz = EntityUtil.entityClassForName(entity.capitalize())
            return clzz != null && cayenneService.newReadonlyContext.entityResolver.getObjEntity(clzz) != null
        } catch (RuntimeException ignored) {
            return false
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
        String aql = input.get(AQL) instanceof String ? (input.get(AQL) as String) : null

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

    private static String entity(Map<String, Object> input) {
        Object entity = input.get(ENTITY)
        return entity instanceof String ? StringUtils.trimToNull(entity as String) : null
    }
}
