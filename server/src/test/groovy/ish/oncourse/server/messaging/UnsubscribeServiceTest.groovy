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

import ish.oncourse.server.ICayenneService
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.license.LicenseService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito

class UnsubscribeServiceTest {

    private static final String SECRET = 'test-security-key'
    private static final String CONTACT_CODE = '9TXbH5AZdpy3iitD'
    private static final String EMAIL = 'student@example.com'

    private LicenseService licenseService
    private UnsubscribeService service

    @BeforeEach
    void setup() {
        licenseService = Mockito.mock(LicenseService)
        Mockito.when(licenseService.security_key).thenReturn(SECRET)
        Mockito.when(licenseService.currentHostName).thenReturn('https://college.cloud.oncourse.cc')
        service = new UnsubscribeService(Mockito.mock(ICayenneService), licenseService)
    }

    private static Contact contact(String code, String email) {
        Contact contact = Mockito.mock(Contact)
        Mockito.when(contact.uniqueCode).thenReturn(code)
        Mockito.when(contact.email).thenReturn(email)
        contact
    }

    @Test
    void testCreateLink() {
        String key = UnsubscribeService.sign(CONTACT_CODE, EMAIL, SECRET)
        Assertions.assertEquals("https://college.cloud.oncourse.cc/unsubscribe?contactId=${CONTACT_CODE}&key=${key}".toString(),
                service.createLink(contact(CONTACT_CODE, EMAIL)))
    }

    @Test
    void testNoLinkWithoutPublicAddress() {
        // not hosted by ish: a link to the server's local or internal address would be broken for recipients
        Mockito.when(licenseService.currentHostName).thenReturn(null)
        Assertions.assertNull(service.createLink(contact(CONTACT_CODE, EMAIL)))
    }

    @Test
    void testInvalidLinkIsRejectedWithoutLookup() {
        Assertions.assertFalse(service.isValidLink(null, 'key'))
        Assertions.assertFalse(service.isValidLink(CONTACT_CODE, ''))
    }

    @Test
    void testNoLinkWithoutEmailOrSecurityKey() {
        Assertions.assertNull(service.createLink(null))
        Assertions.assertNull(service.createLink(contact(CONTACT_CODE, null)))
        Assertions.assertNull(service.createLink(contact(CONTACT_CODE, ' ')))
        Mockito.when(licenseService.security_key).thenReturn(null)
        Assertions.assertNull(service.createLink(contact(CONTACT_CODE, EMAIL)))
    }

    @Test
    void testKeyIsUrlSafe() {
        Assertions.assertTrue(UnsubscribeService.sign(CONTACT_CODE, EMAIL, SECRET) ==~ /[A-Za-z0-9_-]+/)
    }

    @Test
    void testValidKey() {
        String key = UnsubscribeService.sign(CONTACT_CODE, EMAIL, SECRET)
        Assertions.assertTrue(UnsubscribeService.isValidKey(CONTACT_CODE, EMAIL, key, SECRET))
        // email case and surrounding spaces don't matter
        Assertions.assertTrue(UnsubscribeService.isValidKey(CONTACT_CODE, ' Student@Example.com ', key, SECRET))
    }

    @Test
    void testInvalidKey() {
        String key = UnsubscribeService.sign(CONTACT_CODE, EMAIL, SECRET)
        Assertions.assertFalse(UnsubscribeService.isValidKey('otherContact', EMAIL, key, SECRET))
        Assertions.assertFalse(UnsubscribeService.isValidKey(CONTACT_CODE, 'changed@example.com', key, SECRET))
        Assertions.assertFalse(UnsubscribeService.isValidKey(CONTACT_CODE, EMAIL, key, 'another-college-key'))
        Assertions.assertFalse(UnsubscribeService.isValidKey(CONTACT_CODE, EMAIL, key.reverse(), SECRET))
    }

    @Test
    void testUnsubscribeRejectsMissingParameters() {
        Assertions.assertFalse(service.unsubscribe(null, 'key'))
        Assertions.assertFalse(service.unsubscribe(CONTACT_CODE, ''))
        Mockito.when(licenseService.security_key).thenReturn(null)
        Assertions.assertFalse(service.unsubscribe(CONTACT_CODE, 'key'))
    }
}
