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
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * What the log says of a tool that broke: enough to find the cause, never the exception's message, which may quote a
 * record's data
 */
@CompileStatic
class AssistantToolFailureLogTest {

    @Test
    void namesTheTypeAndPlaceButNeverTheMessage() {
        String described = AssistantToolExecutor.describeFailure(thrown {
            throw new IllegalStateException('Jane Citizen jane@example.com')
        })

        Assertions.assertTrue(described.startsWith('IllegalStateException at '), described)
        Assertions.assertTrue(described.contains(AssistantToolFailureLogTest.simpleName), described)
        Assertions.assertFalse(described.contains('Jane') || described.contains('example.com'), described)
    }

    @Test
    void namesTheTypeOfTheRootCause() {
        String described = AssistantToolExecutor.describeFailure(thrown {
            throw new RuntimeException('outer Jane', new IllegalArgumentException('middle Jane', new ArithmeticException('inner Jane')))
        })

        Assertions.assertTrue(described.startsWith('RuntimeException caused by ArithmeticException at '), described)
        Assertions.assertFalse(described.contains('Jane'), described)
    }

    @Test
    void exceptionsWithoutOwnFramesOrWithALoopOfCauses() {
        Exception foreign = new RuntimeException('Jane')
        foreign.stackTrace = [new StackTraceElement('java.util.ArrayList', 'get', 'ArrayList.java', 1)] as StackTraceElement[]
        Assertions.assertEquals('RuntimeException at unknown', AssistantToolExecutor.describeFailure(foreign))

        Exception first = new RuntimeException('first')
        Exception second = new IllegalStateException('second', first)
        first.initCause(second)
        Assertions.assertNotNull(AssistantToolExecutor.describeFailure(first))
    }

    private static Exception thrown(Closure<?> action) {
        try {
            action.call()
        } catch (Exception e) {
            return e
        }
        throw new AssertionError('nothing was thrown' as Object)
    }
}
