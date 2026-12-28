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
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.timetable.PublicHolidays
import ish.oncourse.server.timetable.TimeSlotAvailabilityService
import ish.oncourse.server.timetable.TimetableClashType
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod

/**
 * Finds the tutors who are available in a time slot: see {@link TimeSlotAvailabilityService#tutors}. Tutors are
 * contacts, so it needs the Contact view permission, and their names are student data, so it runs only when the college
 * allows the assistant to read student data. It tells only a tutor's contact id and name, and why a tutor is busy only
 * by the kind of clash: never the class they teach or the explanation of their unavailability.
 */
@CompileStatic
class FindAvailableTutorsTool implements AssistantTool {

    static final String NAME = 'find_available_tutors'
    static final String TUTOR = 'tutor'

    static final int MAX_AVAILABLE_TUTORS = 50
    static final int MAX_BUSY_TUTORS = 50
    static final int MAX_TUTOR_LENGTH = 100

    /**
     * The source when the college's state isn't known: see {@link #source(PublicHolidays)}
     */
    static final String SOURCE = source(PublicHolidays.of(null))

    static final Map<TimetableClashType, String> REASONS = [
            (TimetableClashType.TUTOR)            : 'rostered on a session',
            (TimetableClashType.TUTOR_UNAVAILABLE): 'unavailable',
    ].asImmutable()

    private final ICayenneService cayenneService
    private final TimeSlotAvailabilityService availability
    private final IPermissionService permissionService

    @Inject
    FindAvailableTutorsTool(ICayenneService cayenneService, TimeSlotAvailabilityService availability, IPermissionService permissionService) {
        this.cayenneService = cayenneService
        this.availability = availability
        this.permissionService = permissionService
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Finds the tutors who are available to teach in a time slot, as the current user. Read-only. A tutor is available when \
they aren't rostered on a session of a class that isn't cancelled during the slot and none of their unavailability \
rules applies: the rules of the timetable clash check. Tutors who finished before the day are left out. Busy tutors \
are listed with the kind of clash only.
The times are in the time zone of the site, when one is given, or else the college's: the result gives it. It also \
gives the holidays the slot falls on, the college's own and the public holidays of its state (from the Default server \
time zone in Preferences > College; publicHolidays says which state, or why none): mention them, as a session then \
would clash with the holiday.
Give the answer's source and as-of time from the result. When the user gives no year, check that the result's \
dayOfWeek matches theirs and the date isn't before asOf, and call again with the right year if not.
To link tutors, call link_to_record with entity Contact and a tutor's contactId: a reply shows at most 5 links, so \
link only the few the user is most likely to open.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        Map<String, Object> properties = TimeSlotInput.properties('Name or id of the site the tutor would teach at, ' +
                'whose time zone the times are in, or an empty string for the college\'s time zone')
        properties.put(TUTOR, [type: 'string', description: 'Part of a tutor\'s name to check only the tutors it matches, ' +
                'e.g. Smith, or an empty string for every tutor'] as Map<String, Object>)
        return properties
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

    /**
     * Tutors' names are personal data.
     */
    @Override
    boolean isReturnsStudentData() {
        return true
    }

    @Override
    boolean isPilotAllowed() {
        return true
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        String invalid = TimeSlotInput.invalid(input)
        if (invalid) {
            return invalid
        }
        Object tutor = input.get(TUTOR)
        if (tutor != null && !(tutor instanceof String)) {
            return 'Give part of the tutor\'s name, or an empty string.'
        }
        if (tutor != null && (tutor as String).length() > MAX_TUTOR_LENGTH) {
            return 'The tutor\'s name is too long.'
        }
        return null
    }

    /**
     * Viewing tutors: the Contact view permission.
     */
    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): 'Contact']
    }

    /**
     * A site given for its time zone is named in the result, so viewing sites must be allowed too.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        String refused = TimeSlotInput.hasSite(input) ? TimeSlotInput.siteViewRefused(permissionService) : null
        return refused ? new ToolDataAccess(null, null, refused, new TreeSet<String>()) : ToolDataAccess.NONE
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        TimeSlotInput slot = TimeSlotInput.of(input)
        Site site = slot.site ? slot.findSite(cayenneService.newReadonlyContext) : null
        TimeZone timeZone = site != null ? TimeSlotAvailabilityService.timeZone(site) : TimeZone.getDefault()
        PublicHolidays publicHolidays = availability.publicHolidays()
        TimeSlotAvailabilityService.Tutors tutors = availability.tutors(slot.date, slot.start, slot.end, timeZone, publicHolidays)

        String name = input.get(TUTOR) instanceof String ? StringUtils.trimToNull(input.get(TUTOR) as String) : null
        List<Contact> available = tutors.available.findAll { Contact it -> matches(it, name) }
        List<Contact> busy = tutors.busy.keySet().findAll { Contact it -> matches(it, name) }.toList()

        Map<String, Object> result = slot.describe()
        result.timeZone = timeZone.ID
        if (site != null) {
            result.site = [id: site.id, name: site.name]
        }
        List<String> holidayNames = FindFreeRoomsTool.holidays(tutors)
        if (holidayNames) {
            result.holidays = holidayNames
        }
        result.availableTutors = available.take(MAX_AVAILABLE_TUTORS).collect { Contact it -> tutor(it) }
        result.availableCount = available.size()
        result.busyTutors = busy.take(MAX_BUSY_TUTORS).collect { Contact it ->
            Map<String, Object> busyTutor = tutor(it)
            busyTutor.reasons = tutors.busy[it].collect { TimetableClashType type -> REASONS[type] }
            busyTutor
        }
        result.busyCount = busy.size()
        if (available.size() > MAX_AVAILABLE_TUTORS || busy.size() > MAX_BUSY_TUTORS) {
            result.truncated = ("Only the first ${MAX_AVAILABLE_TUTORS} available and ${MAX_BUSY_TUTORS} busy tutors " +
                    'are listed, by last name: check a tutor by name to see the rest.').toString()
        }
        if (name != null && available.empty && busy.empty) {
            result.note = 'No tutor matches the name.'
        }
        result.publicHolidays = publicHolidays.describe()
        result.source = source(publicHolidays)
        result.asOf = TimeSlotInput.asOf()
        return result
    }

    /**
     * @return the source of the answer, which names the public holidays only when they were checked
     */
    static String source(PublicHolidays publicHolidays) {
        return ('onCourse timetable: tutor rosters on sessions of classes that aren\'t cancelled, tutor unavailability ' +
                "rules, and ${publicHolidays.source()}, checked with the rules of the timetable clash check").toString()
    }

    private static boolean matches(Contact tutor, String name) {
        return name == null || StringUtils.containsIgnoreCase(tutor.fullName, name)
    }

    /**
     * Only what the user needs to tell tutors apart and to link them
     */
    private static Map<String, Object> tutor(Contact contact) {
        return [contactId: contact.id, name: contact.fullName] as Map<String, Object>
    }
}
