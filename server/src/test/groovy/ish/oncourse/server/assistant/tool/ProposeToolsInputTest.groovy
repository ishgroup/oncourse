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

import ish.oncourse.server.assistant.AssistantConfig
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

/**
 * The propose tools aren't strict (SST-264, F13): Bedrock doesn't hold their input to the schema, so the model may send
 * any JSON. The executor asks the tool whether the input is valid before anything else reads it, outside any catch:
 * for input of the wrong shape, each tool must say what is wrong, never throw, so the model gets an error to correct
 * and the reply goes on.
 */
class ProposeToolsInputTest {

    private static final List<Object> WRONG_VALUES = [null, 42, 1.5, '', 'x', true, [], [1], ['x': 1], [['type': 42]]]

    @Test
    void inputOfTheWrongShapeIsRefusedWithAMessage() {
        AssistantConfig config = new AssistantConfig(dataChanges: true)
        List<AssistantTool> tools = [new ProposeClassFeeTool(null, null, config), new ProposeSavedFilterTool(null, null, null, null, config),
                                     new ProposeAutomationTool(null, null, null, null, config)] as List<AssistantTool>

        tools.each { AssistantTool tool ->
            List<String> properties = tool.inputProperties.keySet().toList()
            List<Map<String, Object>> inputs = [[:] as Map<String, Object>]
            WRONG_VALUES.each { Object value ->
                // every property of the wrong value, and each one alone
                inputs.add(properties.collectEntries { String it -> [(it): value] } as Map<String, Object>)
                properties.each { String property -> inputs.add([(property): value] as Map<String, Object>) }
            }
            inputs.each { Map<String, Object> input ->
                String invalid = null
                Assertions.assertDoesNotThrow({ invalid = tool.invalidInput(input) } as Executable, "${tool.name} ${input}".toString())
                Assertions.assertNotNull(invalid, "${tool.name} ${input}".toString())
            }
        }
    }
}
