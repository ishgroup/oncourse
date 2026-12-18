/*
 * Copyright ish group pty ltd 2020.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.cayenne

import groovy.time.BaseDuration
import groovy.time.TimeCategory
import groovy.time.TimeDuration
import ish.common.types.SessionRepetitionType

import java.util.concurrent.TimeUnit

import static ish.common.types.SessionRepetitionType.*


trait UnavailableRuleTrait {

    abstract Date getStartDateTime()

    abstract Date getEndDateTime()

    abstract Boolean getAllDay()

    abstract SessionRepetitionType getRecurrenceFrequency()

    abstract Date getUntilDateTime()

    abstract Integer getRepetitionCount()

    /**
     * Checks the rule against a session in the server time zone.
     */
    boolean isClashed(Date sessionStart, Date sessionEnd) {
        return isClashed(sessionStart, sessionEnd, TimeZone.getDefault())
    }

    /**
     * Checks whether a session overlaps the rule or one of its repeats.
     *
     * All-day rules are saved as server time zone midnights. They are calendar days, so here they cover
     * the same days in {@code timeZone} (the session's site time zone) and repeat on that zone's calendar.
     * Timed rules are fixed moments and repeat on the server time zone calendar.
     */
    boolean isClashed(Date sessionStart, Date sessionEnd, TimeZone timeZone) {
        Date now = new Date()
        boolean allDay = getAllDay() as boolean
        TimeZone ruleZone = allDay ? timeZone : TimeZone.getDefault()
        Date holidayStart = allDay ? startOfDay(getStartDateTime(), timeZone) : getStartDateTime()
        Date holidayEnd = allDay ? shift(startOfDay(getEndDateTime(), timeZone), timeZone, new TimeDuration(0, 23, 59, 0, 0)) : getEndDateTime()

        if (getRecurrenceFrequency() == null || getRecurrenceFrequency() == NONE_CHOICE ) {
            //chek one time repeat holidays
            if (holidayEnd < now) {
                return false
            } else {
                return isOverlap(sessionStart, sessionEnd, holidayStart, holidayEnd)
            }
        } else {
            // session finish before holiday start
            if (holidayStart > sessionEnd) {
                return false
            }

            Date until
            if (getUntilDateTime() != null) {
                // filter out holudays which has certain end repetition date
                until = allDay ? startOfDay(getUntilDateTime(), timeZone) : getUntilDateTime()
            } else if (getRepetitionCount() != null ) {
                Date lastEnd = allDay ? startOfDay(getEndDateTime(), timeZone) : getEndDateTime()
                until = shift(lastEnd, ruleZone, repeatInterval(getRecurrenceFrequency(), getRepetitionCount()))
            } else {
                //limit infinitely repited holudays with session end date
                until = sessionEnd
            }

            if (until < now || until < sessionStart) {
                // holiday in past or finish before session start
                return false
            }

            SessionRepetitionType frequency = getRecurrenceFrequency()
            BaseDuration intervalDuration = TimeCategory.minus(holidayEnd, holidayStart)
            // false when the rule doesn't repeat on a fixed interval: only the rule itself is checked then
            boolean repeats = repeatInterval(frequency, 1) != null
            int repeat = 0
            Date sessionFrom = sessionStart != null && sessionStart < sessionEnd ? sessionStart : sessionEnd
            if (repeats && sessionFrom != null) {
                // repeats which end a day before the session can't overlap it, so skip them instead of checking each
                long intervalLength = Math.abs(holidayEnd.time - holidayStart.time)
                Date skipBefore = new Date(sessionFrom.time - intervalLength - TimeUnit.DAYS.toMillis(1))
                repeat = repeatsBefore(holidayStart, skipBefore, frequency, ruleZone)
            }
            boolean clash = false
            Date currentRepeateIntervalStart = repeatStart(holidayStart, frequency, repeat, ruleZone)
            while (currentRepeateIntervalStart <= until && !clash) {
                Date currentRepeateIntervalEnd = repeat == 0 ? holidayEnd : shift(currentRepeateIntervalStart, ruleZone, intervalDuration)
                clash = isOverlap(sessionStart, sessionEnd, currentRepeateIntervalStart, currentRepeateIntervalEnd)
                if (!repeats) {
                    break
                }
                repeat++
                currentRepeateIntervalStart = repeatStart(holidayStart, frequency, repeat, ruleZone)
            }

            return clash
        }
    }

    /**
     * Each repeat is counted from the rule start, not from the previous repeat, so it keeps the rule's day and time:
     * a monthly rule on the 31st falls on the last day of shorter months and on the 31st again after them,
     * and a time that a DST change skips on one day is back on the next.
     *
     * @return the start of the repeat number {@code repeat}, the rule start itself for 0
     */
    private Date repeatStart(Date first, SessionRepetitionType frequency, int repeat, TimeZone timeZone) {
        return repeat == 0 ? first : shift(first, timeZone, repeatInterval(frequency, repeat))
    }

    /**
     * @return the largest number of repeats from {@code from} that still start before {@code limit}
     */
    private int repeatsBefore(Date from, Date limit, SessionRepetitionType frequency, TimeZone timeZone) {
        long count
        switch (frequency) {
            case MONTH_CHOICE:
            case YEAR_CHOICE:
                Calendar start = Calendar.getInstance(timeZone)
                start.setTime(from)
                Calendar end = Calendar.getInstance(timeZone)
                end.setTime(limit)
                long months = (end.get(Calendar.YEAR) - start.get(Calendar.YEAR)) * 12L + end.get(Calendar.MONTH) - start.get(Calendar.MONTH)
                count = frequency == MONTH_CHOICE ? months : months.intdiv(12L) as long
                break
            default:
                count = (limit.time - from.time).intdiv(repeatInterval(frequency, 1).toMilliseconds()) as long
        }
        // the estimate can be a repeat or two off, as days change length with DST and months differ
        int result = Math.max(0L, Math.min(count, Integer.MAX_VALUE - 1L)) as int
        while (result > 0 && !shift(from, timeZone, repeatInterval(frequency, result)).before(limit)) {
            result--
        }
        while (shift(from, timeZone, repeatInterval(frequency, result + 1)).before(limit)) {
            result++
        }
        return result
    }

    /**
     * @return the duration of {@code count} repeats, or null when the rule doesn't repeat on a fixed interval
     */
    private BaseDuration repeatInterval(SessionRepetitionType repeatType, Integer count) {
        switch (repeatType) {
            case HOUR_CHOICE:
                return TimeCategory.getHours(count)
            case DAY_CHOICE:
                return TimeCategory.getDays(count)
            case WEEK_CHOICE:
                return TimeCategory.getWeeks(count)
            case MONTH_CHOICE:
                return TimeCategory.getMonths(count)
            case YEAR_CHOICE:
                return TimeCategory.getYears(count)
            default:
                return null
        }
    }

    /**
     * Same as {@code date + duration} under TimeCategory, but on the calendar of the given time zone.
     */
    private Date shift(Date date, TimeZone timeZone, BaseDuration duration) {
        if (duration == null) {
            return date
        }
        Calendar calendar = Calendar.getInstance(timeZone)
        calendar.setTime(date)
        calendar.add(Calendar.YEAR, duration.years)
        calendar.add(Calendar.MONTH, duration.months)
        calendar.add(Calendar.DAY_OF_YEAR, duration.days)
        calendar.add(Calendar.HOUR_OF_DAY, duration.hours)
        calendar.add(Calendar.MINUTE, duration.minutes)
        calendar.add(Calendar.SECOND, duration.seconds)
        calendar.add(Calendar.MILLISECOND, duration.millis)
        return calendar.getTime()
    }

    /**
     * All-day dates are saved as midnights of the server time zone (see LocalDateUtils.valueToDate).
     * @return the start of the same calendar day in the given time zone
     */
    private Date startOfDay(Date date, TimeZone timeZone) {
        Calendar saved = Calendar.getInstance()
        saved.setTime(date)
        Calendar day = Calendar.getInstance(timeZone)
        day.clear()
        day.set(saved.get(Calendar.YEAR), saved.get(Calendar.MONTH), saved.get(Calendar.DAY_OF_MONTH))
        return day.getTime()
    }

    private boolean isOverlap(Date sessionStart, Date sessionEnd, Date holidayStart, Date holidayEnd) {
        (sessionStart >= holidayStart && sessionStart <= holidayEnd) ||
                (sessionEnd >= holidayStart && sessionEnd <= holidayEnd) ||
                (sessionStart <= holidayStart && sessionEnd >= holidayEnd) ||
                (sessionStart >= holidayStart && sessionEnd <= holidayEnd)
    }


}
