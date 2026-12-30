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
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * The records a change set writes, which its limit counts: every record once, the dependent ones too, e.g. the
 * ClassCost of a class fee, and the rows of one new record once.
 */
@CompileStatic
class AssistantChangeSetRecordsTest {

    private static final AssistantRequest REQUEST = new AssistantRequest(1L, 's1', 'Raise the fee')

    private static AssistantChangeSet.Change classFee(Long classId, Long costId) {
        return new AssistantChangeSet.Change('CourseClass', classId, "ATT1-${classId}".toString(), 'Fee (inc tax)', '$200.00',
                '$250.00', [:], [("Tax 3".toString()): [rate: 0.1] as Map<String, Object>] as Map<String, Map<String, Object>>,
                null, ["CourseClass ${classId}".toString(), "ClassCost ${costId}".toString()])
    }

    private static AssistantChangeSet changeSet(List<AssistantChangeSet.Change> changes) {
        return new AssistantChangeSet('change-set-1', REQUEST, 'propose_tool', 'Change', changes, [], [], [], 0L)
    }

    @Test
    void dependentRecordsAreCountedButNotTheOnesOnlyChecked() {
        AssistantChangeSet fees = changeSet([classFee(1L, 11L), classFee(2L, 12L)])

        // the tax both classes check isn't written
        Assertions.assertEquals(4, fees.recordCount)
    }

    @Test
    void aRecordWrittenByTwoChangesCountsOnce() {
        AssistantChangeSet.Change room = new AssistantChangeSet.Change('CourseClass', 1L, 'ATT1-1', 'Room', 'A', 'B', [:], [:])

        Assertions.assertEquals(['CourseClass 1'], room.writtenRecords)
        Assertions.assertEquals(2, changeSet([classFee(1L, 11L), room]).recordCount)
    }

    @Test
    void theRowsOfOneNewRecordCountOnce() {
        List<AssistantChangeSet.Change> rows = ['Name', 'Trigger', 'Status'].collect { String field ->
            new AssistantChangeSet.Change('Script', null, 'Automation "Welcome"', field, null, 'x', [:], [:])
        }
        AssistantChangeSet.Change other = new AssistantChangeSet.Change('Script', null, 'Automation "Reminder"', 'Name', null, 'x', [:], [:])

        Assertions.assertEquals(1, changeSet(rows).recordCount)
        Assertions.assertEquals(2, changeSet(rows + [other]).recordCount)
    }

    @Test
    void aChangeSetAtTheLimitPassesAndOneOverItIsRefused() {
        AssistantChangeSet fees = changeSet([classFee(1L, 11L), classFee(2L, 12L)])

        Assertions.assertNull(fees.tooManyRecords(4))
        Assertions.assertNull(fees.tooManyRecords(50))
        String refused = fees.tooManyRecords(3)
        Assertions.assertTrue(refused.startsWith('This change would write 4 records, but one proposal can change at most 3 records'), refused)
        Assertions.assertTrue(refused.contains('Propose it for fewer records'), refused)
    }
}
