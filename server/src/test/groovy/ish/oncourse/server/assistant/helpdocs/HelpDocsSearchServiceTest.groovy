/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.helpdocs

import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.AssistantConfig
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider

import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Searches indexes of the fixture pages, built with the fake embedder, and the precomputed fixture index
 * help-docs-0.0-test.json among the test resources. Nothing calls Bedrock.
 */
@CompileStatic
class HelpDocsSearchServiceTest {

    static final String BASE = 'https://docs.example.test/docs/'

    @TempDir
    public Path dir

    FakeHelpDocsEmbedder embedder

    @BeforeEach
    void buildIndex() {
        embedder = new FakeHelpDocsEmbedder()
        HelpDocsIngestion ingestion = new HelpDocsIngestion(new HelpDocsIngestionTest.StubFetcher(), embedder, 64,
                HelpDocsIngestionTest.quiet())
        HelpDocsIngestion.write(ingestion.build('124.2', HelpDocsIngestionTest.resource('pages').toString(), BASE), dir)
        embedder.calls = 0
    }

    @Test
    void bestPassagesOfTheReleaseWithTitleAndUrl() {
        HelpDocsSearchService service = new HelpDocsSearchService('124.2.2', dir.toString(), embedder)

        HelpDocsSearchResult result = service.search('How do I cancel a class?', 3)

        Assertions.assertTrue(result.docsAvailable)
        Assertions.assertEquals('124.2.2', result.release)
        // the index of 124.2 covers 124.2.2
        Assertions.assertEquals('124.2', result.indexRelease)
        Assertions.assertTrue(result.semantic)
        Assertions.assertEquals(1, embedder.calls)
        Assertions.assertEquals(3, result.hits.size())
        // both passages of the cancelling page come first, with the page title and URL
        Assertions.assertEquals(['Cancelling a Class', 'Cancelling a Class'], result.hits.take(2)*.chunk*.title)
        Assertions.assertEquals([BASE + 'cancelling-a-class', BASE + 'cancelling-a-class#reporting-on-cancelled-classes'] as Set,
                result.hits.take(2)*.chunk*.url as Set)
        Assertions.assertTrue(result.hits[0].similarity > 0d)
        Assertions.assertTrue(result.hits[0].score >= result.hits[1].score)
        Assertions.assertTrue(result.hits[1].score >= result.hits[2].score)
    }

    @Test
    void headingOfThePassageIsInItsUrl() {
        HelpDocsSearchService service = new HelpDocsSearchService('124.2', dir.toString(), embedder)

        HelpDocsHit best = service.search('transfer an enrolment to another class', 5).hits[0]

        Assertions.assertEquals('Enrolling Students', best.chunk.title)
        Assertions.assertEquals('Transferring an enrolment', best.chunk.section)
        Assertions.assertEquals(BASE + 'enrolling-students#transferring-an-enrolment', best.chunk.url)
    }

    @Test
    void limitCapsThePassages() {
        HelpDocsSearchService service = new HelpDocsSearchService('124.2', dir.toString(), embedder)

        Assertions.assertEquals(1, service.search('class', 1).hits.size())
        Assertions.assertEquals(5, service.search('class enrolment student role', 5).hits.size())
    }

    @Test
    void releaseWithoutIndexHasNoDocs() {
        HelpDocsSearchService service = new HelpDocsSearchService('125.0.1', dir.toString(), embedder)

        HelpDocsSearchResult result = service.search('cancel a class', 5)

        Assertions.assertFalse(result.docsAvailable)
        Assertions.assertEquals('125.0.1', result.release)
        Assertions.assertNull(result.indexRelease)
        Assertions.assertEquals([], result.hits)
        Assertions.assertEquals(0, embedder.calls)
        Assertions.assertFalse(new HelpDocsSearchService('development', null, embedder).search('cancel', 5).docsAvailable)
        Assertions.assertFalse(new HelpDocsSearchService(null, null, embedder).search('cancel', 5).docsAvailable)
    }

    @Test
    void indexIsLoadedOnceAndKept() {
        HelpDocsSearchService service = new HelpDocsSearchService('124.2', dir.toString(), embedder)

        HelpDocsIndex first = service.index()
        dir.resolve(HelpDocsSearchService.fileName('124.2')).toFile().delete()

        Assertions.assertSame(first, service.index())
        Assertions.assertTrue(service.search('cancel', 1).docsAvailable)
    }

    @Test
    void failedQueryEmbeddingRanksByKeywords() {
        StubHelpDocsEmbedder failing = new StubHelpDocsEmbedder(modelId: FakeHelpDocsEmbedder.MODEL_ID, fails: true)
        HelpDocsSearchService service = new HelpDocsSearchService('124.2', dir.toString(), failing)

        HelpDocsSearchResult result = service.search('cancel a class', 2)

        Assertions.assertEquals(1, failing.calls)
        Assertions.assertFalse(result.semantic)
        Assertions.assertEquals('Cancelling a Class', result.hits[0].chunk.title)
    }

    @Test
    void embedderOfAnotherModelIsNotCalled() {
        StubHelpDocsEmbedder other = new StubHelpDocsEmbedder(modelId: 'amazon.titan-embed-text-v2:0')
        HelpDocsSearchService service = new HelpDocsSearchService('124.2', dir.toString(), other)

        HelpDocsSearchResult result = service.search('cancel a class', 2)

        Assertions.assertEquals(0, other.calls)
        Assertions.assertFalse(result.semantic)
        Assertions.assertEquals('Cancelling a Class', result.hits[0].chunk.title)
        Assertions.assertFalse(new HelpDocsSearchService('124.2', dir.toString(), new UnconfiguredHelpDocsEmbedder())
                .search('cancel a class', 2).semantic)
    }

    @Test
    void precomputedIndexIsReadFromResources() {
        StubHelpDocsEmbedder stub = new StubHelpDocsEmbedder(vector: [1f, 0f, 0f] as float[])
        HelpDocsSearchService service = new HelpDocsSearchService('0.0-test', null, stub)

        HelpDocsSearchResult result = service.search('stop a course from running', 5)

        Assertions.assertTrue(result.docsAvailable)
        Assertions.assertEquals('0.0-test', result.indexRelease)
        Assertions.assertTrue(result.semantic)
        Assertions.assertEquals(3, stub.lastDimensions)
        Assertions.assertEquals(['Cancelling a Class', 'Refunds'], result.hits*.chunk*.title)
        Assertions.assertEquals('https://docs.example.test/docs/cancelling-a-class', result.hits[0].chunk.url)
    }

    @Test
    void directoryComesBeforeResources() {
        HelpDocsIngestion ingestion = new HelpDocsIngestion(new HelpDocsIngestionTest.StubFetcher(), null, 0,
                HelpDocsIngestionTest.quiet())
        HelpDocsIngestion.write(ingestion.build('0.0-test', HelpDocsIngestionTest.resource('pages').toString(), BASE), dir)

        HelpDocsIndex index = new HelpDocsSearchService('0.0-test', dir.toString(), embedder).index()

        Assertions.assertEquals(7, index.chunks.size())
    }

    @Test
    void configuredReleaseAndDirectoryAreUsed() {
        AssistantConfig config = new AssistantConfig()
        config.helpDocsRelease = '124.2'
        config.helpDocsIndexDir = dir.toString()

        HelpDocsSearchService service = new HelpDocsSearchService(config, embedder)

        Assertions.assertEquals('124.2', service.release)
        Assertions.assertTrue(service.search('cancel', 1).docsAvailable)
    }

    @Test
    void candidateReleasesGoFromPatchToMajor() {
        Assertions.assertEquals(['124.2.2', '124.2', '124'], HelpDocsSearchService.candidateReleases('124.2.2'))
        Assertions.assertEquals(['development'], HelpDocsSearchService.candidateReleases('development'))
        Assertions.assertEquals([], HelpDocsSearchService.candidateReleases('../etc/passwd'))
        Assertions.assertEquals([], HelpDocsSearchService.candidateReleases('124/2'))
        Assertions.assertEquals([], HelpDocsSearchService.candidateReleases(''))
        Assertions.assertEquals('help-docs-124.2.json.gz', HelpDocsSearchService.fileName('124.2'))
    }

    @Test
    void embedderFollowsTheModelProvider() {
        AssistantConfig config = new AssistantConfig()
        Assertions.assertTrue(HelpDocsEmbedders.create(config) instanceof UnconfiguredHelpDocsEmbedder)

        config.provider = AssistantConfig.PROVIDER_FAKE
        Assertions.assertTrue(HelpDocsEmbedders.create(config) instanceof FakeHelpDocsEmbedder)

        config.provider = AssistantConfig.PROVIDER_BEDROCK
        config.accessKeyId = 'AKIDEXAMPLE'
        config.secretAccessKey = 'secret'
        HelpDocsEmbedder bedrock = HelpDocsEmbedders.create(config)
        Assertions.assertTrue(bedrock instanceof BedrockHelpDocsEmbedder)
        Assertions.assertEquals('amazon.titan-embed-text-v2:0', bedrock.modelId)
        Assertions.assertEquals('ap-southeast-2', (bedrock as BedrockHelpDocsEmbedder).region)
        Assertions.assertEquals('https://bedrock-runtime.ap-southeast-2.amazonaws.com/model/amazon.titan-embed-text-v2%3A0/invoke',
                (bedrock as BedrockHelpDocsEmbedder).endpoint().toString())
    }

    @Test
    void titanResponseIsReadAndNormalized() {
        float[] vector = BedrockHelpDocsEmbedder.parse('{"embedding": [3, 4], "inputTextTokenCount": 5}', 2)

        Assertions.assertArrayEquals([0.6f, 0.8f] as float[], vector, 1e-6f)
        Assertions.assertThrows(HelpDocsEmbeddingException, { BedrockHelpDocsEmbedder.parse('{"embedding": [1, 2, 3]}', 2) })
        Assertions.assertThrows(HelpDocsEmbeddingException, { BedrockHelpDocsEmbedder.parse('{"message": "AccessDenied"}', 2) })
        Assertions.assertThrows(HelpDocsEmbeddingException, { BedrockHelpDocsEmbedder.parse('not json', 2) })
        Assertions.assertThrows(HelpDocsEmbeddingException, { BedrockHelpDocsEmbedder.parse('{"embedding": [1, null]}', 2) })
        Assertions.assertThrows(HelpDocsEmbeddingException, { BedrockHelpDocsEmbedder.parse('{"embedding": [1, "a"]}', 2) })
        Assertions.assertThrows(HelpDocsEmbeddingException, { BedrockHelpDocsEmbedder.parse('{"embedding": [1, {"x": 1}]}', 2) })
    }

    /**
     * Answers every call with a fixed response body instead of calling Bedrock.
     */
    static class CannedBedrockEmbedder extends BedrockHelpDocsEmbedder {
        final String response
        int calls = 0

        CannedBedrockEmbedder(String response) {
            super('ap-southeast-2', TITAN_V2, null, Duration.ofSeconds(1), Duration.ofSeconds(1))
            this.response = response
        }

        @Override
        protected String invoke(String body) throws HelpDocsEmbeddingException {
            calls++
            return response
        }
    }

    @Test
    void malformedBedrockResponseRanksByKeywords() {
        HelpDocsIndex titan = new HelpDocsIndex('124.9', 'fixture', null, BedrockHelpDocsEmbedder.TITAN_V2, 3, [
                new HelpDocsChunk('Cancelling a Class', null, BASE + 'cancelling-a-class', 'Cancel the class.', [1f, 0f, 0f] as float[]),
                new HelpDocsChunk('Refunds', null, BASE + 'refunds', 'Refund a student.', [0f, 1f, 0f] as float[]),
        ])
        HelpDocsIngestion.write(titan, dir)
        CannedBedrockEmbedder malformed = new CannedBedrockEmbedder('{"embedding": [1, null, 0], "inputTextTokenCount": 3}')

        HelpDocsSearchResult result = new HelpDocsSearchService('124.9', dir.toString(), malformed).search('cancel a class', 5)

        Assertions.assertEquals(1, malformed.calls)
        Assertions.assertTrue(result.docsAvailable)
        Assertions.assertFalse(result.semantic)
        Assertions.assertEquals(['Cancelling a Class'], result.hits*.chunk*.title)

        // a well-formed response is compared with the passages
        CannedBedrockEmbedder valid = new CannedBedrockEmbedder('{"embedding": [0, 1, 0], "inputTextTokenCount": 3}')
        HelpDocsSearchResult semantic = new HelpDocsSearchService('124.9', dir.toString(), valid).search('cancel a class', 5)
        Assertions.assertTrue(semantic.semantic)
        Assertions.assertEquals(['Cancelling a Class', 'Refunds'] as Set, semantic.hits*.chunk*.title as Set)
    }

    @Test
    void slowCredentialsGiveUpWithinTheTimeout() {
        AwsCredentialsProvider slow = { ->
            Thread.sleep(5000)
            return null
        } as AwsCredentialsProvider
        BedrockHelpDocsEmbedder embedder = new BedrockHelpDocsEmbedder('ap-southeast-2', null, slow,
                Duration.ofMillis(200), Duration.ofMillis(200))

        long start = System.nanoTime()
        HelpDocsEmbeddingException e = Assertions.assertThrows(HelpDocsEmbeddingException, { embedder.embed('cancel a class', 3) })

        Assertions.assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(3))
        Assertions.assertTrue(e.retryable)
        Assertions.assertEquals('AWS credentials for the Bedrock embedding call were not resolved in time', e.message)
    }

    @Test
    void hangingCredentialsStartOneResolutionOnly() {
        CountDownLatch never = new CountDownLatch(1)
        AtomicInteger started = new AtomicInteger()
        AwsCredentialsProvider hanging = { ->
            started.incrementAndGet()
            never.await()
            return null
        } as AwsCredentialsProvider
        BedrockHelpDocsEmbedder embedder = new BedrockHelpDocsEmbedder('ap-southeast-2', null, hanging,
                Duration.ofMillis(200), Duration.ofMillis(200))
        List<HelpDocsEmbeddingException> errors = Collections.synchronizedList(new ArrayList<HelpDocsEmbeddingException>())
        List<Long> elapsed = Collections.synchronizedList(new ArrayList<Long>())
        CountDownLatch go = new CountDownLatch(1)

        // three concurrent calls, e.g. three users' searches
        List<Thread> callers = (1..3).collect {
            Thread caller = new Thread({ ->
                go.await()
                long start = System.nanoTime()
                try {
                    embedder.embed('cancel a class', 3)
                } catch (HelpDocsEmbeddingException e) {
                    errors.add(e)
                }
                elapsed.add(System.nanoTime() - start)
            } as Runnable)
            caller.start()
            return caller
        }
        go.countDown()
        callers.each { Thread it -> it.join(5000) }

        Assertions.assertEquals(3, errors.size())
        errors.each { HelpDocsEmbeddingException e ->
            Assertions.assertTrue(e.retryable)
            Assertions.assertEquals('AWS credentials for the Bedrock embedding call were not resolved in time', e.message)
        }
        // each within its own timeout, with some leeway for a slow build machine
        elapsed.each { Long it -> Assertions.assertTrue(it < TimeUnit.SECONDS.toNanos(2), "${it} ns") }
        Assertions.assertEquals(1, started.get())
        Assertions.assertEquals(1, embedder.credentialsResolutions)
        never.countDown()
    }

    @Test
    void aCallerThatArrivesDuringResolutionGetsTheSameCredentials() {
        CountDownLatch release = new CountDownLatch(1)
        AtomicInteger started = new AtomicInteger()
        AwsCredentialsProvider slow = { ->
            started.incrementAndGet()
            release.await()
            return AwsBasicCredentials.create('AKIDEXAMPLE', 'secret')
        } as AwsCredentialsProvider
        BedrockHelpDocsEmbedder embedder = new BedrockHelpDocsEmbedder('ap-southeast-2', null, slow,
                Duration.ofSeconds(5), Duration.ofSeconds(5))
        List<String> keys = Collections.synchronizedList(new ArrayList<String>())
        Closure<Thread> caller = { ->
            Thread thread = new Thread({ -> keys.add(embedder.resolveCredentials().accessKeyId()) } as Runnable)
            thread.start()
            return thread
        }

        Thread first = caller()
        long waitUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (started.get() == 0 && System.nanoTime() < waitUntil) {
            Thread.sleep(10)
        }
        Thread second = caller()
        // the second caller now waits on the same resolution
        Thread.sleep(100)
        release.countDown()
        first.join(5000)
        second.join(5000)

        Assertions.assertEquals(['AKIDEXAMPLE', 'AKIDEXAMPLE'], keys)
        Assertions.assertEquals(1, started.get())
        Assertions.assertEquals(1, embedder.credentialsResolutions)
    }

    @Test
    void lateResolutionIsCachedForTheNextCall() {
        CountDownLatch release = new CountDownLatch(1)
        AwsCredentialsProvider slow = { ->
            release.await()
            return AwsBasicCredentials.create('AKIDEXAMPLE', 'secret')
        } as AwsCredentialsProvider
        BedrockHelpDocsEmbedder embedder = new BedrockHelpDocsEmbedder('ap-southeast-2', null, slow,
                Duration.ofMillis(200), Duration.ofMillis(200))

        HelpDocsEmbeddingException e = Assertions.assertThrows(HelpDocsEmbeddingException, { embedder.resolveCredentials() })
        Assertions.assertTrue(e.retryable)
        // the resolution ends after its only caller gave up
        release.countDown()
        Thread.sleep(300)

        Assertions.assertEquals('AKIDEXAMPLE', embedder.resolveCredentials().accessKeyId())
        Assertions.assertEquals(1, embedder.credentialsResolutions)
    }

    @Test
    void failedResolutionIsTriedAgain() {
        AtomicInteger calls = new AtomicInteger()
        AwsCredentialsProvider flaky = { ->
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException('Unable to load credentials')
            }
            return AwsBasicCredentials.create('AKIDEXAMPLE', 'secret')
        } as AwsCredentialsProvider
        BedrockHelpDocsEmbedder embedder = new BedrockHelpDocsEmbedder('ap-southeast-2', null, flaky,
                Duration.ofSeconds(1), Duration.ofSeconds(1))

        HelpDocsEmbeddingException e = Assertions.assertThrows(HelpDocsEmbeddingException, { embedder.resolveCredentials() })
        Assertions.assertFalse(e.retryable)
        Assertions.assertEquals('AWS credentials for the Bedrock embedding call failed: IllegalStateException', e.message)

        Assertions.assertEquals('AKIDEXAMPLE', embedder.resolveCredentials().accessKeyId())
        Assertions.assertEquals(2, embedder.credentialsResolutions)
    }

    @Test
    void credentialsAreResolvedOnceAndKept() {
        AtomicInteger resolved = new AtomicInteger()
        AwsCredentialsProvider counting = { ->
            resolved.incrementAndGet()
            return AwsBasicCredentials.create('AKIDEXAMPLE', 'secret')
        } as AwsCredentialsProvider
        BedrockHelpDocsEmbedder embedder = new BedrockHelpDocsEmbedder('ap-southeast-2', null, counting,
                Duration.ofSeconds(1), Duration.ofSeconds(1))

        Assertions.assertEquals('AKIDEXAMPLE', embedder.resolveCredentials().accessKeyId())
        Assertions.assertEquals('AKIDEXAMPLE', embedder.resolveCredentials().accessKeyId())

        Assertions.assertEquals(1, resolved.get())
    }

    @Test
    void throttlingAndServerErrorsAreRetryable() {
        Assertions.assertTrue(HelpDocsEmbeddingException.ofStatus(429).retryable)
        Assertions.assertTrue(HelpDocsEmbeddingException.ofStatus(500).retryable)
        Assertions.assertTrue(HelpDocsEmbeddingException.ofStatus(503).retryable)
        Assertions.assertFalse(HelpDocsEmbeddingException.ofStatus(400).retryable)
        Assertions.assertFalse(HelpDocsEmbeddingException.ofStatus(403).retryable)
        Assertions.assertFalse(new HelpDocsEmbeddingException('no embedding model is configured').retryable)
    }
}
