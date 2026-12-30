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
import ish.math.Money
import ish.oncourse.server.assistant.AssistantConfig
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * How Confirm and Undo tell whether the records of a class fee changed: field by field, numbers and amounts by value.
 */
@CompileStatic
class ProposeClassFeeToolRecordsTest {

    @Test
    void numbersAndAmountsCompareByValueWhateverTheirScaleOrClass() {
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(new BigDecimal('200.0'), new BigDecimal('200.00')))
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(Integer.valueOf(5), Long.valueOf(5L)))
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(Money.of(new BigDecimal('227.27')), new BigDecimal('227.270')))
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(Long.valueOf(1764547200000L), Long.valueOf(1764547200000L)))
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(Double.valueOf(0.1d), new BigDecimal('0.1')))
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(null, null))
    }

    @Test
    void datesCompareByTheInstantWhateverTheirClass() {
        long instant = 1764547200123L
        java.sql.Timestamp timestamp = new java.sql.Timestamp(instant)
        Date date = new Date(instant)
        // Timestamp.equals(Date) is false for the same instant: compared by it, the record would look changed
        Assertions.assertFalse(timestamp.equals(date))
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(timestamp, date))
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(date, timestamp))
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(new java.sql.Date(instant), timestamp))
        // a date and its milliseconds, as the snapshots keep dates
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(timestamp, Long.valueOf(instant)))
        Assertions.assertTrue(ProposeClassFeeTool.sameValue(Long.valueOf(instant), date))

        Assertions.assertFalse(ProposeClassFeeTool.sameValue(new java.sql.Timestamp(instant + 1), date))
        Assertions.assertFalse(ProposeClassFeeTool.sameValue(date, new java.sql.Timestamp(instant - 1000)))
        Assertions.assertFalse(ProposeClassFeeTool.sameValue(date, null))
        Assertions.assertFalse(ProposeClassFeeTool.sameValue(date, String.valueOf(instant)))

        Map<String, Map<String, Object>> stored = new LinkedHashMap<>()
        stored.put('CourseClass 1', fields('startDateTime', timestamp, 'code', '123'))
        Map<String, Map<String, Object>> read = new LinkedHashMap<>()
        read.put('CourseClass 1', fields('startDateTime', date, 'code', '123'))
        Assertions.assertTrue(ProposeClassFeeTool.sameRecords(read, stored))
        Assertions.assertTrue(ProposeClassFeeTool.sameRecords(stored, read))
    }

    @Test
    void differentValuesOrKindsNeverMatch() {
        Assertions.assertFalse(ProposeClassFeeTool.sameValue(new BigDecimal('200.00'), new BigDecimal('200.01')))
        Assertions.assertFalse(ProposeClassFeeTool.sameValue(Money.of(new BigDecimal('227.27')), Money.of(new BigDecimal('227.28'))))
        Assertions.assertFalse(ProposeClassFeeTool.sameValue(null, BigDecimal.ZERO))
        Assertions.assertFalse(ProposeClassFeeTool.sameValue(BigDecimal.ZERO, null))
        // a number and a string are different kinds, even when they read the same
        Assertions.assertFalse(ProposeClassFeeTool.sameValue(Long.valueOf(5L), '5'))
        Assertions.assertFalse(ProposeClassFeeTool.sameValue(Boolean.TRUE, Integer.valueOf(1)))
        Assertions.assertFalse(ProposeClassFeeTool.sameValue('ATT1', 'ATT2'))
    }

    @Test
    void recordsCompareFieldByField() {
        Map<String, Map<String, Object>> stored = new LinkedHashMap<>()
        stored.put('ClassCost 11', fields('perUnitAmountExTax', new BigDecimal('227.27'), 'taxAdjustment', new BigDecimal('0.00'), 'modifiedOn', 1764547200000L))
        stored.put('CourseClass 1', fields('maximumPlaces', Integer.valueOf(100), 'code', '123'))
        Map<String, Map<String, Object>> sameValues = new LinkedHashMap<>()
        sameValues.put('ClassCost 11', fields('perUnitAmountExTax', Money.of(new BigDecimal('227.270')), 'taxAdjustment', BigDecimal.ZERO, 'modifiedOn', 1764547200000L))
        sameValues.put('CourseClass 1', fields('maximumPlaces', Long.valueOf(100L), 'code', '123'))

        Assertions.assertTrue(ProposeClassFeeTool.sameRecords(sameValues, stored))

        // a field changed
        Map<String, Map<String, Object>> changed = copy(stored)
        changed['ClassCost 11'].put('perUnitAmountExTax', new BigDecimal('300.00'))
        Assertions.assertFalse(ProposeClassFeeTool.sameRecords(changed, stored))
        // a field missing, or one more
        Map<String, Map<String, Object>> missing = copy(stored)
        missing['CourseClass 1'].remove('maximumPlaces')
        Assertions.assertFalse(ProposeClassFeeTool.sameRecords(missing, stored))
        Map<String, Map<String, Object>> extra = copy(stored)
        extra['CourseClass 1'].put('maximumPlaces2', Integer.valueOf(1))
        Assertions.assertFalse(ProposeClassFeeTool.sameRecords(extra, stored))
        // a record missing, e.g. a payment plan line deleted
        Map<String, Map<String, Object>> fewer = copy(stored)
        fewer.remove('CourseClass 1')
        Assertions.assertFalse(ProposeClassFeeTool.sameRecords(fewer, stored))
        // a field set to null
        Map<String, Map<String, Object>> cleared = copy(stored)
        cleared['ClassCost 11'].put('taxAdjustment', null)
        Assertions.assertFalse(ProposeClassFeeTool.sameRecords(cleared, stored))
        Assertions.assertFalse(ProposeClassFeeTool.sameRecords(null, stored))
    }

    /**
     * @param namesAndValues a field's name, then its value, for every field
     */
    private static Map<String, Object> fields(Object... namesAndValues) {
        Map<String, Object> fields = new LinkedHashMap<>()
        for (int i = 0; i < namesAndValues.length; i += 2) {
            fields.put(namesAndValues[i] as String, namesAndValues[i + 1])
        }
        return fields
    }

    private static Map<String, Map<String, Object>> copy(Map<String, Map<String, Object>> records) {
        Map<String, Map<String, Object>> copy = new LinkedHashMap<>()
        records.each { String key, Map<String, Object> fields -> copy.put(key, new LinkedHashMap<String, Object>(fields)) }
        return copy
    }

    /**
     * The configured limit of records per change set decides the most classes of a card: each class writes the class
     * and its ClassCost. More are split into batches (L-10), at most 10; a longer list than they hold is refused
     * before any class is read.
     */
    @Test
    void theConfiguredLimitDecidesTheMostClasses() {
        ProposeClassFeeTool tool = new ProposeClassFeeTool(null, null, new AssistantConfig(maxRecordsPerChangeSet: 10))
        List<String> fifty = (1..50).collect { int it -> "ATT1-${it}".toString() }

        Assertions.assertEquals(5, tool.maxClasses())
        Assertions.assertTrue(tool.description.contains('at most 50 classes'), tool.description)
        Assertions.assertTrue(tool.description.contains('split into batches of at most 5'), tool.description)
        Assertions.assertNull(tool.invalidInput([classes: fifty, fee: '250.00'] as Map<String, Object>))
        String refused = tool.invalidInput([classes: fifty + ['ATT1-51'], fee: '250.00'] as Map<String, Object>)
        Assertions.assertEquals('Give at most 50 classes: a proposal is split into at most 10 batches of 5 classes, as one ' +
                'card can change at most 10 records on this server, and each class changes 2, the class and its fee. ' +
                'Propose the rest once these are confirmed.', refused)

        Assertions.assertTrue(new ProposeClassFeeTool(null, null, new AssistantConfig()).description.contains('at most 250 classes'))
    }

    @Test
    void aClassMayBeGivenByTheReferenceOfAPageNote() {
        ProposeClassFeeTool tool = new ProposeClassFeeTool(null, null, new AssistantConfig())

        Assertions.assertNull(tool.invalidInput([classes: ['id:12', 'ATT1-3'], fee: '250.00'] as Map<String, Object>))
    }
}
