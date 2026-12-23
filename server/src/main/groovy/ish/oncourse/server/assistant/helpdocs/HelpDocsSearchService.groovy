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

import com.google.inject.Inject
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.oncourse.common.ResourcesUtil
import ish.oncourse.server.assistant.AssistantConfig
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.TimeUnit

/**
 * Searches the help docs of the onCourse release the server runs. The index of the release is loaded on the first
 * search and kept in memory. It is looked up, for release 124.2.2, as help-docs-124.2.2, then help-docs-124.2, then
 * help-docs-124 (.json.gz or .json), first in the configured directory (assistant.helpDocsIndexDir), then among the
 * server's resources under {@link #RESOURCE_DIR}, where the release build puts it. Without one the search says
 * there are no docs for the release, and looks again after {@link #MISSING_RECHECK_MINUTES}, so an index added to
 * the directory is found without a restart.
 */
@Singleton
@CompileStatic
class HelpDocsSearchService {

    private static final Logger logger = LogManager.logger

    static final String RESOURCE_DIR = 'ish/oncourse/server/assistant/helpdocs/'
    static final String FILE_PREFIX = 'help-docs-'
    static final long MISSING_RECHECK_MINUTES = 10

    private final String release
    private final String indexDir
    private final HelpDocsEmbedder embedder
    private final Object lock = new Object()
    private volatile Loaded loaded

    @Inject
    HelpDocsSearchService(AssistantConfig config, HelpDocsEmbedder embedder) {
        this(config.helpDocsRelease ?: ResourcesUtil.releaseVersionString, config.helpDocsIndexDir, embedder)
    }

    /**
     * @param release the release to search the docs of, e.g. 124.2.2
     * @param indexDir directory to look for the index in before the server's resources, or null
     */
    HelpDocsSearchService(String release, String indexDir, HelpDocsEmbedder embedder) {
        this.release = release?.trim()
        this.indexDir = indexDir?.trim() ?: null
        this.embedder = embedder
    }

    String getRelease() {
        return release
    }

    /**
     * @param limit most passages to return
     * @return the best passages for the query, or a result without docs if no index covers the release
     */
    HelpDocsSearchResult search(String query, int limit) {
        HelpDocsIndex index = index()
        if (index == null) {
            return HelpDocsSearchResult.noDocs(release)
        }
        float[] queryEmbedding = null
        if (index.hasEmbeddingsOf(embedder.modelId)) {
            try {
                queryEmbedding = embedder.embed(query, index.dimensions)
            } catch (HelpDocsEmbeddingException e) {
                // the keywords still find passages; the query isn't logged, it may hold personal data
                logger.warn('onCourse Assistant help-docs search ranks by keywords only: {}', e.message)
                logger.debug('onCourse Assistant help-docs query embedding failed', e)
            } catch (RuntimeException e) {
                // an embedder's bug must not cost the user the search either
                logger.warn('onCourse Assistant help-docs search ranks by keywords only: {}', e.class.simpleName)
                logger.debug('onCourse Assistant help-docs query embedding failed', e)
            }
        }
        List<HelpDocsHit> hits = index.search(query, queryEmbedding, limit)
        return new HelpDocsSearchResult(release, index.release, queryEmbedding != null, hits)
    }

    /**
     * @return the index of the release, loaded once and kept, or null if there is none
     */
    HelpDocsIndex index() {
        Loaded current = loaded
        if (current != null && (current.index != null || !current.stale)) {
            return current.index
        }
        synchronized (lock) {
            current = loaded
            if (current == null || (current.index == null && current.stale)) {
                current = new Loaded(load(), System.nanoTime())
                loaded = current
            }
            return current.index
        }
    }

    /**
     * @return names of the releases whose index covers this one, most specific first: 124.2.2, 124.2, 124
     */
    static List<String> candidateReleases(String release) {
        if (!release || !(release ==~ /[0-9A-Za-z][0-9A-Za-z._-]{0,63}/)) {
            return []
        }
        List<String> candidates = [release]
        String name = release
        while (name.contains('.')) {
            name = name.substring(0, name.lastIndexOf('.'))
            candidates.add(name)
        }
        return candidates
    }

    static String fileName(String release) {
        return "${FILE_PREFIX}${release}.json.gz".toString()
    }

    private HelpDocsIndex load() {
        for (String candidate : candidateReleases(release)) {
            for (String name : [fileName(candidate), "${FILE_PREFIX}${candidate}.json".toString()]) {
                HelpDocsIndex index = indexDir ? fromDirectory(Paths.get(indexDir).resolve(name)) : null
                if (index == null) {
                    index = fromResource(RESOURCE_DIR + name)
                }
                if (index != null) {
                    logger.info('onCourse Assistant help docs of release {}: {} passages of index {}, embeddings {}',
                            release, index.chunks.size(), index.release, index.embeddingModel ?: 'none')
                    return index
                }
            }
        }
        logger.warn('onCourse Assistant has no help-docs index for release {}', release)
        return null
    }

    private static HelpDocsIndex fromDirectory(Path file) {
        if (!Files.isRegularFile(file)) {
            return null
        }
        try {
            return Files.newInputStream(file).withCloseable { InputStream input -> HelpDocsIndex.read(input) }
        } catch (Exception e) {
            logger.error('onCourse Assistant cannot read help-docs index {}', file, e)
            return null
        }
    }

    private static HelpDocsIndex fromResource(String resource) {
        InputStream input = HelpDocsSearchService.classLoader.getResourceAsStream(resource)
        if (input == null) {
            return null
        }
        try {
            return input.withCloseable { InputStream it -> HelpDocsIndex.read(it) }
        } catch (Exception e) {
            logger.error('onCourse Assistant cannot read help-docs index {}', resource, e)
            return null
        }
    }

    private static class Loaded {
        final HelpDocsIndex index
        final long loadedAt

        Loaded(HelpDocsIndex index, long loadedAt) {
            this.index = index
            this.loadedAt = loadedAt
        }

        boolean isStale() {
            return System.nanoTime() - loadedAt > TimeUnit.MINUTES.toNanos(MISSING_RECHECK_MINUTES)
        }
    }
}
