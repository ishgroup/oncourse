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

import ish.oncourse.server.timetable.AustralianState
import ish.oncourse.server.timetable.PublicHoliday
import ish.oncourse.server.timetable.ScheduleProposal
import ish.oncourse.server.timetable.ScheduleProposal.Change
import ish.oncourse.server.timetable.ScheduleProposal.ChangeType
import ish.oncourse.server.timetable.TimetableClash
import ish.oncourse.server.timetable.TimetableClashSession
import ish.oncourse.server.timetable.TimetableClashType
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * plan_schedule isn't strict (SST-264, F13): Bedrock doesn't hold its input to the schema, so the model may send any
 * JSON. Its input check must say what is wrong and never throw. Its reasons name tutors only on the card.
 */
class PlanScheduleToolTest {

    private static final List<Object> WRONG_VALUES = [null, 42, 1.5, -3, '', 'x', true, [], [1], ['x': 1], [['type': 42]]]

    private static final Map<String, Object> VALID = [course: 'HLTAID011', firstDate: '2026-12-05', days: 'Saturday', sessions: 4,
                                                      endDate: '', start: '09:00', end: '16:30', places: 12, site: 'Sydney',
                                                      room: 'Room 2', tutor: 'J. Patel'].asImmutable()

    private final PlanScheduleTool tool = new PlanScheduleTool(null, null, null, null)

    @Test
    void testValidInput() {
        Assertions.assertNull(tool.invalidInput(VALID))
        PlanScheduleTool.PlanInput input = PlanScheduleTool.PlanInput.parse(VALID)
        Assertions.assertEquals('HLTAID011', input.course)
        Assertions.assertEquals(LocalDate.parse('2026-12-05'), input.firstDate)
        Assertions.assertEquals([DayOfWeek.SATURDAY] as Set, input.days)
        Assertions.assertEquals(4, input.sessions)
        Assertions.assertNull(input.endDate)
        Assertions.assertEquals(12, input.places)
        Assertions.assertEquals('Room 2', input.room)

        // empty strings, 0 and missing values are "not given"
        Map<String, Object> least = [course: 'id:12', firstDate: '2026-12-05', sessions: '3', start: '9:00', end: '12:00'] as Map<String, Object>
        Assertions.assertNull(tool.invalidInput(least))
        PlanScheduleTool.PlanInput parsed = PlanScheduleTool.PlanInput.parse(least)
        Assertions.assertTrue(parsed.days.empty)
        Assertions.assertNull(parsed.places)
        Assertions.assertNull(parsed.site)
        Assertions.assertNull(parsed.tutor)
        Assertions.assertNull(tool.invalidInput(least + [places: 0, site: '', room: ' ', tutor: '', days: '', endDate: '']))
        // a whole number may come as a decimal
        Assertions.assertNull(tool.invalidInput(least + [sessions: 4.0d]))

        // an end date instead of a number of sessions
        Map<String, Object> byEndDate = new LinkedHashMap<String, Object>(VALID)
        byEndDate.putAll([sessions: 0, endDate: '2027-01-30'])
        Assertions.assertNull(tool.invalidInput(byEndDate))
        Assertions.assertEquals(LocalDate.parse('2027-01-30'), PlanScheduleTool.PlanInput.parse(byEndDate).endDate)
        Assertions.assertNull(PlanScheduleTool.PlanInput.parse(byEndDate).sessions)
    }

    @Test
    void testDays() {
        [
                'Saturday'                  : [DayOfWeek.SATURDAY],
                'saturdays'                 : [DayOfWeek.SATURDAY],
                'Mon, Wed'                  : [DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY],
                'Monday and Wednesday'      : [DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY],
                'Tues/Thurs'                : [DayOfWeek.TUESDAY, DayOfWeek.THURSDAY],
        ].each { String text, List<DayOfWeek> days ->
            Assertions.assertEquals(days as Set, PlanScheduleTool.PlanInput.parse(VALID + [days: text]).days, text)
        }
        ['weekends', 'Sa', 'every week', 'Satur day'].each { String text ->
            Assertions.assertNotNull(tool.invalidInput(VALID + [days: text]), text)
        }
    }

    @Test
    void testWrongInputIsRefusedWithAMessage() {
        Assertions.assertNotNull(tool.invalidInput([:]))
        Assertions.assertNotNull(tool.invalidInput(null))
        // neither or both of sessions and endDate
        Assertions.assertNotNull(tool.invalidInput(VALID + [sessions: 0]))
        Assertions.assertNotNull(tool.invalidInput(VALID + [endDate: '2027-01-30']))
        Assertions.assertNotNull(tool.invalidInput(VALID + [sessions: 21]))
        Assertions.assertNotNull(tool.invalidInput(VALID + [sessions: 0, endDate: '2026-12-01']))
        Assertions.assertNotNull(tool.invalidInput(VALID + [sessions: 0, endDate: '2028-12-01']))
        Assertions.assertNotNull(tool.invalidInput(VALID + [start: '16:30', end: '09:00']))
        Assertions.assertNotNull(tool.invalidInput(VALID + [places: 10000]))
        Assertions.assertNotNull(tool.invalidInput(VALID + [room: 'x' * 101]))
        // a class reference isn't a course
        Assertions.assertNull(tool.invalidInput(VALID + [course: 'HLTAID011-3']), 'a course code may hold a dash')
    }

    /**
     * Each value of a valid input changed to each wrong value in turn: the check never throws, and a value that isn't
     * what the property takes is refused. A course code, a site, room or tutor name or id is any text or whole number
     * (it is looked up later), 42 is a valid number of places; an empty value is "not given" for the optional properties.
     */
    @Test
    void testEachValueOfTheWrongShapeIsRefusedWithAMessage() {
        Map<String, List<Object>> allowed = [
                course   : [42, 1.5, -3, 'x'],
                days     : [null, ''],
                endDate  : [null, ''],
                places   : [null, '', 42],
                site     : [null, '', 42, -3, 'x'],
                room     : [null, '', 42, -3, 'x'],
                tutor    : [null, '', 42, -3, 'x'],
        ]
        VALID.keySet().each { String property ->
            WRONG_VALUES.each { Object value ->
                Map<String, Object> changed = new LinkedHashMap<String, Object>(VALID)
                changed.put(property, value)
                String invalid = null
                Assertions.assertDoesNotThrow({ invalid = tool.invalidInput(changed) } as Executable, "${property} = ${value}".toString())
                boolean ok = (allowed[property] ?: []).any { it == value && it.getClass() == value?.getClass() } ||
                        (value == null && allowed[property]?.contains(null))
                if (!ok) {
                    Assertions.assertNotNull(invalid, "${property} = ${value}".toString())
                }
            }
            Map<String, Object> missing = new LinkedHashMap<String, Object>(VALID)
            missing.remove(property)
            Assertions.assertDoesNotThrow({ tool.invalidInput(missing) } as Executable, "${property} left out".toString())
        }
    }

    @Test
    void testToolIsNotStrictAndReadOnly() {
        Assertions.assertFalse(AssistantToolRegistry.strict(tool))
        Assertions.assertFalse(AssistantToolRegistry.definition(tool).strict)
        Assertions.assertEquals(AssistantToolKind.READ, tool.kind)
        Assertions.assertTrue(tool.kind.allowedInGuidanceOnly)
        Assertions.assertFalse(tool.returnsStudentData)
        Assertions.assertTrue(tool.pilotAllowed)
        Assertions.assertEquals('CourseClass', tool.apiQuery(VALID)[AssistantDenyList.ENTITY_PARAM])
        Assertions.assertEquals(['Course', 'Room'], tool.viewedEntities(VALID))
        Assertions.assertEquals(['Course'], tool.viewedEntities(VALID + [site: '', room: '']))
    }

    @Test
    void testReasons() {
        PublicHoliday boxingDay = new PublicHoliday(LocalDate.parse('2026-12-26'), 'Boxing Day', AustralianState.NSW)
        Change moved = new Change(type: ChangeType.MOVED, date: LocalDate.parse('2026-12-26'), session: 4,
                movedTo: LocalDate.parse('2027-01-02'),
                clash: new TimetableClash(type: TimetableClashType.HOLIDAY, date: LocalDate.parse('2026-12-26'), publicHoliday: boxingDay))
        Assertions.assertEquals('Sat 26 Dec is a public holiday (Boxing Day, NSW) → session 4 moved to Sat 2 Jan',
                PlanScheduleTool.describe(moved, null, 12, true))

        // a session not placed has no number
        Change notPlaced = new Change(type: ChangeType.NOT_PLACED, date: LocalDate.parse('2026-12-26'),
                clash: new TimetableClash(type: TimetableClashType.HOLIDAY, date: LocalDate.parse('2026-12-26'), publicHoliday: boxingDay))
        Assertions.assertEquals('Sat 26 Dec is a public holiday (Boxing Day, NSW) → no free day within a year to move its session to: one session fewer',
                PlanScheduleTool.describe(notPlaced, null, 12, false))

        TimetableClashSession other = new TimetableClashSession(classId: 7L, classCode: 'HLTAID011-3',
                start: LocalDateTime.parse('2026-12-19T09:00'), end: LocalDateTime.parse('2026-12-19T12:00'))
        Change room = new Change(type: ChangeType.ROOM, date: LocalDate.parse('2026-12-19'), session: 2,
                fromRoom: new ScheduleProposal.Room(2L, 'Room 2', 20), toRoom: new ScheduleProposal.Room(3L, 'Room 3', 16),
                clash: new TimetableClash(type: TimetableClashType.ROOM, date: LocalDate.parse('2026-12-19'), referenceName: 'Room 2', otherSession: other))
        Assertions.assertEquals('Sat 19 Dec: Room 2 is booked by HLTAID011-3 (09:00–12:00) → Room 3',
                PlanScheduleTool.describe(room, null, 12, false))

        Change tutor = new Change(type: ChangeType.TUTOR, date: LocalDate.parse('2026-12-19'), session: 2,
                fromTutor: new ScheduleProposal.Tutor(10L, 'Jaya Patel'), toTutor: new ScheduleProposal.Tutor(11L, 'Minh Nguyen'),
                clash: new TimetableClash(type: TimetableClashType.TUTOR, date: LocalDate.parse('2026-12-19'), referenceName: 'Jaya Patel',
                        otherSession: new TimetableClashSession(classId: 8L, classCode: 'CPR-1', start: other.start, end: other.end)))
        // the card names the tutors
        Assertions.assertEquals('Sat 19 Dec: Jaya Patel is rostered on CPR-1 (09:00–12:00) → Minh Nguyen',
                PlanScheduleTool.describe(tutor, null, 12, true))
        // the model never gets their names
        String forModel = PlanScheduleTool.describe(tutor, null, 12, false)
        Assertions.assertEquals('Sat 19 Dec: the tutor is rostered on CPR-1 (09:00–12:00) → another tutor of the course', forModel)

        // a tutor's unavailability is never explained
        Change unavailable = new Change(type: ChangeType.TUTOR_UNRESOLVED, date: LocalDate.parse('2026-12-19'), session: 2,
                fromTutor: new ScheduleProposal.Tutor(10L, 'Jaya Patel'),
                clash: new TimetableClash(type: TimetableClashType.TUTOR_UNAVAILABLE, date: LocalDate.parse('2026-12-19'),
                        referenceName: 'Jaya Patel', ruleDescription: 'Medical leave'))
        String card = PlanScheduleTool.describe(unavailable, null, 12, true)
        Assertions.assertTrue(card.startsWith('Sat 19 Dec: Jaya Patel is unavailable and no other tutor of the course is free'), card)
        Assertions.assertFalse(card.contains('Medical'), card)
        Assertions.assertFalse(PlanScheduleTool.describe(unavailable, null, 12, false).contains('Patel'))
    }
}
