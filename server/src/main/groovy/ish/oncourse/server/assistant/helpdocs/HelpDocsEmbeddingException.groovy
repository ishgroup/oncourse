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

package ish.oncourse.server.assistant.helpdocs

import groovy.transform.CompileStatic

/**
 * The embedding model couldn't embed a text. The message never quotes the text.
 */
@CompileStatic
class HelpDocsEmbeddingException extends Exception {

    HelpDocsEmbeddingException(String message) {
        super(message)
    }

    HelpDocsEmbeddingException(String message, Throwable cause) {
        super(message, cause)
    }
}
