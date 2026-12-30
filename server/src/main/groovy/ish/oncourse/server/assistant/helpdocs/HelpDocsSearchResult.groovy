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
 * What a help-docs search found for the release the server runs.
 */
@CompileStatic
class HelpDocsSearchResult {

    /**
     * Release the server runs, e.g. 124.2.2
     */
    final String release

    /**
     * Release of the index searched, e.g. 124.2 for any 124.2.x, or null if no index covers the release
     */
    final String indexRelease

    /**
     * True if the search compared embeddings as well as keywords
     */
    final boolean semantic

    final List<HelpDocsHit> hits

    HelpDocsSearchResult(String release, String indexRelease, boolean semantic, List<HelpDocsHit> hits) {
        this.release = release
        this.indexRelease = indexRelease
        this.semantic = semantic
        this.hits = Collections.unmodifiableList(new ArrayList<HelpDocsHit>(hits))
    }

    /**
     * @return false if no help docs are indexed for the release
     */
    boolean isDocsAvailable() {
        return indexRelease != null
    }

    static HelpDocsSearchResult noDocs(String release) {
        return new HelpDocsSearchResult(release, null, false, [])
    }
}
