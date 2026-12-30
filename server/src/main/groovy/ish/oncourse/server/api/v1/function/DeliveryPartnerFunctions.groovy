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

package ish.oncourse.server.api.v1.function

import groovy.transform.CompileStatic
import ish.oncourse.server.api.function.CayenneFunctions
import ish.oncourse.server.api.v1.model.ParticipantInvolvementTypeDTO
import ish.oncourse.server.api.validation.EntityValidator
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.types.ParticipantInvolvementType
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.SelectById

@CompileStatic
class DeliveryPartnerFunctions {

    static ParticipantInvolvementTypeDTO toRestInvolvementType(ParticipantInvolvementType type) {
        type ? ParticipantInvolvementTypeDTO.values()[0].fromDbType(type) : null
    }

    static Contact getDeliveryPartner(ObjectContext context, Long deliveryPartnerId) {
        deliveryPartnerId != null ? CayenneFunctions.getRecordById(context, Contact, deliveryPartnerId) : null
    }

    /**
     * @param currentPartnerId partner already saved on the record. It isn't required to be a company again,
     * otherwise the record couldn't be saved after its partner contact was changed to a person
     */
    static void validateDeliveryPartner(EntityValidator validator, ObjectContext context, Long id, Long deliveryPartnerId,
                                        ParticipantInvolvementTypeDTO involvementType, Long currentPartnerId) {
        if (deliveryPartnerId == null) {
            if (involvementType != null) {
                validator.throwClientErrorException(id, 'deliveryPartnerId', 'Delivery partner is required when participant involvement type is set.')
            }
            return
        }
        if (involvementType == null) {
            validator.throwClientErrorException(id, 'participantInvolvementType', 'Participant involvement type is required when delivery partner is set.')
        }
        if (deliveryPartnerId == currentPartnerId) {
            return
        }
        Contact partner = SelectById.query(Contact, deliveryPartnerId).selectOne(context)
        if (partner == null) {
            validator.throwClientErrorException(id, 'deliveryPartnerId', "Delivery partner doesn't exist.")
        }
        if (!partner.isCompany) {
            validator.throwClientErrorException(id, 'deliveryPartnerId', 'Delivery partner must be a company.')
        }
    }
}
