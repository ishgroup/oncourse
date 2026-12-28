/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.api.v1.function

import groovy.transform.CompileStatic
import ish.oncourse.common.ExportJurisdiction
import ish.oncourse.server.api.v1.model.AvetmissExportFlavourDTO
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

@CompileStatic
class AvetmissExportFlavourTest {

    /**
     * Export and funding contract requests look up the jurisdiction by its label, so both enums must use the same labels.
     */
    @Test
    void testLabelsMatchJurisdictions() {
        AvetmissExportFlavourDTO.values().each { flavour ->
            ExportJurisdiction jurisdiction = flavour.getDbType()
            Assertions.assertEquals(jurisdiction.displayName, flavour.toString())
            Assertions.assertEquals(flavour, flavour.fromDbType(jurisdiction))
        }
    }

    @Test
    void testWaLabelAndStoredValue() {
        Assertions.assertEquals("WA DTWD (state STARS)", ExportJurisdiction.WA.displayName)
        Assertions.assertEquals(9, ExportJurisdiction.WA.databaseValue)
    }
}
