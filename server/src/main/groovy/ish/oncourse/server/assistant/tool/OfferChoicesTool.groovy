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
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Qualification
import ish.oncourse.server.cayenne.Room
import ish.oncourse.server.cayenne.Site
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.query.ObjectSelect
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import javax.ws.rs.WebApplicationException
import java.time.format.DateTimeFormatter

/**
 * A-23: when a request is ambiguous between records, e.g. "Which campus: Sydney or Parramatta?", shows the records
 * that match as choices under the reply, and the user clicks one. The model gives only the entity and an AQL search of
 * the candidates: the records are looked up as the user, and every label is built here from a record, so the model
 * never offers an option that no record backs (L-06). A choice sends the label with the record's reference as the
 * user's next message, e.g. "Sydney (site 2)", as the student choices of {@link StudentLookupTool} do: the tool calls
 * of a message aren't kept in the conversation.
 * <p>
 * Read-only, with the permission of viewing the entity's records and the same checks of what the search reads as
 * count_records. Not strict ({@link AssistantNonStrictTool}): it checks the shape of its input itself.
 */
@CompileStatic
class OfferChoicesTool implements AssistantNonStrictTool {

    static final String NAME = 'offer_choices'
    static final String ENTITY = 'entity'
    static final String AQL = 'aql'

    static final int MAX_CHOICES = 8
    // characters of each part of a label, e.g. a site's name
    static final int MAX_PART_CHARS = 60

    /**
     * Entities whose records can be offered, with the word that refers to one in a choice, e.g. "(class 7)", and the
     * question of the card
     */
    private static final Map<String, List<String>> ENTITIES_OFFERED = [
            Site         : ['site', 'Which site?'],
            Room         : ['room', 'Which room?'],
            Course       : ['course', 'Which course?'],
            CourseClass  : ['class', 'Which class?'],
            Qualification: ['qualification', 'Which qualification?'],
    ].asImmutable()

    static final List<String> ENTITIES = new ArrayList<String>(ENTITIES_OFFERED.keySet()).asImmutable()

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern('d MMM yyyy', Locale.ENGLISH)

    private final ICayenneService cayenneService
    private final AqlService aqlService
    private final CountRecordsTool countRecords

    @Inject
    OfferChoicesTool(ICayenneService cayenneService, AqlService aqlService, CountRecordsTool countRecords) {
        this.cayenneService = cayenneService
        this.aqlService = aqlService
        this.countRecords = countRecords
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return """\
Shows the records that match an AQL search as choices under your reply, for a clarifying question when the user's \
request could mean several records, e.g. which site or campus, which course or which class. Read-only. Give the \
entity, one of ${ENTITIES.join(', ')}, and a search of the candidates, e.g. Site "" for every site, Course \
"name contains 'first aid'", CourseClass "course.code is 'HLTAID011' and startDateTime after today". onCourse looks \
them up as the user and writes the choices from the records: never list options yourself that no tool found.
With several matches, ask in one short sentence which one the user means, and don't list them: the user clicks one, \
which comes as their next message with its reference, e.g. "Sydney · Sydney (site 2)" or "HLTAID011-1 Provide First \
Aid · 19 Dec 2026 (class 1)": use that record, by its id. With one match there is no card: use it without asking. With \
none, ask the user in words. For students use look_up_student, which shows its own choices.""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (ENTITY): [type: 'string', description: "Entity of the records to choose from, one of ${ENTITIES.join(', ')}".toString()] as Map<String, Object>,
                (AQL)   : [type: 'string', description: 'AQL search of the candidates, or "" for all records of the entity'] as Map<String, Object>,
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

    /**
     * Checks the shape of all of the input, as the tool isn't strict.
     */
    @Override
    String invalidInput(Map<String, Object> input) {
        if (input == null || !(input.get(ENTITY) instanceof String)) {
            return "Give the entity of the records to choose from, one of ${ENTITIES.join(', ')}.".toString()
        }
        if (entity(input) == null) {
            // the entity isn't quoted: it comes from the model, which may have read it in untrusted data
            return "Unknown entity. Offer records of one of ${ENTITIES.join(', ')}.".toString()
        }
        if (!(input.get(AQL) instanceof String)) {
            return 'Give the AQL search of the candidates as text, or "" for all records of the entity.'
        }
        if ((input.get(AQL) as String).length() > FilterListTool.MAX_AQL_CHARS) {
            return "The AQL search is too long, at most ${FilterListTool.MAX_AQL_CHARS} characters.".toString()
        }
        return null
    }

    /**
     * What the search reads, checked as count_records checks it: deny-listed data, data it can't check, student data.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return countRecords.dataAccess([(CountRecordsTool.ENTITY): entity(input), (CountRecordsTool.AQL): aql(input)] as Map<String, Object>)
    }

    /**
     * Viewing the entity's records.
     */
    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): entity(input)]
    }

    /**
     * @return the choices card and the matches for the model, or for one match or none only what the model is told
     * @throws AssistantToolException with the AQL compiler errors if the search is invalid: there is no card then
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        String entity = entity(input)
        String aql = aql(input)
        ObjectContext context = cayenneService.newReadonlyContext

        SearchCountDTO count
        try {
            count = EntityFunctions.validateAndCount(entity, aql, context, aqlService)
        } catch (WebApplicationException e) {
            ValidationErrorDTO error = e.response?.entity instanceof ValidationErrorDTO ? e.response.entity as ValidationErrorDTO : null
            throw new AssistantToolException(error?.errorMessage ?: "Can't search these records")
        }
        if (!count.valid) {
            throw new AssistantToolException(FilterListTool.invalidAql(count.errors).replace(FilterListTool.NAME, NAME))
        }
        if (count.count == 0) {
            return [matchCount: 0,
                    note      : 'Nothing matches the search. Ask the user in words, or check the search.'] as Map<String, Object>
        }

        Expression where = null
        if (aql) {
            CompilationResult compiled = aqlService.compile(aql, entityClass(entity), context)
            where = compiled.cayenneExpression.get()
        }
        List<List<Object>> matches = matches(entity, where, context)
        String noun = ENTITIES_OFFERED[entity][0]
        if (matches.size() == 1) {
            return [matchCount: 1,
                    match     : [id: matches[0][0], label: matches[0][1]],
                    note      : "Only this ${noun} matches: no need to ask, use it by its id.".toString()] as Map<String, Object>
        }
        List<AssistantCard.Choice> choices = matches.collect { List<Object> it ->
            new AssistantCard.Choice(it[1] as String, "${it[1]} (${noun} ${it[0]})".toString())
        }
        Map<String, Object> result = [
                matchCount: count.count,
                matches   : matches.collect { List<Object> it -> [id: it[0], label: it[1]] as Map<String, Object> },
                shown     : 'The matches are shown to the user as choices under your reply. Ask in one short sentence which one they mean; don\'t list them.',
        ] as Map<String, Object>
        if (count.count > MAX_CHOICES) {
            result.truncated = "Only the first ${MAX_CHOICES} of ${count.count} are shown: if the user's one may not be among them, ask for more detail instead, or narrow the search.".toString()
        }
        return new AssistantLink(AssistantCard.forChoices(ENTITIES_OFFERED[entity][1], choices), result)
    }

    /**
     * @return the first records the search matches, in the order their list would show them, each as [id, label]
     */
    private static List<List<Object>> matches(String entity, Expression where, ObjectContext context) {
        switch (entity) {
            case 'Site':
                return ObjectSelect.query(Site).where(where).orderBy(Site.NAME.ascInsensitive())
                        .limit(MAX_CHOICES).select(context).collect { Site it -> [AssistantLinks.id(it) as Object, label(it) as Object] as List<Object> }
            case 'Room':
                return ObjectSelect.query(Room).where(where).orderBy(Room.NAME.ascInsensitive())
                        .limit(MAX_CHOICES).select(context).collect { Room it -> [AssistantLinks.id(it) as Object, label(it) as Object] as List<Object> }
            case 'Course':
                return ObjectSelect.query(Course).where(where).orderBy(Course.CODE.ascInsensitive())
                        .limit(MAX_CHOICES).select(context).collect { Course it -> [AssistantLinks.id(it) as Object, label(it) as Object] as List<Object> }
            case 'CourseClass':
                return ObjectSelect.query(CourseClass).where(where).orderBy(CourseClass.START_DATE_TIME.asc())
                        .limit(MAX_CHOICES).select(context).collect { CourseClass it -> [AssistantLinks.id(it) as Object, label(it) as Object] as List<Object> }
            default:
                return ObjectSelect.query(Qualification).where(where).orderBy(Qualification.NATIONAL_CODE.asc())
                        .limit(MAX_CHOICES).select(context).collect { Qualification it -> [AssistantLinks.id(it) as Object, label(it) as Object] as List<Object> }
        }
    }

    static String label(Site site) {
        String suburb = part(site.suburb)
        return join([part(site.name), suburb && suburb != part(site.name) ? suburb : null])
    }

    static String label(Room room) {
        return join([part(room.name), part(room.site?.name)])
    }

    static String label(Course course) {
        return part("${course.code ?: ''} ${course.name ?: ''}".toString())
    }

    /**
     * e.g. "HLTAID011-1 Provide First Aid · 19 Dec 2026 · Sydney", the date in the class's time zone
     */
    static String label(CourseClass courseClass) {
        return join([part("${courseClass.uniqueCode ?: ''} ${courseClass.course?.name ?: ''}".toString()),
                     courseClass.startDateTime == null ? null : courseClass.start.format(DATE),
                     part(courseClass.room?.site?.name),
                     courseClass.isCancelled ? 'cancelled' : null])
    }

    static String label(Qualification qualification) {
        return part(PrefillNewCourseTool.describe(qualification))
    }

    private static String join(List<String> parts) {
        return parts.findAll { String it -> it }.join(' · ')
    }

    /**
     * @return the text as one line without control or invisible characters, at most {@link #MAX_PART_CHARS}: a label
     * is sent as the user's message when it is clicked
     */
    static String part(String text) {
        String line = StringUtils.normalizeSpace((text ?: '').replaceAll(/[\p{Cc}\p{Cf}\p{Zl}\p{Zp}\p{Co}\p{Cn}]+/, ' '))
        if (line.length() > MAX_PART_CHARS) {
            line = line.substring(0, MAX_PART_CHARS - 1).trim() + '…'
        }
        return line ?: null
    }

    private static Class entityClass(String entity) {
        switch (entity) {
            case 'Site': return Site
            case 'Room': return Room
            case 'Course': return Course
            case 'CourseClass': return CourseClass
            default: return Qualification
        }
    }

    /**
     * @return the entity as listed, matched ignoring case, or null if its records can't be offered
     */
    static String entity(Map<String, Object> input) {
        Object entity = input?.get(ENTITY)
        String trimmed = entity instanceof String ? StringUtils.trimToNull(entity as String) : null
        return trimmed ? ENTITIES.find { String it -> it.equalsIgnoreCase(trimmed) } : null
    }

    private static String aql(Map<String, Object> input) {
        Object aql = input?.get(AQL)
        return aql instanceof String ? StringUtils.trimToEmpty(aql as String) : ''
    }
}
