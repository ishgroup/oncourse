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
import groovy.transform.EqualsAndHashCode

/**
 * A REST API operation whose permission a link of the onCourse Assistant needs, e.g. POST /v1/list/entity/paymentOut
 * for the new payment out screen.
 */
@CompileStatic
@EqualsAndHashCode
final class LinkOperation {

    /**
     * Path under /v1, without /a, e.g. /v1/list/entity/invoice/0
     */
    final String path

    final String method

    LinkOperation(String path, String method) {
        this.path = path
        this.method = method
    }

    @Override
    String toString() {
        return "${method} ${path}"
    }
}
