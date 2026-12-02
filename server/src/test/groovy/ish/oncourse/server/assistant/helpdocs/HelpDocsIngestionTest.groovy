/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.helpdocs

import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions

/**
 * Builds indexes from the fixture pages, read from disk or through a stub fetcher: nothing is downloaded and the
 * embeddings are fake.
 */
@CompileStatic
class HelpDocsIngestionTest {

    static final String RESOURCES = '/ish/oncourse/server/assistant/helpdocs/'
    static final String BASE = 'https://docs.example.test/docs/'

    @TempDir
    public Path temp

    static Path resource(String name) {
        return Paths.get(HelpDocsIngestionTest.getResource(RESOURCES + name).toURI())
    }

    static String text(String name) {
        return new String(Files.readAllBytes(resource(name)), StandardCharsets.UTF_8)
    }

    static PrintStream quiet() {
        return new PrintStream(new ByteArrayOutputStream(), true, 'UTF-8')
    }

    /**
     * Serves the fixture llms.txt and pages by URL, and records what was fetched.
     */
    static class StubFetcher implements HelpDocsIngestion.Fetcher {
        final List<String> fetched = []

        @Override
        String fetch(String url) throws IOException {
            fetched.add(url)
            if (url == BASE.replace('docs/', 'llms.txt')) {
                return text('llms.txt')
            }
            if (url.startsWith(BASE) && url.endsWith('.md')) {
                return text("pages/${url.substring(BASE.length())}".toString())
            }
            throw new IOException("HTTP 404 for ${url}".toString())
        }
    }

    @Test
    void indexLinksAreTheMarkdownPagesOnce() {
        Map<String, String> links = HelpDocsIngestion.links(text('llms.txt'))

        Assertions.assertEquals([(BASE + 'cancelling-a-class.md'): 'Cancelling a Class',
                                 (BASE + 'enrolling-students.md'): 'Enrolling Students'], links)
    }

    @Test
    void directoryOfPagesIsIndexedWithEmbeddings() {
        FakeHelpDocsEmbedder embedder = new FakeHelpDocsEmbedder()
        HelpDocsIngestion ingestion = new HelpDocsIngestion(new StubFetcher(), embedder, 64, quiet())

        HelpDocsIndex index = ingestion.build('124.2', resource('pages').toString(), BASE)

        Assertions.assertEquals('124.2', index.release)
        Assertions.assertEquals(FakeHelpDocsEmbedder.MODEL_ID, index.embeddingModel)
        Assertions.assertEquals(64, index.dimensions)
        // 2 + 3 + 2 passages; the "Page not found" page has none
        Assertions.assertEquals(7, index.chunks.size())
        Assertions.assertEquals(7, embedder.calls)
        Assertions.assertEquals(['Cancelling a Class', 'Enrolling Students', 'User Roles'], index.chunks*.title.unique())
        Assertions.assertEquals(BASE + 'cancelling-a-class', index.chunks[0].url)
        Assertions.assertEquals(BASE + 'user-roles#creating-and-editing-user-roles', index.chunks[6].url)
        index.chunks.each { HelpDocsChunk it -> Assertions.assertEquals(64, it.embedding.length) }
        Assertions.assertTrue(index.hasEmbeddingsOf(FakeHelpDocsEmbedder.MODEL_ID))
    }

    @Test
    void docsIndexUrlIsFollowedToItsPages() {
        StubFetcher fetcher = new StubFetcher()
        HelpDocsIngestion ingestion = new HelpDocsIngestion(fetcher, null, 512, quiet())

        HelpDocsIndex index = ingestion.build('124.2', 'https://docs.example.test/llms.txt', 'https://unused.example.test/')

        Assertions.assertEquals(['https://docs.example.test/llms.txt', BASE + 'cancelling-a-class.md', BASE + 'enrolling-students.md'],
                fetcher.fetched)
        Assertions.assertEquals(5, index.chunks.size())
        // the page URL is the link without .md
        Assertions.assertEquals(BASE + 'enrolling-students#enrolling-from-the-checkout', index.chunks[3].url)
        // without an embedder the index is searched by keywords only
        Assertions.assertNull(index.embeddingModel)
        Assertions.assertEquals(0, index.dimensions)
        Assertions.assertNull(index.chunks[0].embedding)
        Assertions.assertEquals('Cancelling a Class', index.search('cancel class', null, 1)[0].chunk.title)
    }

    @Test
    void pageThatCanNotBeFetchedFailsTheIngestion() {
        HelpDocsIngestion ingestion = new HelpDocsIngestion(new StubFetcher(), null, 512, quiet())

        Assertions.assertThrows(IOException, { ingestion.build('124.2', BASE + 'unknown', BASE) })
    }

    @Test
    void releaseMustBeAName() {
        HelpDocsIngestion ingestion = new HelpDocsIngestion(new StubFetcher(), null, 512, quiet())

        Assertions.assertThrows(IllegalArgumentException, { ingestion.build('../124', resource('pages').toString(), BASE) })
    }

    @Test
    void indexIsWrittenForItsRelease() {
        HelpDocsIngestion ingestion = new HelpDocsIngestion(new StubFetcher(), new FakeHelpDocsEmbedder(), 32, quiet())
        HelpDocsIndex index = ingestion.build('124.2', resource('pages').toString(), BASE)

        Path file = HelpDocsIngestion.write(index, temp.resolve('out'))

        Assertions.assertEquals(temp.resolve('out').resolve('help-docs-124.2.json.gz'), file)
        // the temporary file is gone
        Assertions.assertEquals(1L, Files.list(temp.resolve('out')).withCloseable { it.count() })
        HelpDocsIndex read = Files.newInputStream(file).withCloseable { InputStream it -> HelpDocsIndex.read(it) }
        Assertions.assertEquals(7, read.chunks.size())
        Assertions.assertEquals(32, read.chunks[0].embedding.length)
    }

    /**
     * Records the pauses between attempts instead of waiting.
     */
    static class NoWaitIngestion extends HelpDocsIngestion {
        final List<Long> pauses = []

        NoWaitIngestion(HelpDocsEmbedder embedder) {
            super(new StubFetcher(), embedder, 3, HelpDocsIngestionTest.quiet())
        }

        @Override
        protected void pause(long millis) {
            pauses.add(millis)
        }
    }

    @Test
    void throttledEmbeddingIsTriedAgainWithBackoff() {
        StubHelpDocsEmbedder embedder = new StubHelpDocsEmbedder(failStatuses: [429, 503, 500])
        NoWaitIngestion ingestion = new NoWaitIngestion(embedder)

        HelpDocsIndex index = ingestion.build('124.2', resource('pages').toString(), BASE)

        Assertions.assertEquals(7, index.chunks.size())
        Assertions.assertEquals(7 + 3, embedder.calls)
        Assertions.assertEquals([1000L, 2000L, 4000L], ingestion.pauses)
        index.chunks.each { HelpDocsChunk it -> Assertions.assertNotNull(it.embedding) }
    }

    @Test
    void embeddingFailsAfterFiveAttempts() {
        StubHelpDocsEmbedder embedder = new StubHelpDocsEmbedder(failStatuses: [503] * 5)
        NoWaitIngestion ingestion = new NoWaitIngestion(embedder)

        HelpDocsEmbeddingException e = Assertions.assertThrows(HelpDocsEmbeddingException, {
            ingestion.build('124.2', resource('pages').toString(), BASE)
        })

        Assertions.assertTrue(e.retryable)
        Assertions.assertEquals(HelpDocsIngestion.MAX_EMBED_ATTEMPTS, embedder.calls)
        Assertions.assertEquals([1000L, 2000L, 4000L, 8000L], ingestion.pauses)
    }

    @Test
    void embeddingIsNotTriedAgainAfterAClientError() {
        StubHelpDocsEmbedder embedder = new StubHelpDocsEmbedder(failStatuses: [403])
        NoWaitIngestion ingestion = new NoWaitIngestion(embedder)

        HelpDocsEmbeddingException e = Assertions.assertThrows(HelpDocsEmbeddingException, {
            ingestion.build('124.2', resource('pages').toString(), BASE)
        })

        Assertions.assertFalse(e.retryable)
        Assertions.assertEquals('Bedrock embedding call failed with HTTP 403', e.message)
        Assertions.assertEquals(1, embedder.calls)
        Assertions.assertEquals([], ingestion.pauses)
    }

    @Test
    void interruptedPauseStopsTheIngestion() {
        HelpDocsIngestion ingestion = new HelpDocsIngestion(new StubFetcher(), null, 0, quiet())

        Thread.currentThread().interrupt()
        HelpDocsEmbeddingException e = Assertions.assertThrows(HelpDocsEmbeddingException, { ingestion.pause(60000) })

        // the interrupt is kept for the caller; Thread.interrupted() also clears it for the next tests
        Assertions.assertTrue(Thread.interrupted())
        Assertions.assertFalse(e.retryable)
        Assertions.assertTrue(e.cause instanceof InterruptedException)
    }

    @Test
    void writtenIndexIsReadableByOtherUsers() {
        HelpDocsIngestion ingestion = new HelpDocsIngestion(new StubFetcher(), null, 0, quiet())
        Path file = HelpDocsIngestion.write(ingestion.build('124.2', resource('pages').toString(), BASE), temp)

        Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(file)

        Assertions.assertEquals(PosixFilePermissions.fromString('rw-r--r--'), permissions)
    }

    @Test
    void commandLineWritesAnIndexWithoutEmbeddings() {
        ByteArrayOutputStream out = new ByteArrayOutputStream()
        HelpDocsIngestion.run(['--release', '124.2', '--source', resource('pages').toString(), '--docs-base-url', BASE,
                               '--embedder', 'none', '--out', temp.toString()] as String[], new PrintStream(out, true, 'UTF-8'))

        Assertions.assertTrue(Files.isRegularFile(temp.resolve('help-docs-124.2.json.gz')))
        Assertions.assertTrue(out.toString('UTF-8').contains('Wrote 7 passages of release 124.2'), out.toString('UTF-8'))
    }

    @Test
    void commandLineDryRunWritesNothing() {
        ByteArrayOutputStream out = new ByteArrayOutputStream()
        HelpDocsIngestion.run(['--release', '124.2', '--source', resource('pages').toString(), '--dry-run'] as String[],
                new PrintStream(out, true, 'UTF-8'))

        Assertions.assertTrue(out.toString('UTF-8').contains('Dry run: 7 passages, nothing written'), out.toString('UTF-8'))
        Assertions.assertEquals(0L, Files.list(temp).withCloseable { it.count() })
    }

    @Test
    void commandLineRefusesWrongOptions() {
        String pages = resource('pages').toString()
        [
                ['--source', pages, '--dry-run'],
                ['--release', '124.2', '--source', pages, '--region', 'us-east-1', '--dry-run'],
                ['--release', '124.2', '--source', pages, '--dimensions', '300', '--dry-run'],
                ['--release', '124.2', '--source', pages, '--embedder', 'openai', '--dry-run'],
                ['--release', '124.2', '--source', pages],
                ['--release'],
                ['124.2'],
        ].each { List<String> args ->
            Assertions.assertThrows(IllegalArgumentException, { HelpDocsIngestion.run(args as String[], quiet()) }, args.join(' '))
        }
    }
}
