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

package ish.oncourse.server.api.traits

import ish.oncourse.server.api.v1.model.ParticipantInvolvementTypeDTO
import ish.oncourse.types.ParticipantInvolvementType

trait ParticipantInvolvementTypeDTOTrait {

    ParticipantInvolvementType getDbType() {
        switch (this as ParticipantInvolvementTypeDTO) {
            case ParticipantInvolvementTypeDTO.TRAINING:
                return ParticipantInvolvementType.TRAINING
            case ParticipantInvolvementTypeDTO.ASSESSMENT:
                return ParticipantInvolvementType.ASSESSMENT
            case ParticipantInvolvementTypeDTO.TRAINING_AND_ASSESSMENT:
                return ParticipantInvolvementType.TRAINING_AND_ASSESSMENT
            default:
                throw new IllegalArgumentException("${toString()}")
        }
    }

    ParticipantInvolvementTypeDTO fromDbType(ParticipantInvolvementType dataType) {
        if (!dataType) {
            return null
        }
        switch (dataType) {
            case ParticipantInvolvementType.TRAINING:
                return ParticipantInvolvementTypeDTO.TRAINING
            case ParticipantInvolvementType.ASSESSMENT:
                return ParticipantInvolvementTypeDTO.ASSESSMENT
            case ParticipantInvolvementType.TRAINING_AND_ASSESSMENT:
                return ParticipantInvolvementTypeDTO.TRAINING_AND_ASSESSMENT
            default:
                throw new IllegalArgumentException("$dataType.displayName")
        }
    }
}
