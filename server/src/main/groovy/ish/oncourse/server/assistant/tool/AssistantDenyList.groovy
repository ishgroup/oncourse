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
 * users, roles, API tokens, logs, payments and refunds, certificates and outcomes, AVETMISS export, USI verification,
 * sending messages, deletions and script execution. Users whose role allows them can still do these themselves in onCourse. Links of the assistant
 * never open these areas either, except the new-record screens of {@link #LINKABLE_SCREENS}.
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
    static final String USI = 'USI verification'
    static final String MESSAGES = 'sending messages'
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
            '/list/entity/contact/usi'      : USI,
            '/list/plain/bulkDelete'        : DELETIONS,
            '/list/entity/script/execute'   : SCRIPT_EXECUTION,
    ] as Map<String, String>

    /**
     * API paths under /v1 denied by themselves, without the paths below them.
     */
    static final Map<String, String> EXACT_PATHS = [
            // sending from the send message window: the assistant only drafts messages for the user to copy. Counting
            // the recipients below it only reads; deleting a message is a deletion
            '/list/option/message': MESSAGES,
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
            // look_up_student still reads the status of a student's outcomes, read-only, when the user's role can view
            // outcomes: see StudentLookupTool
            'certificate'            : CERTIFICATES,
            'certificateoutcome'     : CERTIFICATES,
            'outcome'                : CERTIFICATES,
            'priorlearning'          : CERTIFICATES,
            'fundingupload'          : AVETMISS_EXPORT,
    ] as Map<String, String>

    static final String ENTITY_PARAM = 'entity'
    static final String API_VERSION = '/v1'

    /**
     * New-record screens in deny-listed areas that a link of the assistant (a tool of kind LINK) may still open
     * prefilled, by the REST API operation that creates the record. Opening a screen changes no data: the user reviews
     * it, completes it and saves it themselves, checked by their own permissions, and the user's role must allow
     * creating the record for the link to be offered at all. The assistant still never does these operations itself:
     * tools that change records stay refused, and records in these areas are never linked to.
     * <ul>
     *     <li>Payment out: the refund screen for a credit note, which the SST-268 mock asks for;</li>
     *     <li>checkout, which takes payments;</li>
     *     <li>prior learning, in the certificates and outcomes area.</li>
     * </ul>
     */
    static final Set<String> LINKABLE_SCREENS = [
            'POST /list/entity/paymentOut',
            'POST /checkout/submitPayment',
            'POST /list/entity/priorLearning',
    ].asImmutable() as Set<String>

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
        // with or without a trailing slash
        String exact = relative.endsWith('/') ? relative.substring(0, relative.length() - 1) : relative
        for (Map.Entry<String, String> denied : EXACT_PATHS.entrySet()) {
            if (exact.equalsIgnoreCase(denied.key)) {
                return denied.value
            }
        }
        for (Map.Entry<String, String> denied : PATHS.entrySet()) {
            if (relative.equalsIgnoreCase(denied.key) || relative.toLowerCase().startsWith(denied.key.toLowerCase() + '/')) {
                return denied.value
            }
        }
        String entity = query?.get(ENTITY_PARAM)
        return entity ? ENTITIES.get(entity.trim().toLowerCase()) : null
    }

    /**
     * The deny-list for a tool's own API operation: {@link #denied(String, String, Map)}, except that
     * {@link SearchAuditLogTool}, a read-only tool, may read the audit log (logs) through the operation of the Audit
     * log screen, checked by the user's permission of viewing the audit log. It withholds everything but when, who and
     * what of the entries about other deny-listed areas. Other tools reading the audit log, e.g. count_records, and
     * links to it stay refused.
     *
     * @param query query parameters the permission of the operation depends on
     * @return what the denied operation is, or null if the tool may do it
     */
    static String denied(AssistantTool tool, Map<String, String> query) {
        String denied = denied(tool.apiPath, tool.httpMethod, query)
        if (denied == LOGS && tool instanceof SearchAuditLogTool && tool.kind == AssistantToolKind.READ
                && AUDIT_LOG_OPERATION == operation(tool.httpMethod, tool.apiPath, query)) {
            return null
        }
        return denied
    }

    /**
     * The one deny-listed operation {@link SearchAuditLogTool} may do: the list of the Audit log screen
     */
    static final String AUDIT_LOG_OPERATION = 'GET /v1/list?entity=audit'

    private static String operation(String method, String path, Map<String, String> query) {
        return "${method?.toUpperCase()} ${path}?${ENTITY_PARAM}=${query?.get(ENTITY_PARAM)?.trim()?.toLowerCase()}".toString()
    }

    /**
     * Whether a link of the assistant may open the screen or record of an API operation: the deny-list applies, except
     * for the screens in {@link #LINKABLE_SCREENS}.
     *
     * @param path API path, e.g. /v1/list/entity/paymentOut
     * @return what the denied operation is, or null if a link may open it
     */
    static String deniedLink(String path, String method) {
        String relative = path.startsWith(API_VERSION + '/') ? path.substring(API_VERSION.length()) : path
        String operation = "${method?.toUpperCase()} ${relative}".toString()
        if (LINKABLE_SCREENS.any { String it -> it.equalsIgnoreCase(operation) }) {
            return null
        }
        return denied(path, method, [:])
    }
}
