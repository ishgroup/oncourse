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
 * Turns text into an embedding vector, for the semantic half of the help-docs search. The index of a release is built
 * with one model, and a query is embedded with the same model and dimensions, or the search ranks by keywords only.
 * The text of a query may hold personal data the user typed, so a real embedder must process it in Australia.
 */
@CompileStatic
interface HelpDocsEmbedder {

    /**
     * @return id of the embedding model, e.g. amazon.titan-embed-text-v2:0, or null if there is none
     */
    String getModelId()

    /**
     * @param dimensions length of the vector, one the model supports
     * @return the embedding of the text, normalized to length 1
     * @throws HelpDocsEmbeddingException if the model can't embed it, e.g. it isn't configured or is unreachable
     */
    float[] embed(String text, int dimensions) throws HelpDocsEmbeddingException
}
