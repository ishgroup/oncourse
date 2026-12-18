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
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * The totals of an invoice line the revenue figures add up, without a database
 */
@CompileStatic
class ReportFiguresToolLineTotalsTest {

    @Test
    void aLineWithoutDiscountOrTaxCountsNone() {
        Money[] totals = ReportFiguresTool.lineTotals(Money.of('100.00'), null as Money, null as BigDecimal, 2.0G)

        Assertions.assertEquals(Money.of('200.00'), totals[0])
        Assertions.assertEquals(Money.of('200.00'), totals[1])
    }

    @Test
    void aLineWithDiscountAndTaxCountsBoth() {
        Money[] totals = ReportFiguresTool.lineTotals(Money.of('100.00'), Money.of('10.00'), 9.00G, 2.0G)

        Assertions.assertEquals(Money.of('198.00'), totals[0])
        Assertions.assertEquals(Money.of('180.00'), totals[1])
    }
}
