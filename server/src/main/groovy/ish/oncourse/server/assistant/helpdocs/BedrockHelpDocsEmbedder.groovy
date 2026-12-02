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

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import groovy.transform.CompileStatic
import org.apache.commons.lang3.StringUtils
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider
import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.http.ContentStreamProvider
import software.amazon.awssdk.http.SdkHttpMethod
import software.amazon.awssdk.http.SdkHttpRequest
import software.amazon.awssdk.http.auth.aws.signer.AwsV4HttpSigner
import software.amazon.awssdk.http.auth.spi.signer.SignRequest
import software.amazon.awssdk.http.auth.spi.signer.SignedRequest
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Supplier

/**
 * Amazon Titan Text Embeddings V2 (or another Bedrock model with the same request) through bedrock-runtime
 * InvokeModel in the configured region, ap-southeast-2 (Sydney) by default, so the text never leaves Australia.
 * The request is signed with SigV4 by the AWS SDK's signer, which the Bedrock client of the chat model already
 * brings, and sent with the JDK's HTTP client. The client is created on the first call.
 */
@CompileStatic
class BedrockHelpDocsEmbedder implements HelpDocsEmbedder {

    static final String TITAN_V2 = 'amazon.titan-embed-text-v2:0'

    /**
     * Titan V2 takes up to 50,000 characters; a passage or a query is far shorter, so this only guards the request.
     */
    static final int MAX_INPUT_CHARS = 40000

    /**
     * Credentials that expire are resolved again this long before they do
     */
    static final Duration CREDENTIALS_REFRESH_MARGIN = Duration.ofMinutes(5)

    private final String region
    private final String modelId
    private final AwsCredentialsProvider credentials
    private final Duration connectTimeout
    private final Duration requestTimeout
    private volatile HttpClient client

    private final Object credentialsLock = new Object()
    // one daemon thread resolves the credentials, which may wait for the instance metadata service; guarded by credentialsLock
    private ExecutorService credentialsExecutor
    // the resolution in progress or last done, at most one at a time; guarded by credentialsLock
    private CompletableFuture<AwsCredentialsIdentity> pendingCredentials
    private volatile AwsCredentialsIdentity cachedCredentials
    private final AtomicInteger resolutionCount = new AtomicInteger()

    BedrockHelpDocsEmbedder(String region, String modelId, AwsCredentialsProvider credentials,
                            Duration connectTimeout, Duration requestTimeout) {
        this.region = region
        this.modelId = modelId ?: TITAN_V2
        this.credentials = credentials
        this.connectTimeout = connectTimeout
        this.requestTimeout = requestTimeout
    }

    /**
     * The same credentials as the chat model: an access key, else a profile from ~/.aws, else the default chain
     * (environment, system properties, ~/.aws default profile, then the EC2 instance profile).
     */
    static AwsCredentialsProvider credentialsProvider(String accessKeyId, String secretAccessKey, String profile) {
        if (StringUtils.isNotBlank(accessKeyId)) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKeyId, secretAccessKey))
        }
        if (StringUtils.isNotBlank(profile)) {
            return ProfileCredentialsProvider.create(profile)
        }
        return DefaultCredentialsProvider.builder().build()
    }

    @Override
    String getModelId() {
        return modelId
    }

    String getRegion() {
        return region
    }

    @Override
    float[] embed(String text, int dimensions) throws HelpDocsEmbeddingException {
        String input = text.length() > MAX_INPUT_CHARS ? text.substring(0, MAX_INPUT_CHARS) : text
        String body = JsonOutput.toJson([inputText: input, dimensions: dimensions, normalize: true])
        return parse(invoke(body), dimensions)
    }

    /**
     * Sends the InvokeModel request. The whole call, resolving the AWS credentials included, takes at most the
     * request timeout: resolving them may wait for the instance metadata service.
     *
     * @return the body of the model's response
     */
    protected String invoke(String body) throws HelpDocsEmbeddingException {
        long deadline = System.nanoTime() + requestTimeout.toNanos()
        AwsCredentialsIdentity identity = resolveCredentials()
        HttpResponse<String> response
        try {
            SdkHttpRequest request = SdkHttpRequest.builder()
                    .method(SdkHttpMethod.POST)
                    .uri(endpoint())
                    .putHeader('Content-Type', 'application/json')
                    .putHeader('Accept', 'application/json')
                    .build()
            SignedRequest signed = AwsV4HttpSigner.create().sign(SignRequest.builder(identity)
                    .request(request)
                    .payload(ContentStreamProvider.fromUtf8String(body))
                    .putProperty(AwsV4HttpSigner.SERVICE_SIGNING_NAME, 'bedrock')
                    .putProperty(AwsV4HttpSigner.REGION_NAME, region)
                    .build())

            Duration left = Duration.ofNanos(deadline - System.nanoTime())
            if (left.isNegative() || left.isZero()) {
                throw new HelpDocsEmbeddingException('Bedrock embedding call timed out', true, null)
            }
            HttpRequest.Builder http = HttpRequest.newBuilder(signed.request().getUri())
                    .timeout(left)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            signed.request().headers().each { String name, List<String> values ->
                // the JDK client sets these itself, to the same values
                if (!(name.toLowerCase(Locale.ROOT) in ['host', 'content-length', 'connection', 'expect', 'upgrade'])) {
                    values.each { String value -> http.header(name, value) }
                }
            }
            response = getClient().send(http.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (HelpDocsEmbeddingException e) {
            throw e
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt()
            throw new HelpDocsEmbeddingException('Bedrock embedding call interrupted', e)
        } catch (IOException e) {
            // timeouts and connection errors, which may pass
            throw new HelpDocsEmbeddingException("Bedrock embedding call failed: ${e.class.simpleName}".toString(), true, e)
        } catch (Exception e) {
            throw new HelpDocsEmbeddingException("Bedrock embedding call failed: ${e.class.simpleName}".toString(), e)
        }
        if (response.statusCode() != 200) {
            throw HelpDocsEmbeddingException.ofStatus(response.statusCode())
        }
        return response.body()
    }

    /**
     * The AWS credentials, kept until shortly before they expire. They are resolved by one daemon thread, at most once
     * at a time, and a call waits for them at most the request timeout. While a resolution is still in progress, e.g.
     * the instance metadata service hangs, other calls fail at once rather than start another one, so the search
     * ranks by keywords and no threads pile up.
     *
     * @return the credentials
     * @throws HelpDocsEmbeddingException if they aren't resolved in time, are still being resolved, or fail
     */
    AwsCredentialsIdentity resolveCredentials() throws HelpDocsEmbeddingException {
        AwsCredentialsIdentity cached = cachedCredentials
        if (cached != null && fresh(cached)) {
            return cached
        }
        CompletableFuture<AwsCredentialsIdentity> future
        synchronized (credentialsLock) {
            if (pendingCredentials != null && !pendingCredentials.isDone()) {
                throw new HelpDocsEmbeddingException('AWS credentials for the Bedrock embedding call are still being resolved', true, null)
            }
            if (credentialsExecutor == null) {
                credentialsExecutor = Executors.newSingleThreadExecutor({ Runnable runnable ->
                    Thread thread = new Thread(runnable, 'help-docs-aws-credentials')
                    // never keeps the server or the ingestion running
                    thread.daemon = true
                    return thread
                } as ThreadFactory)
            }
            future = CompletableFuture.supplyAsync({ ->
                resolutionCount.incrementAndGet()
                return credentials.resolveCredentials() as AwsCredentialsIdentity
            } as Supplier<AwsCredentialsIdentity>, credentialsExecutor)
            pendingCredentials = future
        }
        try {
            AwsCredentialsIdentity identity = future.get(requestTimeout.toMillis(), TimeUnit.MILLISECONDS)
            if (identity == null) {
                throw new HelpDocsEmbeddingException('No AWS credentials for the Bedrock embedding call')
            }
            cachedCredentials = identity
            return identity
        } catch (TimeoutException e) {
            // the resolution goes on: the next calls fail at once until it ends
            throw new HelpDocsEmbeddingException('AWS credentials for the Bedrock embedding call were not resolved in time', true, e)
        } catch (ExecutionException e) {
            // e.g. no credentials in the default chain
            throw new HelpDocsEmbeddingException("AWS credentials for the Bedrock embedding call failed: ${e.cause?.class?.simpleName}".toString(), e.cause)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt()
            throw new HelpDocsEmbeddingException('Bedrock embedding call interrupted', e)
        }
    }

    /**
     * @return how many times the credentials were resolved through the provider
     */
    int getCredentialsResolutions() {
        return resolutionCount.get()
    }

    private static boolean fresh(AwsCredentialsIdentity identity) {
        Optional<Instant> expiration = identity.expirationTime()
        return !expiration.isPresent() || expiration.get().isAfter(Instant.now().plus(CREDENTIALS_REFRESH_MARGIN))
    }

    URI endpoint() {
        String model = URLEncoder.encode(modelId, StandardCharsets.UTF_8)
        return URI.create("https://bedrock-runtime.${region}.amazonaws.com/model/${model}/invoke")
    }

    /**
     * Reads the embedding of a Titan response, {"embedding": [...], "inputTextTokenCount": n}.
     */
    static float[] parse(String responseBody, int dimensions) throws HelpDocsEmbeddingException {
        Object json
        try {
            json = new JsonSlurper().parseText(responseBody)
        } catch (RuntimeException e) {
            throw new HelpDocsEmbeddingException('Bedrock embedding response is not JSON', e)
        }
        Object embedding = json instanceof Map ? (json as Map).embedding : null
        if (!(embedding instanceof List) || (embedding as List).size() != dimensions) {
            throw new HelpDocsEmbeddingException("Bedrock embedding response has no embedding of ${dimensions} dimensions".toString())
        }
        List values = embedding as List
        float[] vector = new float[values.size()]
        for (int i = 0; i < vector.length; i++) {
            Object value = values.get(i)
            float number = value instanceof Number ? (value as Number).floatValue() : Float.NaN
            if (Float.isNaN(number) || Float.isInfinite(number)) {
                throw new HelpDocsEmbeddingException('Bedrock embedding response has a value that is not a number')
            }
            vector[i] = number
        }
        return HelpDocsVectors.normalize(vector)
    }

    private HttpClient getClient() {
        HttpClient result = client
        if (result == null) {
            synchronized (this) {
                result = client
                if (result == null) {
                    result = HttpClient.newBuilder().connectTimeout(connectTimeout).build()
                    client = result
                }
            }
        }
        return result
    }
}
