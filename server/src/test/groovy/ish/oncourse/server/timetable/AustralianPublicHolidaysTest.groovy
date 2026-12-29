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

package ish.oncourse.server.timetable

import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import java.time.LocalDate
import java.time.ZoneId

import static ish.oncourse.server.timetable.AustralianState.*

/**
 * The public holidays of each state and territory, pinned to the dates its government published (fetched in December
 * 2026). Part-day and regional holidays aren't listed, see {@link AustralianPublicHolidays}.
 * <p>
 * Sources read directly:
 * <ul>
 *     <li>NSW: https://www.nsw.gov.au/about-nsw/public-holidays (2026, 2027)</li>
 *     <li>QLD: https://www.qld.gov.au/recreation/travel/holidays/public (2026-2028)</li>
 *     <li>SA: https://www.safework.sa.gov.au/resources/public-holidays (2026-2028)</li>
 *     <li>WA: https://www.wa.gov.au/service/employment/workplace-arrangements/public-holidays-western-australia (2026-2028)</li>
 * </ul>
 * UNVERIFIED: the official ACT, NT, TAS and VIC pages (and the Fair Work Ombudsman's lists) refused automated reading,
 * so their dates come from web search excerpts of those pages (act.gov.au, nt.gov.au, business.vic.gov.au,
 * transport.tas.gov.au, worksafe.tas.gov.au) and are marked as such. Check them against the official pages.
 */
@CompileStatic
class AustralianPublicHolidaysTest {

    @Test
    void easterSunday() {
        Assertions.assertEquals(LocalDate.parse('2026-04-05'), AustralianPublicHolidays.easterSunday(2026))
        Assertions.assertEquals(LocalDate.parse('2027-03-28'), AustralianPublicHolidays.easterSunday(2027))
        Assertions.assertEquals(LocalDate.parse('2028-04-16'), AustralianPublicHolidays.easterSunday(2028))
    }

    @Test
    void nsw() {
        // Bank Holiday (3 Aug 2026, 2 Aug 2027) is for banks only, not a public holiday for everyone
        Assertions.assertEquals([
                '2026-01-01 New Year\'s Day',
                '2026-01-26 Australia Day',
                '2026-04-03 Good Friday',
                '2026-04-04 Easter Saturday',
                '2026-04-05 Easter Sunday',
                '2026-04-06 Easter Monday',
                '2026-04-25 Anzac Day',
                '2026-04-27 Additional day for Anzac Day',
                '2026-06-08 King\'s Birthday',
                '2026-10-05 Labour Day',
                '2026-12-25 Christmas Day',
                '2026-12-26 Boxing Day',
                '2026-12-28 Additional day for Boxing Day',
        ], holidays(NSW, 2026))
        Assertions.assertEquals([
                '2027-01-01 New Year\'s Day',
                '2027-01-26 Australia Day',
                '2027-03-26 Good Friday',
                '2027-03-27 Easter Saturday',
                '2027-03-28 Easter Sunday',
                '2027-03-29 Easter Monday',
                '2027-04-25 Anzac Day',
                '2027-04-26 Additional day for Anzac Day',
                '2027-06-14 King\'s Birthday',
                '2027-10-04 Labour Day',
                '2027-12-25 Christmas Day',
                '2027-12-26 Boxing Day',
                '2027-12-27 Additional day for Christmas Day',
                '2027-12-28 Additional day for Boxing Day',
        ], holidays(NSW, 2027))
    }

    @Test
    void qld() {
        // left out: the Royal Queensland Show (Brisbane area only), and Christmas Eve from 6pm (part-day)
        Assertions.assertEquals(dates('2026-01-01', '2026-01-26', '2026-04-03', '2026-04-04', '2026-04-05', '2026-04-06',
                '2026-04-25', '2026-05-04', '2026-10-05', '2026-12-25', '2026-12-26', '2026-12-28'), dates(QLD, 2026))
        // Anzac Day on a Sunday moves to the Monday
        Assertions.assertEquals(dates('2027-01-01', '2027-01-26', '2027-03-26', '2027-03-27', '2027-03-28', '2027-03-29',
                '2027-04-26', '2027-05-03', '2027-10-04', '2027-12-25', '2027-12-26', '2027-12-27', '2027-12-28'), dates(QLD, 2027))
        Assertions.assertEquals(dates('2028-01-01', '2028-01-03', '2028-01-26', '2028-04-14', '2028-04-15', '2028-04-16',
                '2028-04-17', '2028-04-25', '2028-05-01', '2028-10-02', '2028-12-25', '2028-12-26'), dates(QLD, 2028))
        Assertions.assertEquals('Labour Day', name(QLD, '2026-05-04'))
        Assertions.assertEquals('King\'s Birthday', name(QLD, '2026-10-05'))
    }

    @Test
    void sa() {
        // left out: Christmas Eve and New Year's Eve from 7pm (part-day)
        Assertions.assertEquals(dates('2026-01-01', '2026-01-26', '2026-03-09', '2026-04-03', '2026-04-04', '2026-04-05',
                '2026-04-06', '2026-04-25', '2026-06-08', '2026-10-05', '2026-12-25', '2026-12-26', '2026-12-28'), dates(SA, 2026))
        // no additional day for Anzac Day on a weekend
        Assertions.assertEquals(dates('2027-01-01', '2027-01-26', '2027-03-08', '2027-03-26', '2027-03-27', '2027-03-28',
                '2027-03-29', '2027-04-25', '2027-06-14', '2027-10-04', '2027-12-25', '2027-12-26', '2027-12-27', '2027-12-28'),
                dates(SA, 2027))
        Assertions.assertEquals(dates('2028-01-01', '2028-01-03', '2028-01-26', '2028-03-13', '2028-04-14', '2028-04-15',
                '2028-04-16', '2028-04-17', '2028-04-25', '2028-06-12', '2028-10-02', '2028-12-25', '2028-12-26'), dates(SA, 2028))
        Assertions.assertEquals('Adelaide Cup Day', name(SA, '2026-03-09'))
        Assertions.assertEquals('Proclamation Day', name(SA, '2026-12-26'))
        Assertions.assertEquals('Additional day for Proclamation Day', name(SA, '2027-12-28'))
    }

    /**
     * The weekend rules the SA page quotes, in years it doesn't list.
     */
    @Test
    void saWeekendRules() {
        // "When 25 December and 1 January fall on a Saturday or Sunday, that day and the following Monday are public
        // holidays"; "When 26 December falls on a Sunday or Monday, that day and the following Tuesday are public holidays"
        Assertions.assertEquals(dates('2033-12-25', '2033-12-26', '2033-12-27'),
                dates(SA, 2033).findAll { it.monthValue == 12 && it.dayOfMonth > 20 })
        Assertions.assertEquals(dates('2033-01-01', '2033-01-03'), dates(SA, 2033).findAll { it.monthValue == 1 && it.dayOfMonth < 5 })
        // "When 26 January falls on a Saturday or Sunday, the following Monday is a public holiday instead of that day"
        Assertions.assertEquals(dates('2030-01-28'), dates(SA, 2030).findAll { it.monthValue == 1 && it.dayOfMonth > 20 })
    }

    @Test
    void wa() {
        Assertions.assertEquals(dates('2026-01-01', '2026-01-26', '2026-03-02', '2026-04-03', '2026-04-05', '2026-04-06',
                '2026-04-25', '2026-04-27', '2026-06-01', '2026-09-28', '2026-12-25', '2026-12-26', '2026-12-28'), dates(WA, 2026))
        Assertions.assertEquals(dates('2027-01-01', '2027-01-26', '2027-03-01', '2027-03-26', '2027-03-28', '2027-03-29',
                '2027-04-25', '2027-04-26', '2027-06-07', '2027-09-27', '2027-12-25', '2027-12-26', '2027-12-27', '2027-12-28'),
                dates(WA, 2027))
        // the new holidays from 2028: Easter Saturday, Labour Day, King's Birthday and Western Australia Day moved.
        // Show Day (Monday 25 September 2028) is "to be confirmed by proclamation", so it is left out
        Assertions.assertEquals(dates('2028-01-01', '2028-01-03', '2028-01-26', '2028-03-13', '2028-04-14', '2028-04-15',
                '2028-04-16', '2028-04-17', '2028-04-25', '2028-06-12', '2028-11-13', '2028-12-25', '2028-12-26'), dates(WA, 2028))
        Assertions.assertEquals('Western Australia Day', name(WA, '2026-06-01'))
        Assertions.assertEquals('King\'s Birthday', name(WA, '2026-09-28'))
    }

    /**
     * UNVERIFIED: from search excerpts of act.gov.au (2026 list, and the 2027 New Year's Day to Reconciliation Day) and
     * of an ACT Government media release on Anzac Day 2027. King's Birthday and Labour Day 2027 come from the rules
     * only, and the 2027 Christmas days from a third-party summary.
     */
    @Test
    void act() {
        Assertions.assertEquals(dates('2026-01-01', '2026-01-26', '2026-03-09', '2026-04-03', '2026-04-04', '2026-04-05',
                '2026-04-06', '2026-04-25', '2026-04-27', '2026-06-01', '2026-06-08', '2026-10-05', '2026-12-25', '2026-12-26',
                '2026-12-28'), dates(ACT, 2026))
        Assertions.assertEquals(dates('2027-01-01', '2027-01-26', '2027-03-08', '2027-03-26', '2027-03-27', '2027-03-28',
                '2027-03-29', '2027-04-25', '2027-04-26', '2027-05-31', '2027-06-14', '2027-10-04', '2027-12-25', '2027-12-26',
                '2027-12-27', '2027-12-28'), dates(ACT, 2027))
        Assertions.assertEquals('Canberra Day', name(ACT, '2026-03-09'))
        Assertions.assertEquals('Reconciliation Day', name(ACT, '2026-06-01'))
    }

    /**
     * UNVERIFIED: from search excerpts of nt.gov.au. Left out: Christmas Eve and New Year's Eve from 7pm (part-day) and
     * the regional show days.
     */
    @Test
    void nt() {
        Assertions.assertEquals(dates('2026-01-01', '2026-01-26', '2026-04-03', '2026-04-04', '2026-04-05', '2026-04-06',
                '2026-04-25', '2026-05-04', '2026-06-08', '2026-08-03', '2026-12-25', '2026-12-26', '2026-12-28'), dates(NT, 2026))
        // Anzac Day on a Sunday moves to the Monday
        Assertions.assertEquals(dates('2027-01-01', '2027-01-26', '2027-03-26', '2027-03-27', '2027-03-28', '2027-03-29',
                '2027-04-26', '2027-05-03', '2027-06-14', '2027-08-02', '2027-12-25', '2027-12-26', '2027-12-27', '2027-12-28'),
                dates(NT, 2027))
        Assertions.assertEquals('May Day', name(NT, '2026-05-04'))
        Assertions.assertEquals('Picnic Day', name(NT, '2026-08-03'))
    }

    /**
     * UNVERIFIED: from search excerpts of transport.tas.gov.au and worksafe.tas.gov.au, and reports of the Statutory
     * Holidays Amendment Act 2026 (Easter Sunday from 2027). Left out: regional holidays (e.g. Royal Hobart Regatta,
     * Recreation Day) and Easter Tuesday (state public service only).
     */
    @Test
    void tas() {
        // Boxing Day on a Saturday moves to the Monday
        Assertions.assertEquals(dates('2026-01-01', '2026-01-26', '2026-03-09', '2026-04-03', '2026-04-06', '2026-04-25',
                '2026-06-08', '2026-12-25', '2026-12-28'), dates(TAS, 2026))
        Assertions.assertEquals(dates('2027-01-01', '2027-01-26', '2027-03-08', '2027-03-26', '2027-03-28', '2027-03-29',
                '2027-04-25', '2027-06-14', '2027-12-25', '2027-12-27', '2027-12-28'), dates(TAS, 2027))
        Assertions.assertEquals('Eight Hours Day', name(TAS, '2026-03-09'))
        Assertions.assertEquals('Boxing Day', name(TAS, '2026-12-28'))
    }

    /**
     * UNVERIFIED: from search excerpts of business.vic.gov.au. The Friday before the AFL Grand Final 2027 isn't set
     * yet, so it isn't listed.
     */
    @Test
    void vic() {
        Assertions.assertEquals(dates('2026-01-01', '2026-01-26', '2026-03-09', '2026-04-03', '2026-04-04', '2026-04-05',
                '2026-04-06', '2026-04-25', '2026-06-08', '2026-09-25', '2026-11-03', '2026-12-25', '2026-12-26', '2026-12-28'),
                dates(VIC, 2026))
        // no additional day for Anzac Day on a weekend
        Assertions.assertEquals(dates('2027-01-01', '2027-01-26', '2027-03-08', '2027-03-26', '2027-03-27', '2027-03-28',
                '2027-03-29', '2027-04-25', '2027-06-14', '2027-11-02', '2027-12-25', '2027-12-26', '2027-12-27', '2027-12-28'),
                dates(VIC, 2027))
        Assertions.assertEquals('Friday before the AFL Grand Final', name(VIC, '2026-09-25'))
        Assertions.assertEquals('Melbourne Cup Day', name(VIC, '2026-11-03'))
    }

    @Test
    void everyAustralianTimeZoneHasAState() {
        List<String> zones = ZoneId.availableZoneIds.findAll { it.startsWith('Australia/') }.sort()
        Assertions.assertFalse(zones.empty)
        Assertions.assertEquals([], zones.findAll { AustralianState.of(it) == null })

        Assertions.assertEquals(NSW, AustralianState.of('Australia/Sydney'))
        Assertions.assertEquals(ACT, AustralianState.of('Australia/Canberra'))
        Assertions.assertEquals(NSW, AustralianState.of('Australia/Broken_Hill'))
        Assertions.assertEquals(WA, AustralianState.of('Australia/Eucla'))
        Assertions.assertEquals(TAS, AustralianState.of('Australia/Hobart'))
        Assertions.assertNull(AustralianState.of('Europe/London'))
        Assertions.assertNull(AustralianState.of('Pacific/Auckland'))
        Assertions.assertNull(AustralianState.of(null))
    }

    @Test
    void collegeInAState() {
        PublicHolidays holidays = PublicHolidays.of('Australia/Sydney')

        Assertions.assertEquals(NSW, holidays.state)
        Assertions.assertEquals('Boxing Day (NSW public holiday)', holidays.on(LocalDate.parse('2026-12-26')).description)
        Assertions.assertNull(holidays.on(LocalDate.parse('2026-12-29')))
        Assertions.assertTrue(holidays.describe().contains('NSW'), holidays.describe())
        Assertions.assertTrue(holidays.describe().contains('Australia/Sydney'), holidays.describe())
    }

    @Test
    void collegeWithoutAState() {
        [null, '', 'Europe/London', 'Not/AZone'].each { String timeZone ->
            PublicHolidays holidays = PublicHolidays.of(timeZone)
            Assertions.assertNull(holidays.state)
            Assertions.assertNull(holidays.on(LocalDate.parse('2026-12-25')))
            Assertions.assertEquals([], holidays.clashing(date('2026-12-25T10:00:00+11:00'), date('2026-12-25T12:00:00+11:00'),
                    TimeZone.getTimeZone('Australia/Sydney')))
        }
        Assertions.assertTrue(PublicHolidays.of(null).describe().contains('isn\'t set'))
        Assertions.assertTrue(PublicHolidays.of('Europe/London').describe().contains('Europe/London, which isn\'t in an Australian state'))
        // a value that isn't a time zone isn't repeated to the model
        Assertions.assertFalse(PublicHolidays.of('Not/AZone').describe().contains('Not/AZone'))
    }

    /**
     * A public holiday is a day in the session's own time zone, like the all-day holidays the college enters.
     */
    @Test
    void sessionDaysInItsTimeZone() {
        PublicHolidays holidays = PublicHolidays.of('Australia/Sydney')
        TimeZone perth = TimeZone.getTimeZone('Australia/Perth')

        // 25 Dec 22:00-23:00 in Perth is 26 Dec 01:00-02:00 in Sydney
        Assertions.assertEquals(['Christmas Day'],
                holidays.clashing(date('2026-12-25T22:00:00+08:00'), date('2026-12-25T23:00:00+08:00'), perth)*.name)
        // 24 Dec 22:00-23:00 in Perth is 25 Dec 01:00-02:00 in Sydney
        Assertions.assertEquals([],
                holidays.clashing(date('2026-12-24T22:00:00+08:00'), date('2026-12-24T23:00:00+08:00'), perth))
        // a session over midnight falls on both days
        Assertions.assertEquals(['Christmas Day', 'Boxing Day'],
                holidays.clashing(date('2026-12-25T22:00:00+08:00'), date('2026-12-26T01:00:00+08:00'), perth)*.name)
    }

    private static List<String> holidays(AustralianState state, int year) {
        return AustralianPublicHolidays.of(state, year).collect { "${it.date} ${it.name}".toString() }
    }

    private static List<LocalDate> dates(AustralianState state, int year) {
        List<PublicHoliday> holidays = AustralianPublicHolidays.of(state, year)
        Assertions.assertTrue(holidays.every { it.state == state && it.date.year == year })
        return holidays*.date
    }

    private static List<LocalDate> dates(String... dates) {
        return dates.collect { LocalDate.parse(it) }
    }

    private static String name(AustralianState state, String date) {
        return AustralianPublicHolidays.of(state, LocalDate.parse(date).year).find { it.date == LocalDate.parse(date) }?.name
    }

    private static Date date(String offsetDateTime) {
        return Date.from(java.time.OffsetDateTime.parse(offsetDateTime).toInstant())
    }
}
