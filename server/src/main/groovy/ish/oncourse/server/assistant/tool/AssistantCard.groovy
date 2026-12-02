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
import groovy.transform.EqualsAndHashCode

/**
 * A card under a reply of the onCourse Assistant: a link that opens a record or a prefilled screen of onCourse.
 * onCourse builds it from a link tool's checked input, never from text of the AI model, and only for a screen or record
 * the user may open. It goes to the client only: the model gets a description without the record's data.
 */
@CompileStatic
@EqualsAndHashCode
final class AssistantCard {

    static final String LINK = 'link'

    final String type = LINK

    /**
     * What the link opens, e.g. "Open refund for Invoice 304". It may name the record, e.g. a contact, which the user may view
     */
    final String title

    /**
     * Route inside the app, with the prefill parameters, e.g. /paymentOut/new?invoiceId=12
     */
    final String route

    /**
     * The prefilled screen, e.g. refund, or null for a link to a record
     */
    final String screen

    /**
     * Entity of the record the link opens or the screen is prefilled from, e.g. Invoice
     */
    final String entity

    final Long entityId

    /**
     * Names of the fields the screen prefills, empty for a link to a record
     */
    final List<String> prefilledFields

    AssistantCard(String title, String route, String screen, String entity, Long entityId, List<String> prefilledFields) {
        this.title = title
        this.route = route
        this.screen = screen
        this.entity = entity
        this.entityId = entityId
        this.prefilledFields = Collections.unmodifiableList(prefilledFields == null ? new ArrayList<String>() : new ArrayList<String>(prefilledFields))
    }

    @Override
    String toString() {
        // the title may name a contact, keep it out of logs
        return "AssistantCard{${screen ?: 'record'}, ${entity}}"
    }
}
