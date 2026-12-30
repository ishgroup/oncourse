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
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.AssistantConfig

import javax.ws.rs.HttpMethod

/**
 * "Undo that" (A-21): shows the review card of the latest change the user confirmed in this conversation again, under
 * the reply, so that the user undoes it with the card's own Undo. The tool undoes nothing itself: only the user does,
 * by clicking Undo, as on the card where they confirmed it. When the latest change can't be undone, there is no card,
 * and the model is told why, e.g. the automation it saved was enabled since.
 * <p>
 * It has no input. It is of kind {@link AssistantToolKind#PROPOSE}, so that it is offered only while the server allows
 * data changes and Guidance only is off, and isn't strict (see {@link AssistantToolRegistry#definition}). The executor
 * runs it with the user's message, which says whose conversation it is ({@link AssistantToolExecutor}).
 */
@Singleton
@CompileStatic
class UndoLastChangeTool implements AssistantTool {

    static final String NAME = 'undo_last_change'

    private final AssistantConfig config

    @Inject
    UndoLastChangeTool(AssistantConfig config) {
        this.config = config
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Shows the review card of the latest change the user confirmed in this conversation again, under your reply, with its \
Undo button, when the user asks to undo it, e.g. "Undo that" or "Undo the last change". It undoes nothing itself: \
the user clicks Undo on the card, and onCourse checks again that they may and that the records haven't changed since. \
When the latest change can't be undone the result says why: tell the user. After it, say in one sentence which \
change the card shows and that they click Undo to undo it, and never say it was undone. Give no input.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return Collections.<String, Object>emptyMap()
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.PROPOSE
    }

    @Override
    String getApiPath() {
        return '/v1/assistant/message'
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.POST
    }

    @Override
    boolean isReturnsStudentData() {
        return false
    }

    /**
     * Only when the server allows data changes: the pilot stays read-only, and there is nothing to undo.
     */
    @Override
    boolean isPilotAllowed() {
        return config.dataChanges
    }

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    /**
     * Not strict: the model may send anything, so anything but no input is refused.
     */
    @Override
    String invalidInput(Map<String, Object> input) {
        // isEmpty(), not .empty: on a Map, .empty reads the key "empty"
        return input == null || input.isEmpty() ? null : 'Give no input: call undo_last_change with an empty object.'
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    /**
     * Never called: the executor shows the card instead, as it needs the user's message.
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        throw new UnsupportedOperationException('The executor offers the undo')
    }
}
