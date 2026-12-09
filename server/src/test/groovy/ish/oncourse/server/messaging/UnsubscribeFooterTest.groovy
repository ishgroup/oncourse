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

package ish.oncourse.server.messaging

import groovy.text.SimpleTemplateEngine
import ish.oncourse.server.scripting.api.TemplateService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * Renders the default email footer (ish.email.footer.html) to check when the Unsubscribe button is shown.
 */
class UnsubscribeFooterTest {

    private static final String LINK = 'https://college.cloud.oncourse.cc/unsubscribe?contactId=ABC&key=XYZ'

    private static String renderFooter(Map<String, Object> bindings) {
        String footer = UnsubscribeFooterTest.getResource('/messages/ish.email.footer.html').text
        return new SimpleTemplateEngine().createTemplate(footer).make([(TemplateService.BINDINGS): bindings]).toString()
    }

    private static Object contact() {
        Expando contact = new Expando()
        contact.getUnsubscribeLink = { LINK }
        return contact
    }

    @Test
    void testButtonShownForContact() {
        String html = renderFooter([(TemplateService.TO): contact()])
        Assertions.assertTrue(html.contains("href=\"${LINK}\"".toString()))
        Assertions.assertTrue(html.contains('>Unsubscribe from marketing emails</a>'))
    }

    @Test
    void testNoButtonWithoutContact() {
        Assertions.assertFalse(renderFooter([:]).contains('Unsubscribe'))
    }

    @Test
    void testNoButtonWhenEmailAlsoGoesToOthers() {
        String html = renderFooter([(TemplateService.TO): contact(), (TemplateService.HIDE_UNSUBSCRIBE_LINK): true])
        Assertions.assertFalse(html.contains(LINK))
        Assertions.assertFalse(html.contains('Unsubscribe'))
    }

    @Test
    void testButtonShownWhenHideFlagIsFalse() {
        String html = renderFooter([(TemplateService.TO): contact(), (TemplateService.HIDE_UNSUBSCRIBE_LINK): false])
        Assertions.assertTrue(html.contains(LINK))
    }
}
