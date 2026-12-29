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

import com.google.inject.Inject
import groovy.transform.CompileStatic
import ish.oncourse.server.ICayenneService
import org.apache.cayenne.Persistent

import javax.ws.rs.HttpMethod

/**
 * Links to a record the answer mentions: a card under the reply opens it in onCourse. Only the records of
 * {@link AssistantLinks#ENTITIES} are linked, and only when the user may view them.
 */
@CompileStatic
class LinkToRecordTool implements AssistantLinkTool {

    static final String NAME = 'link_to_record'

    private final ICayenneService cayenneService

    @Inject
    LinkToRecordTool(ICayenneService cayenneService) {
        this.cayenneService = cayenneService
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return """\
Shows a link to an onCourse record under your reply, as a card the user clicks to open the record. Use it when your \
answer is about a particular record the user will want to open. onCourse builds the link: never write URLs yourself. \
It is refused when the user's role can't view the record. Changes nothing.
References: ${AssistantLinks.REFERENCES}""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (AssistantLinks.ENTITY)   : [type: 'string', enum: AssistantLinks.ENTITIES,
                                             description: 'Entity of the record'] as Map<String, Object>,
                (AssistantLinks.REFERENCE): [type: 'string', description: 'Reference of the record, see the references'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.LINK
    }

    /**
     * Not used: see {@link #operations}
     */
    @Override
    String getApiPath() {
        return '/v1/list/entity'
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.GET
    }

    @Override
    boolean isReturnsStudentData() {
        // the model is told the entity and its own reference only, the card naming the record goes to the user
        return false
    }

    @Override
    boolean isPilotAllowed() {
        return true
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        String entity = AssistantLinks.entity(input.get(AssistantLinks.ENTITY))
        if (!entity) {
            return "Unknown entity. Links are made to ${AssistantLinks.ENTITIES.join(', ')} records.".toString()
        }
        return AssistantLinks.invalidReference(entity, AssistantLinks.reference(input.get(AssistantLinks.REFERENCE)))
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    @Override
    List<LinkOperation> operations(Map<String, Object> input) {
        String entity = AssistantLinks.entity(input.get(AssistantLinks.ENTITY))
        return [AssistantLinks.viewBeforeLookup(entity, AssistantLinks.reference(input.get(AssistantLinks.REFERENCE)))]
    }

    @Override
    AssistantLink link(Map<String, Object> input) throws AssistantToolException {
        String entity = AssistantLinks.entity(input.get(AssistantLinks.ENTITY))
        String reference = AssistantLinks.reference(input.get(AssistantLinks.REFERENCE))
        Persistent record = AssistantLinks.find(entity, reference, cayenneService.newReadonlyContext)
        Long id = AssistantLinks.id(record)
        AssistantCard card = new AssistantCard("Open ${AssistantLinks.name(record)}".toString(), AssistantLinks.route(entity, id),
                null, entity, id, [])
        return new AssistantLink(card, [
                linked   : entity,
                reference: reference,
                shown    : 'The link is shown to the user as a card under your reply. Mention it briefly; never write its URL. ' +
                        AssistantLinks.NOT_OPENED,
        ] as Map<String, Object>)
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        return link(input).result
    }
}
