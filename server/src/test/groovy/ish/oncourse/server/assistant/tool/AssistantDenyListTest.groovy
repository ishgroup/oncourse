/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.tool

import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import static ish.oncourse.server.assistant.tool.AssistantDenyList.denied

/**
 * The assistant never does these operations, whoever the user is.
 */
@CompileStatic
class AssistantDenyListTest {

    private static final Map<String, String> NO_QUERY = [:]

    @Test
    void deniedPaths() {
        Map<String, String> expected = [
                '/v1/preference'                       : AssistantDenyList.SETTINGS,
                '/v1/preference/tax'                   : AssistantDenyList.SETTINGS,
                '/v1/integration'                      : AssistantDenyList.INTEGRATIONS,
                '/v1/user'                             : AssistantDenyList.USERS,
                '/v1/user/resetPassword/1'             : AssistantDenyList.USERS,
                '/v1/role'                             : AssistantDenyList.ROLES,
                '/v1/token'                            : AssistantDenyList.API_TOKENS,
                '/v1/logs'                             : AssistantDenyList.LOGS,
                '/v1/checkout/submitPayment'           : AssistantDenyList.PAYMENTS,
                '/v1/list/entity/paymentIn/reverse/5'  : AssistantDenyList.PAYMENTS,
                '/v1/list/entity/paymentOut'           : AssistantDenyList.PAYMENTS,
                '/v1/list/entity/courseClass/cancel'   : AssistantDenyList.PAYMENTS,
                '/v1/list/entity/certificate/revoke'   : AssistantDenyList.CERTIFICATES,
                '/v1/list/entity/outcome/7'            : AssistantDenyList.CERTIFICATES,
                '/v1/export/avetmiss8/uploads'         : AssistantDenyList.AVETMISS_EXPORT,
                '/v1/list/entity/contact/usi'          : AssistantDenyList.USI,
                '/v1/list/option/message'              : AssistantDenyList.MESSAGES,
                '/v1/list/plain/bulkDelete'            : AssistantDenyList.DELETIONS,
                '/v1/list/entity/script/execute/pdf'   : AssistantDenyList.SCRIPT_EXECUTION,
        ]
        expected.each { String path, String category ->
            Assertions.assertEquals(category, denied(path, 'GET', NO_QUERY), path)
            Assertions.assertEquals(category, denied(path, 'POST', NO_QUERY), path)
        }
    }

    @Test
    void everyDeleteIsDenied() {
        Assertions.assertEquals(AssistantDenyList.DELETIONS, denied('/v1/list/entity/room/1', 'DELETE', NO_QUERY))
        Assertions.assertEquals(AssistantDenyList.DELETIONS, denied('/v1/list/entity/courseClass/1', 'delete', NO_QUERY))
    }

    @Test
    void deniedEntitiesOfListOperations() {
        Map<String, String> expected = [
                'Preference'   : AssistantDenyList.SETTINGS,
                'SystemUser'   : AssistantDenyList.USERS,
                'aclRole'      : AssistantDenyList.ROLES,
                'ApiToken'     : AssistantDenyList.API_TOKENS,
                'Audit'        : AssistantDenyList.LOGS,
                'PaymentIn'    : AssistantDenyList.PAYMENTS,
                ' paymentOut ' : AssistantDenyList.PAYMENTS,
                'AccountTransaction': AssistantDenyList.PAYMENTS,
                'Account'      : AssistantDenyList.PAYMENTS,
                'Certificate'  : AssistantDenyList.CERTIFICATES,
                'Outcome'      : AssistantDenyList.CERTIFICATES,
                'FundingUpload': AssistantDenyList.AVETMISS_EXPORT,
        ]
        expected.each { String entity, String category ->
            Assertions.assertEquals(category, denied('/v1/list/count', 'GET', [entity: entity]), entity)
            Assertions.assertEquals(category, denied('/v1/list', 'POST', [entity: entity]), entity)
        }
    }

    @Test
    void readingScheduleRecordsIsAllowed() {
        ['CourseClass', 'Course', 'Session', 'Enrolment', 'Contact', 'Room', 'Site', 'Invoice'].each { String entity ->
            Assertions.assertNull(denied('/v1/list/count', 'GET', [entity: entity]), entity)
        }
        Assertions.assertNull(denied('/v1/list/entity/courseClass/5', 'GET', NO_QUERY))
        // a contact, whose USI the assistant never verifies
        Assertions.assertNull(denied('/v1/list/entity/contact/5', 'GET', NO_QUERY))
        // counting the recipients of a message only reads
        Assertions.assertNull(denied('/v1/list/option/message/recipients', 'POST', [entity: 'Contact']))
        Assertions.assertEquals(AssistantDenyList.MESSAGES, denied('/v1/list/option/message', 'POST', [entity: 'Contact']))
        Assertions.assertEquals(AssistantDenyList.MESSAGES, denied('/v1/list/option/message/', 'POST', [entity: 'Contact']))
        Assertions.assertEquals(AssistantDenyList.MESSAGES, denied('/v1/list/option/message///', 'POST', [entity: 'Contact']))
        Assertions.assertNull(denied('/v1/list/option/message/recipients/', 'POST', [entity: 'Contact']))
        // trailing slashes don't get around the other denied paths either
        Assertions.assertEquals(AssistantDenyList.SETTINGS, denied('/v1/preference//', 'POST', NO_QUERY))
        Assertions.assertEquals(AssistantDenyList.PAYMENTS, denied('/v1/list/entity/paymentOut/', 'POST', NO_QUERY))
        // a path that only starts like a denied one
        Assertions.assertNull(denied('/v1/userguide', 'GET', NO_QUERY))
        Assertions.assertNull(denied('/v1/list/count', 'GET', NO_QUERY))
    }

    /**
     * Links open no deny-listed area, except the new-record screens the user completes and saves themselves.
     */
    @Test
    void linksOpenOnlyTheLinkableScreensOfDenyListedAreas() {
        Assertions.assertNull(AssistantDenyList.deniedLink('/v1/list/entity/paymentOut', 'POST'))
        Assertions.assertNull(AssistantDenyList.deniedLink('/v1/checkout/submitPayment', 'POST'))
        Assertions.assertNull(AssistantDenyList.deniedLink('/v1/list/entity/priorLearning', 'POST'))

        // the records of those areas, and their other operations, stay denied
        Assertions.assertEquals(AssistantDenyList.PAYMENTS, AssistantDenyList.deniedLink('/v1/list/entity/paymentOut/5', 'GET'))
        Assertions.assertEquals(AssistantDenyList.PAYMENTS, AssistantDenyList.deniedLink('/v1/list/entity/paymentOut', 'PUT'))
        Assertions.assertEquals(AssistantDenyList.PAYMENTS, AssistantDenyList.deniedLink('/v1/checkout/submitCCPayment', 'POST'))
        Assertions.assertEquals(AssistantDenyList.CERTIFICATES, AssistantDenyList.deniedLink('/v1/list/entity/priorLearning/3', 'GET'))
        Assertions.assertEquals(AssistantDenyList.CERTIFICATES, AssistantDenyList.deniedLink('/v1/list/entity/certificate', 'POST'))
        Assertions.assertEquals(AssistantDenyList.DELETIONS, AssistantDenyList.deniedLink('/v1/list/entity/invoice/3', 'DELETE'))

        // the exception is only for links: the operations themselves stay denied
        Assertions.assertEquals(AssistantDenyList.PAYMENTS, denied('/v1/list/entity/paymentOut', 'POST', NO_QUERY))
        Assertions.assertEquals(AssistantDenyList.CERTIFICATES, denied('/v1/list/entity/priorLearning', 'POST', NO_QUERY))

        Assertions.assertNull(AssistantDenyList.deniedLink('/v1/list/entity/invoice/0', 'GET'))
        Assertions.assertNull(AssistantDenyList.deniedLink('/v1/list/entity/courseClass', 'POST'))
    }
}
