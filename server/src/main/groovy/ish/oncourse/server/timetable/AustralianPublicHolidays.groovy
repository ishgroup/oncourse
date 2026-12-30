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

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.temporal.TemporalAdjusters

import static ish.oncourse.server.timetable.AustralianState.*

/**
 * Works out the public holidays of an Australian state or territory from its rules: fixed dates, days counted from
 * Easter, the nth weekday of a month, and the days a state adds or moves a holiday to when it falls on a weekend. The
 * rules follow the lists and weekend rules the state governments publish; the tests pin them to the 2026 and 2027
 * lists (see AustralianPublicHolidaysTest for the sources, and which of them couldn't be read directly).
 * <p>
 * Only state-wide, full-day public holidays are listed. Left out:
 * <ul>
 *     <li>part-day holidays: Christmas Eve from 6pm in QLD, Christmas Eve and New Year's Eve from 7pm in SA and NT;</li>
 *     <li>regional holidays: show days (e.g. the Royal Queensland Show in Brisbane), the Royal Hobart Regatta and
 *     Recreation Day in TAS, regional King's Birthday days in WA, and local holidays a Victorian council has in place
 *     of Melbourne Cup Day;</li>
 *     <li>days that aren't public holidays for everyone: the NSW and ACT Bank Holiday, Easter Tuesday in TAS (state
 *     public service only);</li>
 *     <li>days a government sets each year rather than by a rule, unless they are in a table below: the Friday before
 *     the AFL Grand Final in VIC, and WA Show Day from 2028.</li>
 * </ul>
 * The rules are the ones in force in 2026, with the changes already made law for later years (Easter Sunday in TAS
 * from 2027, the new WA holidays from 2028). Dates before 2026 may differ from what applied then.
 */
@CompileStatic
final class AustralianPublicHolidays {

    /**
     * The Friday before the AFL Grand Final in VIC, set by the Victorian Government once the AFL has set the date of the
     * Grand Final. Years not listed haven't been announced, so they have no such holiday here.
     */
    static final Map<Integer, LocalDate> VIC_GRAND_FINAL_FRIDAY = [
            (2026): LocalDate.of(2026, 9, 25),
    ].asImmutable()

    /**
     * The years the NSW Government lists an additional day (the following Monday) when Anzac Day falls on a weekend.
     */
    static final Set<Integer> NSW_ANZAC_DAY_ADDITIONAL_DAY_YEARS = ([2026, 2027] as Set<Integer>).asImmutable()

    /**
     * From 2026 the ACT adds the following Monday when Anzac Day falls on a weekend.
     */
    static final int ACT_ANZAC_DAY_ADDITIONAL_DAY_FROM = 2026

    /**
     * Easter Sunday is a public holiday in TAS from 2027.
     */
    static final int TAS_EASTER_SUNDAY_FROM = 2027

    /**
     * WA's new holidays from 2028: Easter Saturday; Labour Day on the second Monday of March; King's Birthday on the
     * second Monday of June; Western Australia Day on the second Monday of November. (Show Day, also new, is set by
     * proclamation each year, so it is left out.)
     */
    static final int WA_NEW_HOLIDAYS_FROM = 2028

    /**
     * Name of the weekday added when a holiday falls on a weekend, e.g. Additional day for Boxing Day
     */
    static String additionalDay(String holiday) {
        return "Additional day for ${holiday}".toString()
    }

    private AustralianPublicHolidays() {
    }

    /**
     * @return the public holidays of the state in the year, sorted by date
     */
    static List<PublicHoliday> of(AustralianState state, int year) {
        Year days = new Year(year)
        LocalDate easter = easterSunday(year)

        days.newYearsDay(state == TAS)
        days.movedToMonday(LocalDate.of(year, 1, 26), 'Australia Day')

        days.add(easter.minusDays(2), 'Good Friday')
        if (state != TAS && (state != WA || year >= WA_NEW_HOLIDAYS_FROM)) {
            days.add(easter.minusDays(1), 'Easter Saturday')
        }
        if (state != TAS || year >= TAS_EASTER_SUNDAY_FROM) {
            days.add(easter, 'Easter Sunday')
        }
        days.add(easter.plusDays(1), 'Easter Monday')

        anzacDay(state, days)

        switch (state) {
            case ACT:
                days.add(monday(year, Month.MARCH, 2), 'Canberra Day')
                days.add(LocalDate.of(year, 5, 27).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)), 'Reconciliation Day')
                days.add(monday(year, Month.JUNE, 2), 'King\'s Birthday')
                days.add(monday(year, Month.OCTOBER, 1), 'Labour Day')
                break
            case NSW:
                days.add(monday(year, Month.JUNE, 2), 'King\'s Birthday')
                days.add(monday(year, Month.OCTOBER, 1), 'Labour Day')
                break
            case NT:
                days.add(monday(year, Month.MAY, 1), 'May Day')
                days.add(monday(year, Month.JUNE, 2), 'King\'s Birthday')
                days.add(monday(year, Month.AUGUST, 1), 'Picnic Day')
                break
            case QLD:
                days.add(monday(year, Month.MAY, 1), 'Labour Day')
                days.add(monday(year, Month.OCTOBER, 1), 'King\'s Birthday')
                break
            case SA:
                days.add(monday(year, Month.MARCH, 2), 'Adelaide Cup Day')
                days.add(monday(year, Month.JUNE, 2), 'King\'s Birthday')
                days.add(monday(year, Month.OCTOBER, 1), 'Labour Day')
                break
            case TAS:
                days.add(monday(year, Month.MARCH, 2), 'Eight Hours Day')
                days.add(monday(year, Month.JUNE, 2), 'King\'s Birthday')
                break
            case VIC:
                days.add(monday(year, Month.MARCH, 2), 'Labour Day')
                days.add(monday(year, Month.JUNE, 2), 'King\'s Birthday')
                LocalDate grandFinalFriday = VIC_GRAND_FINAL_FRIDAY[year]
                if (grandFinalFriday != null) {
                    days.add(grandFinalFriday, 'Friday before the AFL Grand Final')
                }
                days.add(LocalDate.of(year, 11, 1).with(TemporalAdjusters.nextOrSame(DayOfWeek.TUESDAY)), 'Melbourne Cup Day')
                break
            case WA:
                if (year < WA_NEW_HOLIDAYS_FROM) {
                    days.add(monday(year, Month.MARCH, 1), 'Labour Day')
                    days.add(monday(year, Month.JUNE, 1), 'Western Australia Day')
                    days.add(LocalDate.of(year, 9, 30).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), 'King\'s Birthday')
                } else {
                    days.add(monday(year, Month.MARCH, 2), 'Labour Day')
                    days.add(monday(year, Month.JUNE, 2), 'King\'s Birthday')
                    days.add(monday(year, Month.NOVEMBER, 2), 'Western Australia Day')
                }
                break
        }

        days.christmas(state == SA ? 'Proclamation Day' : 'Boxing Day', state == TAS)
        return days.holidays(state)
    }

    /**
     * NSW (in the years it lists), the ACT and WA add the following Monday when Anzac Day falls on a weekend; QLD and the
     * NT move it to the Monday when it falls on a Sunday; SA, TAS and VIC keep it on 25 April only.
     */
    private static void anzacDay(AustralianState state, Year days) {
        LocalDate anzacDay = LocalDate.of(days.year, 4, 25)
        boolean addsMonday = state == WA ||
                (state == NSW && days.year in NSW_ANZAC_DAY_ADDITIONAL_DAY_YEARS) ||
                (state == ACT && days.year >= ACT_ANZAC_DAY_ADDITIONAL_DAY_FROM)
        boolean movedFromSunday = state == QLD || state == NT || (state == ACT && days.year < ACT_ANZAC_DAY_ADDITIONAL_DAY_FROM)

        if (movedFromSunday && anzacDay.dayOfWeek == DayOfWeek.SUNDAY) {
            days.add(anzacDay.plusDays(1), 'Anzac Day')
            return
        }
        days.add(anzacDay, 'Anzac Day')
        if (addsMonday && weekend(anzacDay)) {
            days.add(anzacDay.with(TemporalAdjusters.next(DayOfWeek.MONDAY)), additionalDay('Anzac Day'))
        }
    }

    /**
     * @return the nth Monday of the month
     */
    static LocalDate monday(int year, Month month, int n) {
        return LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(n, DayOfWeek.MONDAY))
    }

    /**
     * Easter Sunday in the Gregorian calendar (the anonymous Gregorian algorithm).
     */
    static LocalDate easterSunday(int year) {
        int a = year % 19
        int b = year.intdiv(100) as int
        int c = year % 100
        int d = b.intdiv(4) as int
        int e = b % 4
        int f = (b + 8).intdiv(25) as int
        int g = (b - f + 1).intdiv(3) as int
        int h = (19 * a + b - d - g + 15) % 30
        int i = c.intdiv(4) as int
        int k = c % 4
        int l = (32 + 2 * e + 2 * i - h - k) % 7
        int m = (a + 11 * h + 22 * l).intdiv(451) as int
        int n = h + l - 7 * m + 114
        return LocalDate.of(year, n.intdiv(31) as int, (n % 31) + 1)
    }

    private static boolean weekend(LocalDate date) {
        return date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
    }

    /**
     * The holidays of a year, by date. A day keeps the first holiday added on it.
     */
    private static class Year {

        final int year
        private final Map<LocalDate, String> days = new TreeMap<>()

        Year(int year) {
            this.year = year
        }

        void add(LocalDate date, String name) {
            days.putIfAbsent(date, name)
        }

        /**
         * New Year's Day, with an additional day (the following Monday) when it falls on a weekend; in TAS it moves to
         * the Monday instead.
         */
        void newYearsDay(boolean moves) {
            LocalDate date = LocalDate.of(year, 1, 1)
            if (!weekend(date)) {
                add(date, 'New Year\'s Day')
            } else if (moves) {
                add(nextFreeWeekday(date), 'New Year\'s Day')
            } else {
                add(date, 'New Year\'s Day')
                add(nextFreeWeekday(date), additionalDay('New Year\'s Day'))
            }
        }

        /**
         * The day, or the following Monday instead when it falls on a weekend.
         */
        void movedToMonday(LocalDate date, String name) {
            add(weekend(date) ? date.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) : date, name)
        }

        /**
         * Christmas Day and Boxing Day. When either falls on a weekend, the next weekday that isn't a holiday yet is
         * one too: Monday 27 December for a Saturday Christmas Day, Tuesday 28 December for a Sunday Boxing Day, and
         * Tuesday 27 December for a Sunday Christmas Day, as Boxing Day is on the Monday.
         *
         * @param boxingDay the name of 26 December: Proclamation Day in SA
         * @param boxingDayMoves true when 26 December on a weekend isn't a holiday itself and moves to the weekday (TAS)
         */
        void christmas(String boxingDay, boolean boxingDayMoves) {
            LocalDate christmas = LocalDate.of(year, 12, 25)
            LocalDate boxing = christmas.plusDays(1)
            add(christmas, 'Christmas Day')
            if (!boxingDayMoves || !weekend(boxing)) {
                add(boxing, boxingDay)
            }
            if (weekend(christmas)) {
                add(nextFreeWeekday(christmas), additionalDay('Christmas Day'))
            }
            if (weekend(boxing)) {
                add(nextFreeWeekday(boxing), boxingDayMoves ? boxingDay : additionalDay(boxingDay))
            }
        }

        private LocalDate nextFreeWeekday(LocalDate date) {
            LocalDate next = date.plusDays(1)
            while (weekend(next) || days.containsKey(next)) {
                next = next.plusDays(1)
            }
            return next
        }

        List<PublicHoliday> holidays(AustralianState state) {
            return days.collect { LocalDate date, String name -> new PublicHoliday(date, name, state) }
        }
    }
}
