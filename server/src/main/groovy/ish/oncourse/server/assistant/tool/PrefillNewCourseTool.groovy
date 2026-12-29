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
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.cayenne.Course
import ish.oncourse.server.cayenne.Qualification
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.query.ObjectSelect

import javax.ws.rs.HttpMethod
import java.util.regex.Pattern

/**
 * Opens the new course screen prefilled with what the user asked for: the name, the code, whether it is a traineeship,
 * and the qualification, which is looked up in onCourse, never taken from the model's text. The values travel on the
 * card (see {@link AssistantPrefillTool}). Nothing is saved: the user reviews the course, completes it and saves it.
 * <p>
 * L-06: the model never invents a code or a qualification. The code must be one the user wrote in the conversation, and
 * the words of the qualification must be the user's, or the assistant's earlier answer's, which lists the
 * qualifications a search matched; else the field is left for the user. The tool takes no fee, units or other course
 * details: the user fills them in.
 */
@CompileStatic
class PrefillNewCourseTool implements AssistantPrefillTool {

    static final String NAME = 'prefill_new_course'
    static final String SCREEN = 'new_course'
    static final String ROUTE = '/course/new'

    static final String COURSE_NAME = 'name'
    static final String CODE = 'code'
    static final String TRAINEESHIP = 'traineeship'
    static final String QUALIFICATION = 'qualification'

    // the operations of the course screen's Save of a new course, and of viewing a qualification
    static final LinkOperation CREATE = new LinkOperation('/v1/list/entity/course', HttpMethod.POST)
    static final LinkOperation VIEW_QUALIFICATION = new LinkOperation("/v1/list/entity/qualification/${AssistantLinks.ANY_ID}".toString(), HttpMethod.GET)

    // as the course screen checks the code on Save (CourseApiService)
    static final String CODE_PATTERN = /\w+(\.\w+)*/
    static final int MAX_CODE_CHARS = 128
    static final int MAX_QUALIFICATION_CHARS = 200
    // qualifications a search shows the model to ask the user about
    static final int MAX_CHOICES = 8
    // qualifications a search reads
    static final int MAX_MATCHES = 50
    // words of a qualification's title searched for
    static final int MAX_WORDS = 8

    /**
     * Words of a qualification's level, and others that name no particular qualification: the model may add them to
     * the user's words, e.g. "Certificate IV in Fashion Design" for "Fashion Design"
     */
    static final Set<String> LEVEL_WORDS = ['certificate', 'diploma', 'advanced', 'graduate', 'bachelor', 'master',
                                            'masters', 'degree', 'associate', 'vocational', 'course', 'qualification',
                                            'i', 'ii', 'iii', 'iv', 'v', 'vi', '1', '2', '3', '4', '5', '6', '8',
                                            'in', 'of', 'and', 'the', 'a', 'an', 'for'].asImmutable() as Set<String>

    static final String CODE_NOT_GIVEN = 'Refused: the user never wrote that course code. Never invent a course code ' +
            '(L-06): call again with code "" so the user fills it in, or ask the user for the code.'
    static final String QUALIFICATION_NOT_GIVEN = 'Refused: the user never named that qualification in their messages. ' +
            'Never choose or invent a qualification (L-06), also not one your earlier answer listed: call again with ' +
            'the qualification in the user\'s own words, or ask the user to reply with its national code, or call again ' +
            'with qualification "" so they pick it themselves.'

    private final ICayenneService cayenneService

    @Inject
    PrefillNewCourseTool(ICayenneService cayenneService) {
        this.cayenneService = cayenneService
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Opens the new course screen prefilled with what the user asked for, as a card under your reply that the user clicks: \
the course name, its code, whether it is a traineeship, and its qualification. Use it when the user asks you to \
create, add or set up a course or a traineeship, e.g. "Create a new traineeship course with the Fashion Design \
qualification". It never saves anything: the user reviews the course, completes it and saves it. onCourse builds the \
link: never write URLs yourself. It is refused when the user's role can't create courses.
name: the course name, as the user gave or implied it, e.g. "Fashion Design Traineeship".
code: the course code exactly as the user wrote it: letters, numbers and _, parts joined by full stops; "" if the user \
gave none. Never make one up: a code the user didn't write is refused.
traineeship: true for a traineeship.
qualification: the qualification as the user named it, by its national code, e.g. MST40519, or its title, e.g. \
"Fashion Design"; "" for none. onCourse looks it up; never choose one the user didn't name. When several match, ask \
the user to reply with the national code of the one they mean, and call again with the code they write: a code only \
your answer listed is refused. When none matches, say so: it may be a college's own qualification, not on \
training.gov.au. Fees, units and other course details aren't prefilled: the user adds them.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (COURSE_NAME)  : [type: 'string', description: 'The course name'] as Map<String, Object>,
                (CODE)         : [type: 'string', description: 'The course code, or "" if the user gave none'] as Map<String, Object>,
                (TRAINEESHIP)  : [type: 'boolean', description: 'True for a traineeship'] as Map<String, Object>,
                (QUALIFICATION): [type: 'string', description: 'National code or title of the qualification, or "" for none'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.LINK
    }

    /**
     * Not used: see {@link #operations}
     */
    @Override
    String getApiPath() {
        return CREATE.path
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.POST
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
     * Checks the shape of all of the input, as the tool isn't strict, and the values that need no records.
     */
    @Override
    String invalidInput(Map<String, Object> input) {
        if (input == null) {
            return 'Give the name, code, traineeship and qualification of the course.'
        }
        Object name = input.get(COURSE_NAME)
        if (!(name instanceof String) || !(name as String).trim()) {
            return 'Give the course name, as text.'
        }
        if ((name as String).trim().length() > Course.COURSE_NAME_MAX_LENGTH) {
            return "The course name can't be longer than ${Course.COURSE_NAME_MAX_LENGTH} characters.".toString()
        }
        if (singleLineProblem(name as String)) {
            return 'The course name must be one line of plain text, without invisible or control characters.'
        }
        Object code = input.get(CODE)
        if (!(code instanceof String)) {
            return 'Give the course code as text, or "" if the user gave none.'
        }
        String trimmedCode = (code as String).trim()
        if (trimmedCode && (!(trimmedCode ==~ CODE_PATTERN) || trimmedCode.length() > MAX_CODE_CHARS)) {
            return "A course code has letters, numbers and _ only, parts joined by full stops, at most ${MAX_CODE_CHARS} characters. Give such a code, or \"\".".toString()
        }
        if (!(input.get(TRAINEESHIP) instanceof Boolean)) {
            return 'traineeship must be true or false.'
        }
        Object qualification = input.get(QUALIFICATION)
        if (!(qualification instanceof String)) {
            return 'Give the qualification as text, its national code or title, or "" for none.'
        }
        if ((qualification as String).trim().length() > MAX_QUALIFICATION_CHARS || singleLineProblem(qualification as String)) {
            return 'Give the qualification by its national code, e.g. MST40519, or its title.'
        }
        if ((qualification as String).trim() && words(qualification as String).empty) {
            return 'Give the qualification by its national code, e.g. MST40519, or its title.'
        }
        return null
    }

    @Override
    String notGivenByUser(Map<String, Object> input, AssistantRequest request) {
        List<String> userTexts = request == null ? Collections.<String>emptyList() : request.userTexts
        String code = (input.get(CODE) as String).trim()
        if (code && !userTexts.any { String it -> it != null && writes(it, code) }) {
            return CODE_NOT_GIVEN
        }
        String qualification = qualificationOf(input)
        if (qualification) {
            // only what the user wrote: the assistant's answers are the model's words, also when they list what a
            // lookup found, so the user picks a listed qualification by writing it, e.g. its national code
            Set<String> written = new HashSet<String>()
            userTexts.each { String it ->
                written.addAll(words(it ?: '', Integer.MAX_VALUE).collect { String word -> word.toLowerCase() })
            }
            List<String> all = words(qualification, Integer.MAX_VALUE).collect { String it -> it.toLowerCase() }
            List<String> named = all.findAll { String it -> !(it in LEVEL_WORDS) }
            // the level words count only next to words that name the qualification; a level alone, e.g. "Diploma",
            // must be the user's too, or a college with one diploma would get it prefilled though nobody named it
            if (!(named ?: all).every { String it -> it in written }) {
                return QUALIFICATION_NOT_GIVEN
            }
        }
        return null
    }

    /**
     * @return true if the text has the code as a whole word, ignoring case, e.g. "FD1" in "code FD1."
     */
    static boolean writes(String text, String code) {
        return Pattern.compile("(?<![\\w.])${Pattern.quote(code)}(?!\\w|\\.\\w)", Pattern.CASE_INSENSITIVE)
                .matcher(text).find()
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    /**
     * Creating a course, and viewing qualifications when one is given: it is looked up as the user.
     */
    @Override
    List<LinkOperation> operations(Map<String, Object> input) {
        return qualificationOf(input) ? [CREATE, VIEW_QUALIFICATION] : [CREATE]
    }

    @Override
    AssistantLink link(Map<String, Object> input) throws AssistantToolException {
        ObjectContext context = cayenneService.newReadonlyContext
        String name = (input.get(COURSE_NAME) as String).trim()
        String code = (input.get(CODE) as String).trim()
        boolean traineeship = input.get(TRAINEESHIP) as Boolean
        if (code && ObjectSelect.query(Course).where(Course.CODE.eq(code)).selectFirst(context) != null) {
            throw new AssistantToolException("A course with the code ${code} already exists, and course codes are unique. " +
                    'Ask the user for another code, or call again with "" for the user to fill it in.')
        }
        String qualificationText = qualificationOf(input)
        Qualification qualification = qualificationText ? findQualification(qualificationText, context) : null

        // the fields of the course's edit view, as its form names them
        Map<String, String> values = new LinkedHashMap<String, String>()
        List<String> fields = []
        values.put('name', name)
        fields.add('name')
        if (code) {
            values.put('code', code)
            fields.add('code')
        }
        if (traineeship) {
            values.put('isTraineeship', 'true')
            fields.add('isTraineeship')
        }
        if (qualification != null) {
            values.put('qualificationId', String.valueOf(AssistantLinks.id(qualification)))
            values.put('qualNationalCode', qualification.nationalCode)
            values.put('qualTitle', qualification.title)
            values.put('qualLevel', qualification.level)
            values.put('fieldOfEducation', qualification.fieldOfEducation)
            fields.add('qualificationId')
        }
        AssistantCard card = new AssistantCard("Open a new ${traineeship ? 'traineeship' : 'course'}: ${name}".toString(),
                ROUTE, SCREEN, 'Course', null, fields, values)
        Map<String, Object> result = [
                screen         : SCREEN,
                prefilledFields: fields,
                shown          : 'The new course screen, prefilled, is shown to the user as a card under your reply. ' +
                        'Nothing is saved until the user reviews and saves it. Mention it briefly; never write its URL.',
        ] as Map<String, Object>
        if (qualification != null) {
            result.put('qualification', describe(qualification))
        }
        if (!code) {
            result.put('code', 'Left for the user to fill in.')
        }
        if (traineeship && qualification == null) {
            result.put('qualification', 'None: a traineeship needs one, which the user picks on the VET tab.')
        }
        return new AssistantLink(card, result)
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        return link(input).result
    }

    /**
     * Finds the one qualification the text means: its national code, or its title, with or without its level, e.g.
     * "Certificate IV in Fashion Design". Words of a title also match a qualification whose title or level holds them
     * all, when only one does.
     *
     * @throws AssistantToolException if none matches, or several do: the model then asks the user, never picks one
     */
    static Qualification findQualification(String text, ObjectContext context) throws AssistantToolException {
        String wanted = text.trim()
        if (wanted ==~ /[A-Za-z0-9]{1,20}/) {
            List<Qualification> byCode = ObjectSelect.query(Qualification)
                    .where(Qualification.NATIONAL_CODE.likeIgnoreCase(wanted))
                    .limit(MAX_MATCHES)
                    .select(context)
            if (byCode.size() == 1) {
                return byCode[0]
            }
            if (byCode.size() > 1) {
                throw several(byCode, byCode.size())
            }
        }
        List<String> words = words(wanted)
        Expression where = null
        for (String word : words) {
            // the words are letters and numbers only, so they hold no wildcards
            Expression matches = Qualification.TITLE.likeIgnoreCase("%${word}%".toString())
                    .orExp(Qualification.LEVEL.likeIgnoreCase("%${word}%".toString()))
            where = where == null ? matches : where.andExp(matches)
        }
        long count = ObjectSelect.query(Qualification).where(where).selectCount(context)
        List<Qualification> matching = ObjectSelect.query(Qualification).where(where)
                .orderBy(Qualification.NATIONAL_CODE.asc())
                .limit(MAX_MATCHES)
                .select(context)
        if (matching.empty) {
            throw new AssistantToolException('No qualification in onCourse matches that. Ask the user for its national ' +
                    'code, e.g. MST40519, or its exact title. A qualification missing from onCourse is added under ' +
                    'Qualifications (the national training register data) first.')
        }
        String normalised = normalise(wanted)
        List<Qualification> exact = matching.findAll { Qualification it ->
            normalise(it.title) == normalised || normalise("${it.level ?: ''} ${it.title ?: ''}".toString()) == normalised
        }
        if (exact.size() == 1) {
            return exact[0]
        }
        if (exact.size() > 1) {
            throw several(exact, exact.size())
        }
        if (count == 1) {
            return matching[0]
        }
        throw several(matching, count)
    }

    private static AssistantToolException several(List<Qualification> qualifications, long count) {
        String listed = qualifications.take(MAX_CHOICES).collect { Qualification it -> describe(it) }.join('; ')
        String more = count > MAX_CHOICES ? " and ${count - MAX_CHOICES} more".toString() : ''
        // the user picks one by writing it, e.g. its national code: the answer listing them doesn't count as given (L-06)
        return new AssistantToolException("${count} qualifications match: ${listed}${more}. Ask the user which one " +
                'they mean, listing each with its national code, and call again with the national code the user writes. ' +
                'Never choose one yourself.')
    }

    /**
     * @return the qualification as the user knows it, e.g. "MST40519 Certificate IV in Fashion Design"
     */
    static String describe(Qualification qualification) {
        return [qualification.nationalCode, qualification.level, qualification.title]
                .findAll { String it -> it?.trim() }
                .collect { String it -> it.trim() }
                .join(' ')
    }

    private static String normalise(String text) {
        return (text ?: '').toLowerCase().replaceAll(/[^\p{L}\p{N}]+/, ' ').trim()
    }

    /**
     * @return the words of the text to search for: letters and numbers, at most {@link #MAX_WORDS}
     */
    static List<String> words(String text) {
        return words(text, MAX_WORDS)
    }

    static List<String> words(String text, int most) {
        List<String> all = (text ?: '').split(/[^\p{L}\p{N}]+/).findAll { String it -> it } as List<String>
        // List.take(n) sizes its result by n, so take(Integer.MAX_VALUE) runs out of memory: cut only a longer list
        return all.size() > most ? all.take(most) : all
    }

    private static String qualificationOf(Map<String, Object> input) {
        Object qualification = input?.get(QUALIFICATION)
        return qualification instanceof String ? (qualification as String).trim() : ''
    }

    private static boolean singleLineProblem(String value) {
        return value.contains('\n') || AutomationBlocks.invisible(value)
    }
}
