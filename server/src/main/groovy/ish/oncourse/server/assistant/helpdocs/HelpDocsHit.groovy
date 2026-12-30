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
 * A passage the help-docs search found, with its scores.
 */
@CompileStatic
class HelpDocsHit {

    final HelpDocsChunk chunk

    /**
     * Combined score from 0 to 1
     */
    final double score

    /**
     * BM25 score relative to the best one of the query, from 0 to 1
     */
    final double keywordScore

    /**
     * Cosine similarity of the embeddings, from -1 to 1, or 0 when the search ranks by keywords only
     */
    final double similarity

    HelpDocsHit(HelpDocsChunk chunk, double score, double keywordScore, double similarity) {
        this.chunk = chunk
        this.score = score
        this.keywordScore = keywordScore
        this.similarity = similarity
    }
}
