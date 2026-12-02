/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.helpdocs

import groovy.transform.CompileStatic

/**
 * An embedder for tests that returns a fixed vector for every text, or fails, and counts its calls.
 */
@CompileStatic
class StubHelpDocsEmbedder implements HelpDocsEmbedder {

    String modelId = 'test-model'
    float[] vector = [1f, 0f, 0f] as float[]
    boolean fails = false
    // HTTP statuses the next calls fail with, in turn, before it answers again
    List<Integer> failStatuses = []
    int calls = 0
    int lastDimensions = 0

    @Override
    float[] embed(String text, int dimensions) throws HelpDocsEmbeddingException {
        calls++
        lastDimensions = dimensions
        if (!failStatuses.empty) {
            throw HelpDocsEmbeddingException.ofStatus(failStatuses.remove(0))
        }
        if (fails) {
            throw new HelpDocsEmbeddingException('Bedrock embedding call failed: SdkClientException')
        }
        return vector
    }
}
