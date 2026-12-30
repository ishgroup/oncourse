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
import ish.oncourse.server.cayenne.Room
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.cayenne.UnavailableRule
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.timetable.PublicHoliday
import ish.oncourse.server.timetable.PublicHolidays
import ish.oncourse.server.timetable.TimeSlotAvailabilityService
import ish.oncourse.server.timetable.TimetableClashType

import javax.ws.rs.HttpMethod

/**
 * Finds the rooms that are free in a time slot, by site: see {@link TimeSlotAvailabilityService#rooms}. Needs the Room
 * and Site view permissions. Says why a room is busy only by the kind of clash, never by what it is booked for, so the
 * classes using it aren't read out.
 */
@CompileStatic
class FindFreeRoomsTool implements AssistantTool {

    static final String NAME = 'find_free_rooms'

    static final int MAX_FREE_ROOMS = 100
    static final int MAX_BUSY_ROOMS = 50

    /**
     * The source when the college's state isn't known: see {@link #source(PublicHolidays)}
     */
    static final String SOURCE = source(PublicHolidays.of(null))

    static final Map<TimetableClashType, String> REASONS = [
            (TimetableClashType.ROOM)            : 'booked for a session',
            (TimetableClashType.ROOM_UNAVAILABLE): 'room unavailable',
            (TimetableClashType.SITE_UNAVAILABLE): 'site unavailable',
    ].asImmutable()

    private final ICayenneService cayenneService
    private final TimeSlotAvailabilityService availability
    private final IPermissionService permissionService

    @Inject
    FindFreeRoomsTool(ICayenneService cayenneService, TimeSlotAvailabilityService availability, IPermissionService permissionService) {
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
Finds the rooms that are free in a time slot, by site, as the current user. Read-only. A room is free when no session \
of a class that isn't cancelled is booked in it during the slot and no unavailability rule of the room or its site \
applies: the rules of the timetable clash check. A session that ends when the slot starts doesn't clash.
Times are local to each site, in its own time zone: 09:00 is 9am at each site. The result gives each site's time zone, \
and the holidays the slot falls on at that site, the college's own and the public holidays of its state (from the \
Default server time zone in Preferences > College; publicHolidays says which state, or why none): mention them, as a \
session then would clash with the holiday.
Give the answer's source and as-of time from the result. When the user gives no year, check that the result's \
dayOfWeek matches theirs and the date isn't before asOf, and call again with the right year if not.
To link rooms or sites, call link_to_record with entity Room and a room id, or entity Site and a site id: a reply shows \
at most 5 links, so link only the few the user is most likely to open.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return TimeSlotInput.properties('Name or id of a site to check only its rooms, or an empty string for every site')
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
        return TimeSlotInput.invalid(input)
    }

    /**
     * Viewing rooms: the Room view permission.
     */
    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): 'Room']
    }

    /**
     * The rooms are listed by site, so viewing sites must be allowed too.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        String refused = TimeSlotInput.siteViewRefused(permissionService)
        return refused ? new ToolDataAccess(null, null, refused, new TreeSet<String>()) : ToolDataAccess.NONE
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        TimeSlotInput slot = TimeSlotInput.of(input)
        Site site = slot.site ? slot.findSite(cayenneService.newReadonlyContext) : null
        PublicHolidays publicHolidays = availability.publicHolidays()
        List<TimeSlotAvailabilityService.SiteRooms> sites = availability.rooms(slot.date, slot.start, slot.end, site?.id, publicHolidays)

        int freeCount = 0
        int busyCount = 0
        int freeListed = 0
        int busyListed = 0
        List<Map<String, Object>> sitesResult = sites.collect { TimeSlotAvailabilityService.SiteRooms siteRooms ->
            freeCount += siteRooms.freeRooms.size()
            busyCount += siteRooms.busyRooms.size()
            List<Room> free = siteRooms.freeRooms.take(MAX_FREE_ROOMS - freeListed)
            List<Room> busy = new ArrayList<Room>(siteRooms.busyRooms.keySet()).take(MAX_BUSY_ROOMS - busyListed)
            freeListed += free.size()
            busyListed += busy.size()
            Map<String, Object> siteResult = [
                    id      : siteRooms.site?.id,
                    name    : siteRooms.site?.name,
                    timeZone: siteRooms.timeZone.ID,
            ] as Map<String, Object>
            if (siteRooms.site?.isVirtual) {
                siteResult.virtual = true
            }
            List<String> holidayNames = holidays(siteRooms)
            if (holidayNames) {
                siteResult.holidays = holidayNames
            }
            siteResult.freeRooms = free.collect { Room room -> roomResult(room) }
            siteResult.busyRooms = busy.collect { Room room ->
                Map<String, Object> busyRoom = roomResult(room)
                busyRoom.reasons = siteRooms.busyRooms[room].collect { TimetableClashType type -> REASONS[type] }
                busyRoom
            }
            siteResult
        }

        Map<String, Object> result = slot.describe()
        if (site != null) {
            result.site = [id: site.id, name: site.name]
        }
        result.times = 'local times of each site, in its own time zone'
        result.sites = sitesResult
        result.freeRoomCount = freeCount
        result.busyRoomCount = busyCount
        if (freeListed < freeCount || busyListed < busyCount) {
            result.truncated = ("Only the first ${MAX_FREE_ROOMS} free and ${MAX_BUSY_ROOMS} busy rooms are listed: " +
                    'ask the user to name a site to see the rest.').toString()
        }
        if (sites.empty) {
            result.note = site != null ? 'The site has no rooms.' : 'There are no rooms in onCourse.'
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
        return ('onCourse timetable: sessions of classes that aren\'t cancelled, room and site unavailability rules, and ' +
                "${publicHolidays.source()}, checked with the rules of the timetable clash check").toString()
    }

    private static Map<String, Object> roomResult(Room room) {
        Map<String, Object> result = [id: room.id, name: room.name] as Map<String, Object>
        if (room.seatedCapacity != null) {
            result.seats = room.seatedCapacity
        }
        return result
    }

    /**
     * @return the holidays the college entered and the public holidays the slot falls on, e.g. Boxing Day (NSW public
     * holiday)
     */
    static List<String> holidays(TimeSlotAvailabilityService.Slot slot) {
        List<String> names = slot.holidays.collect { UnavailableRule it -> it.explanation ?: 'holiday' }
        names.addAll(slot.publicHolidays.collect { PublicHoliday it -> it.description })
        return names.unique()
    }
}
