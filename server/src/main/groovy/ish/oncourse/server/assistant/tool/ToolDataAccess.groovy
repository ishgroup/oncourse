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

/**
 * What data one call of a tool reads, beyond its API operation: e.g. the records an AQL search goes through.
 * The executor refuses a call that reads deny-listed data or data it can't check, and one that reads student data
 * while the college doesn't allow the assistant to.
 */
@CompileStatic
class ToolDataAccess {

    static final ToolDataAccess NONE = new ToolDataAccess(null, null, null, new TreeSet<String>())

    /**
     * Deny-list category of data the call reads, e.g. "payments and refunds", or null
     */
    final String denied

    /**
     * The deny-listed entity the call reads, e.g. PaymentIn, or null
     */
    final String deniedEntity

    /**
     * Why the call reads data the tool can't check, for the model, or null. It must not quote the input's values
     */
    final String unsupported

    /**
     * Entities with personal data of students or other contacts the call reads, empty if none
     */
    final SortedSet<String> studentDataEntities

    /**
     * Every entity the call reads, the searched one and those its paths go through; empty when it isn't known
     */
    final SortedSet<String> entities

    ToolDataAccess(String denied, String deniedEntity, String unsupported, SortedSet<String> studentDataEntities) {
        this(denied, deniedEntity, unsupported, studentDataEntities, new TreeSet<String>())
    }

    ToolDataAccess(String denied, String deniedEntity, String unsupported, SortedSet<String> studentDataEntities,
                   SortedSet<String> entities) {
        this.denied = denied
        this.deniedEntity = deniedEntity
        this.unsupported = unsupported
        this.studentDataEntities = Collections.unmodifiableSortedSet(new TreeSet<String>(studentDataEntities))
        this.entities = Collections.unmodifiableSortedSet(new TreeSet<String>(entities))
    }

    boolean isStudentData() {
        return !studentDataEntities.isEmpty()
    }
}
