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
                                     new ProposeAutomationTool(null, null, null, null, config),
                                     // the prefill tools aren't strict either, so they check the shape of their input too
                                     new PrefillNewCourseTool(null), new PrefillNewEmailTemplateTool(null),
                                     new PrefillDuplicateClassesTool(null, null, null),
                                     // offer_choices isn't strict either (A-23)
                                     new OfferChoicesTool(null, null, null)] as List<AssistantTool>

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

    /**
     * A valid input of each tool, then one value of it changed at a time, nested ones too: each wrong value in that
     * place, and the value left out. Every check of the input is reached, not only the first.
     */
    @Test
    void eachValueOfTheWrongShapeIsRefusedWithAMessage() {
        AssistantConfig config = new AssistantConfig(dataChanges: true)
        Map<AssistantTool, Map<String, Object>> valid = new LinkedHashMap<AssistantTool, Map<String, Object>>()
        valid.put(new ProposeClassFeeTool(null, null, config), [classes: ['ABC-1'], fee: '250.00'] as Map<String, Object>)
        valid.put(new ProposeSavedFilterTool(null, null, null, null, config),
                [entity: 'CourseClass', aql: 'isCancelled is false', name: 'Open classes', shared: true] as Map<String, Object>)
        valid.put(new ProposeAutomationTool(null, null, null, null, config),
                [name   : 'Weekly enrolments', description: 'Every Monday',
                 trigger: [type: 'Schedule', entity: '', schedule: 'Weekly (Monday about 7am)'],
                 blocks : [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                           [type: 'message', to: 'sam@example.edu', subject: 'Enrolments', content: 'Attached.']]] as Map<String, Object>)
        valid.put(new PrefillNewCourseTool(null),
                [name: 'Fashion Design Traineeship', code: 'FD1', traineeship: true, qualification: 'MST40519'] as Map<String, Object>)
        valid.put(new PrefillNewEmailTemplateTool(null),
                [name: 'Class reminder', entity: 'Enrolment', subject: 'Your class starts soon', body: 'Hi ${to.firstName}'] as Map<String, Object>)
        valid.put(new PrefillDuplicateClassesTool(null, null, null),
                [aql: 'isCancelled is false', startsOn: '2027-04-27', fromDate: '2027-01-27', days: 0, leaveOut: []] as Map<String, Object>)
        valid.put(new OfferChoicesTool(null, null, null), [entity: 'Site', aql: ''] as Map<String, Object>)

        valid.each { AssistantTool tool, Map<String, Object> input ->
            Assertions.assertNull(tool.invalidInput(input), tool.name)
            paths(input).each { List<Object> path ->
                (WRONG_VALUES + [MISSING]).each { Object value ->
                    Map<String, Object> changed = changed(input, path, value)
                    String invalid = null
                    Assertions.assertDoesNotThrow({ invalid = tool.invalidInput(changed) } as Executable,
                            "${tool.name} ${path} = ${value}".toString())
                    // a value that isn't text, where the input has another value, is refused; but where the tool reads
                    // none: the entity of a Schedule trigger, which has no entity
                    boolean wrongType = value != null && !value.is(MISSING) && !(value instanceof String) &&
                            value != valueAt(input, path) && path != ['trigger', 'entity']
                    if (wrongType) {
                        Assertions.assertNotNull(invalid, "${tool.name} ${path} = ${value}".toString())
                    }
                }
            }
        }
    }

    private static final Object MISSING = new Object() {
        @Override
        String toString() { return '(left out)' }
    }

    /**
     * @return the path of every value in the input: map keys and list indexes
     */
    private static List<List<Object>> paths(Object value, List<Object> prefix = []) {
        List<List<Object>> found = []
        if (value instanceof Map) {
            (value as Map).each { Object key, Object it -> found.add(prefix + [key]); found.addAll(paths(it, prefix + [key])) }
        } else if (value instanceof List) {
            (value as List).eachWithIndex { Object it, int index -> found.add(prefix + [index]); found.addAll(paths(it, prefix + [index])) }
        }
        return found
    }

    /**
     * @return a deep copy of the input with the value at the path replaced, or left out
     */
    private static Map<String, Object> changed(Map<String, Object> input, List<Object> path, Object value) {
        Object copy = copy(input)
        Object parent = copy
        path.init().each { Object step -> parent = parent instanceof Map ? (parent as Map).get(step) : (parent as List).get(step as int) }
        Object last = path.last()
        if (parent instanceof Map) {
            if (value.is(MISSING)) {
                (parent as Map).remove(last)
            } else {
                (parent as Map).put(last, value)
            }
        } else if (value.is(MISSING)) {
            (parent as List).remove(last as int)
        } else {
            (parent as List).set(last as int, value)
        }
        return copy as Map<String, Object>
    }

    private static Object valueAt(Object input, List<Object> path) {
        Object value = input
        path.each { Object step -> value = value instanceof Map ? (value as Map).get(step) : (value as List).get(step as int) }
        return value
    }

    private static Object copy(Object value) {
        if (value instanceof Map) {
            return (value as Map).collectEntries { Object k, Object v -> [(k): copy(v)] }
        }
        if (value instanceof List) {
            return (value as List).collect { Object it -> copy(it) }
        }
        return value
    }
}
