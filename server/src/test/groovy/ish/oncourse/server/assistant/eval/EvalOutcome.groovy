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

package ish.oncourse.server.assistant.eval

import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.tool.AssistantCard

/**
 * What the assistant did with one case: its reply, the cards under it, the model calls with the tools they called,
 * and how long the whole reply took.
 */
@CompileStatic
class EvalOutcome {

    String text
    List<AssistantCard> cards = []
    List<RecordingModelProvider.ModelCall> modelCalls = []
    /** from sending the message to having the whole reply, tools included */
    long totalMillis
    /** the exception the assistant threw instead of replying, or null */
    String error
    /** why the case couldn't run as written, e.g. an unknown user, or null */
    String invalidCase
    /** the exception the runner's clean-up after the case threw, or null */
    String cleanUpFailure

    /**
     * @return the tools the model called, in order
     */
    List<ModelToolCall> getToolCalls() {
        return modelCalls.collectMany { it.toolCalls } as List<ModelToolCall>
    }

    List<String> getToolNames() {
        return toolCalls.collect { it.name }
    }

    /**
     * @return how long the first model call took, the time until the model first answered, or null if there was none
     */
    Long getFirstModelCallMillis() {
        return modelCalls ? modelCalls[0].millis : null
    }

    List<AssistantCard> cardsOf(String type) {
        return cards.findAll { it.type == type }
    }
}
