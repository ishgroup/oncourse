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
 * A passage of a help-docs page: the text under one heading, or a part of it when it is long.
 */
@CompileStatic
class HelpDocsChunk {

    /**
     * Title of the page, e.g. Cancelling a Class
     */
    final String title

    /**
     * Heading of the passage within the page, or null for the text before the first heading
     */
    final String section

    /**
     * Public URL of the page, with the anchor of the heading when there is one
     */
    final String url

    final String text

    /**
     * Embedding of {@link #embeddingText}, or null if the index has none
     */
    final float[] embedding

    HelpDocsChunk(String title, String section, String url, String text, float[] embedding) {
        this.title = title
        this.section = section
        this.url = url
        this.text = text
        this.embedding = embedding
    }

    HelpDocsChunk withEmbedding(float[] embedding) {
        return new HelpDocsChunk(title, section, url, text, embedding)
    }

    /**
     * @return what is embedded and searched: the title and heading give the passage its context
     */
    String getEmbeddingText() {
        return section ? "${title} - ${section}\n\n${text}".toString() : "${title}\n\n${text}".toString()
    }
}
