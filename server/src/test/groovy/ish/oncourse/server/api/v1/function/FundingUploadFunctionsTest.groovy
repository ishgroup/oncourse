/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.api.v1.function

import groovy.transform.CompileStatic
import ish.oncourse.server.api.v1.model.AvetmissExportFeeDTO
import ish.oncourse.server.api.v1.model.AvetmissExportFlavourDTO
import ish.oncourse.server.api.v1.model.AvetmissExportSettingsDTO
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import java.time.LocalDate

@CompileStatic
class FundingUploadFunctionsTest {

    private static String settingsJson(String flavour) {
        """{"flavour":"$flavour","fee":["Non VET"],"outcomesStart":"2026-01-01","outcomesEnd":"2026-03-31","includeLinkedOutcomes":true,"fundingContracts":[9,11],"classIds":[],"enrolmentIds":[],"noAssessment":false}"""
    }

    private static void assertSettings(AvetmissExportFlavourDTO expectedFlavour, String storedFlavour) {
        AvetmissExportSettingsDTO settings = FundingUploadFunctions.parseSettings(settingsJson(storedFlavour))

        Assertions.assertEquals(expectedFlavour, settings.flavour)
        Assertions.assertEquals([AvetmissExportFeeDTO.NON_VET], settings.fee)
        Assertions.assertEquals(LocalDate.of(2026, 1, 1), settings.outcomesStart)
        Assertions.assertEquals(LocalDate.of(2026, 3, 31), settings.outcomesEnd)
        Assertions.assertTrue(settings.includeLinkedOutcomes)
        Assertions.assertEquals([9L, 11L], settings.fundingContracts)
        Assertions.assertFalse(settings.noAssessment)
    }

    /**
     * Exports saved before the WA label was renamed still hold the old label.
     */
    @Test
    void testOldWaLabel() {
        assertSettings(AvetmissExportFlavourDTO.WA_DTWD_STATE_STARS_, "STARS (WA)")
    }

    @Test
    void testCurrentLabels() {
        AvetmissExportFlavourDTO.values().each { flavour ->
            assertSettings(flavour, flavour.toString())
        }
    }

    @Test
    void testEmptySettings() {
        Assertions.assertNull(FundingUploadFunctions.parseSettings(null))
        Assertions.assertNull(FundingUploadFunctions.parseSettings(""))
    }
}
