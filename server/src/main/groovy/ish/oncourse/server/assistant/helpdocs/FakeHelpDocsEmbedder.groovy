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
 * An embedder for tests and the fake model provider, which calls nothing: the vector is the hashed bag of the text's
 * keyword stems, so texts that share words are similar. Never use its indexes with a real model.
 */
@CompileStatic
class FakeHelpDocsEmbedder implements HelpDocsEmbedder {

    static final String MODEL_ID = 'fake-hashed-words'

    int calls = 0

    @Override
    String getModelId() {
        return MODEL_ID
    }

    @Override
    float[] embed(String text, int dimensions) throws HelpDocsEmbeddingException {
        if (dimensions <= 0) {
            throw new HelpDocsEmbeddingException('dimensions must be positive')
        }
        calls++
        float[] vector = new float[dimensions]
        for (String term : HelpDocsText.terms(text)) {
            vector[Math.floorMod(term.hashCode(), dimensions)] += 1f
        }
        return HelpDocsVectors.normalize(vector)
    }
}
