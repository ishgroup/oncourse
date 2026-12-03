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

import com.google.inject.Inject
import com.google.inject.Provider
import com.google.inject.Singleton
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.http.HttpFactory
import ish.oncourse.server.license.LicenseService
import org.apache.cayenne.query.ObjectSelect
import org.apache.commons.lang3.StringUtils
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * One-touch unsubscribe from marketing emails.
 *
 * Builds a signed link for a contact and, when the link is opened, sets the contact's
 * email to 'not accepting marketing' (allowEmail = false). Other emails (invoices, class
 * notices and so on) are still delivered.
 *
 * The link is signed with the license security key and doesn't expire. The signature covers
 * the contact's email address, so a link stops working once the contact's email changes.
 */
@Singleton
class UnsubscribeService {

    private static final Logger logger = LogManager.getLogger()

    public static final String PATH = '/unsubscribe'
    public static final String CONTACT_PARAM = 'contactId'
    public static final String KEY_PARAM = 'key'

    // same default as application.yml and the user invitation email
    private static final int DEFAULT_PORT = 8182

    private static final String HMAC_ALGORITHM = 'HmacSHA256'
    private static final String SIGNATURE_PREFIX = 'unsubscribe:'

    private final ICayenneService cayenneService
    private final LicenseService licenseService
    private final Provider<HttpFactory> httpFactoryProvider

    @Inject
    UnsubscribeService(ICayenneService cayenneService, LicenseService licenseService, Provider<HttpFactory> httpFactoryProvider) {
        this.cayenneService = cayenneService
        this.licenseService = licenseService
        this.httpFactoryProvider = httpFactoryProvider
    }

    /**
     * @return signed unsubscribe link for the contact, or null if the contact has no email
     * or the server has no security key configured
     */
    String createLink(Contact contact) {
        String secret = licenseService.security_key
        if (!contact || StringUtils.isBlank(contact.email) || StringUtils.isBlank(contact.uniqueCode) || StringUtils.isBlank(secret)) {
            return null
        }
        String key = sign(contact.uniqueCode, contact.email, secret)
        return "${serverUrl}${PATH}?${CONTACT_PARAM}=${URLEncoder.encode(contact.uniqueCode, StandardCharsets.UTF_8)}&${KEY_PARAM}=${key}".toString()
    }

    /**
     * Checks the link parameters and turns off marketing email for the contact.
     * Opening the same link again is fine: the contact simply stays unsubscribed.
     *
     * @return true if the link was valid and the contact is now unsubscribed
     */
    boolean unsubscribe(String contactCode, String key) {
        String secret = licenseService.security_key
        if (StringUtils.isAnyBlank(contactCode, key, secret)) {
            return false
        }

        def context = cayenneService.newContext
        Contact contact = ObjectSelect.query(Contact)
                .where(Contact.UNIQUE_CODE.eq(contactCode))
                .selectOne(context)

        if (contact == null || StringUtils.isBlank(contact.email) || !isValidKey(contactCode, contact.email, key, secret)) {
            logger.warn("Unsubscribe link rejected for contact code {}", contactCode)
            return false
        }

        if (contact.allowEmail) {
            contact.allowEmail = false
            context.commitChanges()
            logger.info("Contact {} unsubscribed from marketing emails", contact.id)
        }
        return true
    }

    static boolean isValidKey(String contactCode, String email, String key, String secret) {
        byte[] expected = sign(contactCode, email, secret).getBytes(StandardCharsets.UTF_8)
        return MessageDigest.isEqual(expected, key.getBytes(StandardCharsets.UTF_8))
    }

    static String sign(String contactCode, String email, String secret) {
        Mac mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM))
        String data = SIGNATURE_PREFIX + contactCode + ':' + email.trim().toLowerCase(Locale.ROOT)
        byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8))
        return Base64.urlEncoder.withoutPadding().encodeToString(hash)
    }

    /**
     * Public address of this onCourse server: https://<college_key>.cloud.oncourse.cc for hosted colleges,
     * otherwise the server's own address (local development).
     */
    private String getServerUrl() {
        String hostName = licenseService.currentHostName
        if (hostName) {
            return hostName
        }
        HttpFactory httpFactory = httpFactoryProvider.get()
        String ip = httpFactory.ip && httpFactory.ip != '0.0.0.0' ? httpFactory.ip : '127.0.0.1'
        Integer port = httpFactory.port ?: DEFAULT_PORT
        return "https://${ip}:${port}".toString()
    }
}
