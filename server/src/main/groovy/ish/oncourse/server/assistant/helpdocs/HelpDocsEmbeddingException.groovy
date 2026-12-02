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

    /**
     * True if the same call may succeed later: the model was throttled (HTTP 429), failed on its side (HTTP 5xx), or
     * didn't answer in time
     */
    final boolean retryable

    HelpDocsEmbeddingException(String message) {
        this(message, false, null)
    }

    HelpDocsEmbeddingException(String message, Throwable cause) {
        this(message, false, cause)
    }

    HelpDocsEmbeddingException(String message, boolean retryable, Throwable cause) {
        super(message, cause)
        this.retryable = retryable
    }

    /**
     * @return the failure of a call the model answered with this HTTP status
     */
    static HelpDocsEmbeddingException ofStatus(int status) {
        return new HelpDocsEmbeddingException("Bedrock embedding call failed with HTTP ${status}".toString(),
                status == 429 || status >= 500, null)
    }
}
