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
import org.junit.jupiter.api.function.Executable

/**
 * The automation the assistant asks for, checked without the database: the name and description are free text that
 * may name a credential, e.g. "Password reset", but never hold one's value.
 */
@CompileStatic
class ProposeAutomationToolTest {

    private static Map<String, Object> input(String name, String description) {
        return [name       : name,
                description: description,
                trigger    : [type: 'On demand', entity: '', schedule: ''],
                blocks     : [[type: 'query', entity: 'Contact', query: 'email is "x"']]] as Map<String, Object>
    }

    @Test
    void nameAndDescriptionMayNameCredentials() {
        ProposeAutomationTool.Draft draft = ProposeAutomationTool.draft(input('Password reset reminders',
                'Emails a password reset reminder to the contacts without a login, with the API key page link.'))

        Assertions.assertEquals('Password reset reminders', draft.name)
    }

    @Test
    void nameAndDescriptionNeverHoldACredentialsValue() {
        [input('Sync AKIAABCDEFGHIJKLMNOP', ''),
         input('Sync', 'Uses the key sk3a9f0c2b7e4d1a8b6c5d4e3f2a1b0c9d8e7f6 to sign in.'),
         input('Sync', '-----BEGIN PRIVATE KEY-----')].each { Map<String, Object> value ->
            AssistantToolException e = Assertions.assertThrows(AssistantToolException, { ProposeAutomationTool.draft(value) } as Executable)
            Assertions.assertEquals(AutomationBlocks.SECRET_REFUSED, e.message)
        }
    }
}
