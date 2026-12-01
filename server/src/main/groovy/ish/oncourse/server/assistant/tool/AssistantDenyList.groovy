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

import javax.ws.rs.HttpMethod

/**
 * REST API operations the onCourse Assistant never does, for any user, admins included: settings, integrations,
 * users, roles, API tokens, logs, payments and refunds, certificates and outcomes, AVETMISS export, deletions
 * and script execution. Users whose role allows them can still do these themselves in onCourse.
 */
@CompileStatic
class AssistantDenyList {

    static final String SETTINGS = 'settings'
    static final String INTEGRATIONS = 'integrations'
    static final String USERS = 'users'
    static final String ROLES = 'roles'
    static final String API_TOKENS = 'API tokens'
    static final String LOGS = 'logs'
    static final String PAYMENTS = 'payments and refunds'
    static final String CERTIFICATES = 'certificates and outcomes'
    static final String AVETMISS_EXPORT = 'AVETMISS export'
    static final String DELETIONS = 'deletions'
    static final String SCRIPT_EXECUTION = 'script execution'

    /**
     * API paths under /v1, with everything below them.
     */
    static final Map<String, String> PATHS = [
            '/preference'                   : SETTINGS,
            '/integration'                  : INTEGRATIONS,
            '/user'                         : USERS,
            '/role'                         : ROLES,
            '/token'                        : API_TOKENS,
            '/logs'                         : LOGS,
            '/list/entity/audit'            : LOGS,
            '/checkout'                     : PAYMENTS,
            '/list/entity/paymentIn'        : PAYMENTS,
            '/list/entity/paymentOut'       : PAYMENTS,
            '/list/entity/banking'          : PAYMENTS,
            // cancelling refunds or credits the students
            '/list/entity/courseClass/cancel': PAYMENTS,
            '/list/entity/enrolment/cancel' : PAYMENTS,
            '/list/entity/certificate'      : CERTIFICATES,
            '/list/entity/outcome'          : CERTIFICATES,
            '/list/entity/priorLearning'    : CERTIFICATES,
            '/export/avetmiss8'             : AVETMISS_EXPORT,
            '/list/plain/bulkDelete'        : DELETIONS,
            '/list/entity/script/execute'   : SCRIPT_EXECUTION,
    ] as Map<String, String>

    /**
     * Entities of the generic list operations (/list, /list/count, /list/plain...), by lower case name.
     */
    static final Map<String, String> ENTITIES = [
            'preference'             : SETTINGS,
            'integrationconfiguration': INTEGRATIONS,
            'integrationproperty'    : INTEGRATIONS,
            'systemuser'             : USERS,
            'aclrole'                : ROLES,
            'aclaccesskey'           : ROLES,
            'apitoken'               : API_TOKENS,
            'audit'                  : LOGS,
            'paymentin'              : PAYMENTS,
            'paymentinline'          : PAYMENTS,
            'paymentout'             : PAYMENTS,
            'paymentoutline'         : PAYMENTS,
            'voucherpaymentin'       : PAYMENTS,
            'banking'                : PAYMENTS,
            // the ledger of payments, refunds and invoices
            'accounttransaction'     : PAYMENTS,
            'account'                : PAYMENTS,
            'certificate'            : CERTIFICATES,
            'certificateoutcome'     : CERTIFICATES,
            'outcome'                : CERTIFICATES,
            'priorlearning'          : CERTIFICATES,
            'fundingupload'          : AVETMISS_EXPORT,
    ] as Map<String, String>

    static final String ENTITY_PARAM = 'entity'
    static final String API_VERSION = '/v1'

    /**
     * @param path API path, e.g. /v1/list/count
     * @param method HTTP method
     * @param query query parameters the permission of the operation depends on
     * @return what the denied operation is, e.g. "payments and refunds", or null if the assistant may do it
     */
    static String denied(String path, String method, Map<String, String> query) {
        if (HttpMethod.DELETE.equalsIgnoreCase(method)) {
            return DELETIONS
        }
        String relative = path.startsWith(API_VERSION + '/') ? path.substring(API_VERSION.length()) : path
        for (Map.Entry<String, String> denied : PATHS.entrySet()) {
            if (relative.equalsIgnoreCase(denied.key) || relative.toLowerCase().startsWith(denied.key.toLowerCase() + '/')) {
                return denied.value
            }
        }
        String entity = query?.get(ENTITY_PARAM)
        return entity ? ENTITIES.get(entity.trim().toLowerCase()) : null
    }
}
