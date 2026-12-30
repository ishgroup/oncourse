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

import javax.ws.rs.HttpMethod

/**
 * A link tool for tests that opens the given operations and counts its links. By default it opens a room.
 */
@CompileStatic
class FakeLinkTool extends FakeTool implements AssistantLinkTool {

    List<LinkOperation> operations = [new LinkOperation('/v1/list/entity/room/1', HttpMethod.GET)]
    AssistantCard card = new AssistantCard('Open room Main 1', '/room/1', null, 'Room', 1L, [])
    int links = 0

    FakeLinkTool() {
        name = 'fake_link'
        kind = AssistantToolKind.LINK
    }

    @Override
    List<LinkOperation> operations(Map<String, Object> input) {
        return operations
    }

    @Override
    AssistantLink link(Map<String, Object> input) throws AssistantToolException {
        links++
        return new AssistantLink(card, [linked: card.entity] as Map<String, Object>)
    }
}
