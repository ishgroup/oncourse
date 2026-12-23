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

package ish.oncourse.server.assistant

import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.tool.AutomationBlocks
import ish.oncourse.server.assistant.tool.ProposeAutomationTool
import ish.oncourse.server.cayenne.Script

/**
 * The guard of the automations the onCourse Assistant drafts (SST-264), whatever saves or runs them: their key code
 * starts with {@code assistant.}, which only the assistant gives and which is read only once saved. Such an automation
 * holds only approved blocks, checked as the assistant checks them ({@link AutomationBlocks#compiledShapeAllowed}), a
 * name of plain characters (onCourse writes the name into the prefix of the script it runs) and no options or
 * variables (onCourse binds them into the script). Anything else is refused when it is saved, through the REST API and
 * by {@link Script#validateForSave}, and before it runs ({@code GroovyScriptService.runScript}).
 * <p>
 * Automations of any other key code, the college's own, aren't checked here.
 */
@CompileStatic
final class AssistantScriptGuard {

    static final String KEY_CODE_PREFIX = ProposeAutomationTool.KEY_CODE_PREFIX

    static final String NOT_BLOCKS = 'An automation the onCourse Assistant drafted (its key code starts with assistant.) ' +
            'holds only its approved query, message and report blocks. To change it in Groovy, create a new automation ' +
            'and copy what you need into it.'
    static final String NOT_PLAIN_NAME = 'An automation the onCourse Assistant drafted (its key code starts with ' +
            'assistant.) has a name of letters, numbers, spaces and ( ) & , . : + - _ only.'
    static final String HAS_BINDINGS = 'An automation the onCourse Assistant drafted (its key code starts with ' +
            'assistant.) has no options or variables. To add them, create a new automation and copy what you need into it.'

    private AssistantScriptGuard() {
    }

    /**
     * @return true if the automation is one the onCourse Assistant drafted, by its key code
     */
    static boolean isAssistantScript(String keyCode) {
        return keyCode != null && keyCode.trim().startsWith(KEY_CODE_PREFIX)
    }

    /**
     * @return why the automation can't be saved or run, or null if it isn't one the assistant drafted or is as the
     * assistant drafts them
     */
    static String problem(Script script) {
        return problem(script.keyCode, script.name, script.script, script.automationBindings?.size() ?: 0)
    }

    /**
     * @param bindings how many options and variables the automation has
     * @return why the automation can't be saved or run, or null if it isn't one the assistant drafted or is as the
     * assistant drafts them
     */
    static String problem(String keyCode, String name, String body, int bindings) {
        if (!isAssistantScript(keyCode)) {
            return null
        }
        // untrimmed, as the prefix of the script names it: a name ending in a line break is refused (SST-264, F18)
        if (name == null || !(name ==~ ProposeAutomationTool.NAME_PATTERN)) {
            return NOT_PLAIN_NAME
        }
        if (bindings > 0) {
            return HAS_BINDINGS
        }
        return AutomationBlocks.compiledShapeAllowed(body) ? null : NOT_BLOCKS
    }

    /**
     * The body of an automation the assistant drafted as it is saved: rendered again from its blocks, so the
     * Automations screen's own rendering of the cards, or a body trimmed by the REST API, saves as the assistant renders
     * it (see {@link AutomationBlocks#normalise}). Any other body is left as it is, for {@link #problem} to refuse.
     *
     * @return the body to save
     */
    static String bodyToSave(String keyCode, String body) {
        if (!isAssistantScript(keyCode) || body == null) {
            return body
        }
        return AutomationBlocks.normalise(body) ?: body
    }
}
