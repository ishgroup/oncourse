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
import ish.oncourse.server.cayenne.Site
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.TextStyle

/**
 * The time slot the free rooms and available tutors tools check: a day, a start and an end time, and optionally a site.
 */
@CompileStatic
class TimeSlotInput {

    static final String DATE = 'date'
    static final String START = 'start'
    static final String END = 'end'
    static final String SITE = 'site'

    static final int MAX_SITE_LENGTH = 100
    // sites named in the error of a site that isn't found
    static final int MAX_SITES_LISTED = 30

    static final String SITE_VIEW_PATH = PermissionServiceFactory.ROOT_API + '/v1/list/count?entity=Site'
    static final String SITE_VIEW_REFUSED = "the user's role doesn't allow viewing sites. An administrator can tell " +
            'which roles can.'

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern('H:mm')
    private static final DateTimeFormatter TIME_OUT = DateTimeFormatter.ofPattern('HH:mm')

    final LocalDate date
    final LocalTime start
    final LocalTime end
    /**
     * Name or id of the site, or null for none
     */
    final String site

    private TimeSlotInput(LocalDate date, LocalTime start, LocalTime end, String site) {
        this.date = date
        this.start = start
        this.end = end
        this.site = site
    }

    static Map<String, Object> properties(String siteDescription) {
        return [
                (DATE) : [type: 'string', description: 'Day of the slot, e.g. 2026-12-19'] as Map<String, Object>,
                (START): [type: 'string', description: 'Start time of the slot, 24-hour, e.g. 09:00'] as Map<String, Object>,
                (END)  : [type: 'string', description: 'End time of the slot on the same day, 24-hour, e.g. 16:30'] as Map<String, Object>,
                (SITE) : [type: 'string', description: siteDescription] as Map<String, Object>,
        ] as Map<String, Object>
    }

    /**
     * @return what is wrong with the slot, for the model, or null if it is valid. It doesn't quote the input
     */
    static String invalid(Map<String, Object> input) {
        LocalDate date = date(input.get(DATE))
        if (date == null) {
            return 'Give the date as year-month-day, e.g. 2026-12-19.'
        }
        LocalTime start = time(input.get(START))
        LocalTime end = time(input.get(END))
        if (start == null || end == null) {
            return 'Give the start and end times as 24-hour hours and minutes, e.g. 09:00 and 16:30.'
        }
        if (!start.isBefore(end)) {
            return 'The end time must be after the start time, on the same day.'
        }
        Object site = input.get(SITE)
        if (site != null && !(site instanceof String || site instanceof Number)) {
            return 'Give the site as its name or id, or an empty string.'
        }
        if (site != null && site.toString().length() > MAX_SITE_LENGTH) {
            return 'The site is too long.'
        }
        return null
    }

    /**
     * @param input a valid input, see {@link #invalid}
     */
    static TimeSlotInput of(Map<String, Object> input) {
        Object site = input.get(SITE)
        return new TimeSlotInput(date(input.get(DATE)), time(input.get(START)), time(input.get(END)),
                site == null ? null : StringUtils.trimToNull(site.toString()))
    }

    /**
     * @return true if the input names a site
     */
    static boolean hasSite(Map<String, Object> input) {
        Object site = input.get(SITE)
        return site != null && StringUtils.isNotBlank(site.toString())
    }

    /**
     * Viewing the site needs the Site view permission: the tools name the sites they find.
     *
     * @return the refusal for the model, or null if the user may view sites
     */
    static String siteViewRefused(IPermissionService permissionService) {
        return permissionService.hasAccess(SITE_VIEW_PATH, HttpMethod.GET).successful ? null : SITE_VIEW_REFUSED
    }

    /**
     * Looks up the site by id, by its name ignoring case, or by the one site whose name contains the text.
     *
     * @throws AssistantToolException if there is no such site, or more than one
     */
    Site findSite(ObjectContext context) throws AssistantToolException {
        return findSite(site, context)
    }

    /**
     * Looks up the site by id, by its name ignoring case, or by the one site whose name contains the text.
     *
     * @param site the site's name or id, as the model gave it
     * @throws AssistantToolException if there is no such site, or more than one
     */
    static Site findSite(String site, ObjectContext context) throws AssistantToolException {
        if (site ==~ /\d{1,18}/) {
            Site byId = SelectById.query(Site, Long.valueOf(site)).selectOne(context)
            if (byId != null) {
                return byId
            }
        }
        List<Site> sites = ObjectSelect.query(Site).orderBy(Site.NAME.asc()).select(context)
        Site named = sites.find { Site it -> it.name?.trim()?.equalsIgnoreCase(site) }
        if (named != null) {
            return named
        }
        List<Site> containing = sites.findAll { Site it -> StringUtils.containsIgnoreCase(it.name, site) }
        if (containing.size() == 1) {
            return containing[0]
        }
        List<String> names = (containing ?: sites).collect { Site it -> it.name }.take(MAX_SITES_LISTED)
        throw new AssistantToolException(containing
                ? "More than one site matches ${site}: ${names.join(', ')}. Give its full name or id.".toString()
                : "There is no site ${site}. The sites are: ${names.join(', ')}.".toString())
    }

    /**
     * @return the slot as the model gave it, with its weekday so the model can check the date it took
     */
    Map<String, Object> describe() {
        return [
                date     : date.toString(),
                dayOfWeek: date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH),
                start    : start.format(TIME_OUT),
                end      : end.format(TIME_OUT),
        ] as Map<String, Object>
    }

    /**
     * @return now in the server time zone, the college's, for the "as of" time of an answer
     */
    static String asOf() {
        return ZonedDateTime.now(TimeZone.getDefault().toZoneId()).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }

    private static LocalDate date(Object value) {
        if (!(value instanceof String)) {
            return null
        }
        try {
            return LocalDate.parse((value as String).trim())
        } catch (DateTimeParseException ignored) {
            return null
        }
    }

    private static LocalTime time(Object value) {
        if (!(value instanceof String)) {
            return null
        }
        try {
            return LocalTime.parse((value as String).trim(), TIME)
        } catch (DateTimeParseException ignored) {
            return null
        }
    }
}
