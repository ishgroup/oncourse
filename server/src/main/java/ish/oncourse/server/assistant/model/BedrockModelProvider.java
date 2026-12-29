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

package ish.oncourse.server.assistant.model;

import com.anthropic.bedrock.backends.BedrockBackend;
import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.core.RequestOptions;
import com.anthropic.core.Timeout;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.CredentialResolutionException;
import com.anthropic.errors.NoCredentialsException;
import com.anthropic.helpers.MessageAccumulator;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlockParam;
import com.anthropic.models.messages.Usage;
import ish.oncourse.server.assistant.AssistantConfig;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.exception.SdkServiceException;
import software.amazon.awssdk.regions.Region;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Claude on Amazon Bedrock (bedrock-runtime) through the Anthropic Java SDK. The client is created on the first
 * message, so the server starts without touching AWS. The reply is streamed, so the read timeout limits the wait
 * between chunks rather than the whole answer, and returned whole. A reply that calls tools keeps the message as
 * the model sent it, thinking blocks included, to send back with the results of the tools.
 */
public class BedrockModelProvider implements AssistantModelProvider, AutoCloseable {

    private static final Logger logger = LogManager.getLogger();

    private final AssistantConfig config;
    private volatile AnthropicClient client;

    public BedrockModelProvider(AssistantConfig config) {
        this.config = config;
    }

    @Override
    public ModelReply reply(ModelRequest request) throws AssistantModelException {
        long start = System.nanoTime();
        Message message;
        try {
            MessageAccumulator accumulator = MessageAccumulator.create();
            try (StreamResponse<RawMessageStreamEvent> stream = getClient().messages().createStreaming(buildParams(config, request),
                    requestOptions(config, request))) {
                stream.stream().forEach(accumulator::accumulate);
            }
            message = accumulator.message();
        } catch (RuntimeException e) {
            // AnthropicException, timeouts, missing AWS credentials and the like
            throw new AssistantModelException(describeFailure(e), e);
        }

        ModelReply reply = toReply(message, config.getModelId());

        // the prompt and the reply may contain student data, never log them
        logger.info("onCourse Assistant model {}: stop {}, {} ms, input {}, output {}, cache read {}, cache write {} tokens, {} tool calls",
                config.getModelId(), reply.getStopReason(), (System.nanoTime() - start) / 1_000_000,
                reply.getInputTokens(), reply.getOutputTokens(), reply.getCacheReadTokens(), reply.getCacheWriteTokens(),
                reply.getToolCalls().size());

        request.checkNotEmpty(reply);
        return reply;
    }

    /**
     * Limits each attempt of the call to the time the request has left divided by the number of attempts
     * (maxRetries + 1), when that is shorter than the configured timeouts. The SDK applies the timeouts to every
     * attempt, so its retries together stay within the time left, but for the SDK's short backoff between them.
     */
    public static RequestOptions requestOptions(AssistantConfig config, ModelRequest request) {
        if (request.getTimeout() == null) {
            return RequestOptions.none();
        }
        Duration configured = Duration.ofSeconds(config.getRequestTimeoutSeconds());
        Duration perAttempt = request.getTimeout().dividedBy(Math.max(0, config.getMaxRetries()) + 1L);
        if (perAttempt.compareTo(configured) >= 0) {
            return RequestOptions.none();
        }
        Duration left = perAttempt.isNegative() || perAttempt.isZero() ? Duration.ofMillis(1) : perAttempt;
        return RequestOptions.builder()
                .timeout(Timeout.builder()
                        .connect(min(Duration.ofSeconds(config.getConnectTimeoutSeconds()), left))
                        .read(min(Duration.ofSeconds(config.getReadTimeoutSeconds()), left))
                        .request(left)
                        .build())
                .build();
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    /**
     * Reads the model's message: its text and, when it stopped to call tools, the tool calls.
     */
    static ModelReply toReply(Message message, String modelId) {
        StringBuilder text = new StringBuilder();
        List<ModelToolCall> toolCalls = new ArrayList<>();
        for (ContentBlock block : message.content()) {
            // thinking blocks are skipped, they go back to the model with the whole message
            block.text().ifPresent(t -> text.append(t.text()));
            block.toolUse().ifPresent(t -> toolCalls.add(new ModelToolCall(t.id(), t.name(), toolInput(t._input()))));
        }
        // a reply cut short by max tokens may have an incomplete tool input, so only a tool_use stop runs tools
        boolean callsTools = !toolCalls.isEmpty()
                && message.stopReason().map(StopReason.TOOL_USE::equals).orElse(false);
        Usage usage = message.usage();
        return new ModelReply(text.toString(),
                message.stopReason().map(String::valueOf).orElse(null),
                // the configured id, also when called through an application inference profile: it names the price
                modelId,
                usage.inputTokens(),
                usage.outputTokens(),
                usage.cacheReadInputTokens().orElse(0L),
                usage.cacheCreationInputTokens().orElse(0L),
                callsTools ? toolCalls : Collections.emptyList(),
                callsTools ? message.toParam() : null);
    }

    /**
     * Builds the Messages API request: effort low, default (adaptive) thinking, the request's tools with their input
     * schemas, strict for the tools that ask for it (see {@link ModelTool#isStrict()}), and a cache breakpoint on the system prompt so that later messages read the tools and the system prompt
     * from the prompt cache.
     */
    public static MessageCreateParams buildParams(AssistantConfig config, ModelRequest request) {
        MessageCreateParams.Builder builder = MessageCreateParams.builder()
                // the college's application inference profile when configured, so Bedrock costs can be split per college
                .model(config.getInvocationModelId())
                .maxTokens(config.getMaxTokens())
                .systemOfTextBlockParams(Collections.singletonList(TextBlockParam.builder()
                        .text(request.getSystemPrompt())
                        .cacheControl(CacheControlEphemeral.builder().build())
                        .build()))
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build());
        for (ModelTool tool : request.getTools()) {
            builder.addTool(toTool(tool));
        }
        for (ModelMessage message : request.getMessages()) {
            if (!message.getToolResults().isEmpty()) {
                List<ContentBlockParam> blocks = toolResults(message.getToolResults());
                // a note goes after the results: they must come first in the turn
                if (StringUtils.isNotBlank(message.getText())) {
                    blocks.add(ContentBlockParam.ofText(TextBlockParam.builder().text(message.getText()).build()));
                }
                builder.addMessage(MessageParam.ofUserOfContentBlockParams(blocks));
            } else if (message.getProviderContent() instanceof MessageParam) {
                // the reply exactly as the model sent it: its thinking blocks must come back with the tool results
                builder.addMessage((MessageParam) message.getProviderContent());
            } else if (!message.getToolCalls().isEmpty()) {
                builder.addMessage(MessageParam.ofAssistantOfContentBlockParams(toolCalls(message)));
            } else if (message.getRole() == ModelMessage.Role.USER) {
                builder.addUserMessage(message.getText());
            } else {
                builder.addAssistantMessage(message.getText());
            }
        }
        return builder.build();
    }

    static final int FAILURE_DETAIL_MAX_LENGTH = 500;

    /**
     * Describes a failed Bedrock call for the log: the exception type, the HTTP status and, for failures that can't
     * quote the conversation, the error message. Bedrock errors keep their message for 401, 403, 404, 408, 429 and
     * 5xx (e.g. the IAM action and resource of an AccessDenied); AWS SDK service errors log their status only;
     * timeouts, connection and credential failures keep their message. Everything else may quote the prompt or
     * the reply, which may contain student data, so it logs its type only: other statuses (validation errors among
     * them), malformed replies and failures while building the request.
     */
    static String describeFailure(RuntimeException e) {
        StringBuilder description = new StringBuilder("Bedrock call failed: ").append(e.getClass().getSimpleName());
        String detail = null;
        if (e instanceof AnthropicServiceException) {
            AnthropicServiceException serviceFailure = (AnthropicServiceException) e;
            int status = serviceFailure.statusCode();
            description.append(" (HTTP ").append(status).append(')');
            // authentication, permission, not found, timeout, throttling and server errors; any other status, validation
            // errors (400, 413, 422) among them, may describe the request, so it is logged without its message
            if (status == 401 || status == 403 || status == 404 || status == 408 || status == 429 || status >= 500) {
                detail = serviceFailure.apiMessage().orElse(e.getMessage());
            }
        } else if (e instanceof SdkServiceException) {
            // e.g. an STS or SSO call while resolving credentials: its status only, the message isn't onCourse's to vouch for
            description.append(" (HTTP ").append(((SdkServiceException) e).statusCode()).append(')');
        } else if (e instanceof AnthropicIoException || e instanceof NoCredentialsException
                || e instanceof CredentialResolutionException || e instanceof SdkClientException) {
            // timeouts, connection failures, AWS credential failures (the AWS SDK only signs, it never sees the prompt)
            detail = e.getMessage();
        }
        if (StringUtils.isNotBlank(detail)) {
            description.append(": ").append(StringUtils.abbreviate(StringUtils.normalizeSpace(detail), FAILURE_DETAIL_MAX_LENGTH));
        }
        return description.toString();
    }

    private static Tool toTool(ModelTool tool) {
        Tool.InputSchema.Properties.Builder properties = Tool.InputSchema.Properties.builder();
        tool.getProperties().forEach((name, schema) -> properties.putAdditionalProperty(name, JsonValue.from(schema)));
        return Tool.builder()
                .name(tool.getName())
                .description(tool.getDescription())
                .inputSchema(Tool.InputSchema.builder()
                        .properties(properties.build())
                        .required(tool.getRequired())
                        .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                        .build())
                .strict(tool.isStrict())
                .build();
    }

    private static List<ContentBlockParam> toolResults(List<ModelToolResult> results) {
        List<ContentBlockParam> blocks = new ArrayList<>();
        for (ModelToolResult result : results) {
            blocks.add(ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                    .toolUseId(result.getToolCallId())
                    .content(result.getContent())
                    .isError(result.isError())
                    .build()));
        }
        return blocks;
    }

    private static List<ContentBlockParam> toolCalls(ModelMessage message) {
        List<ContentBlockParam> blocks = new ArrayList<>();
        if (StringUtils.isNotBlank(message.getText())) {
            blocks.add(ContentBlockParam.ofText(TextBlockParam.builder().text(message.getText()).build()));
        }
        for (ModelToolCall call : message.getToolCalls()) {
            ToolUseBlockParam.Input.Builder input = ToolUseBlockParam.Input.builder();
            call.getInput().forEach((name, value) -> input.putAdditionalProperty(name, JsonValue.from(value)));
            blocks.add(ContentBlockParam.ofToolUse(ToolUseBlockParam.builder()
                    .id(call.getId())
                    .name(call.getName())
                    .input(input.build())
                    .build()));
        }
        return blocks;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> toolInput(JsonValue input) {
        try {
            Map<String, Object> map = input.convert(Map.class);
            return map == null ? Collections.emptyMap() : map;
        } catch (RuntimeException e) {
            // not an object: the tool refuses the call as its input is missing
            return Collections.emptyMap();
        }
    }

    private AnthropicClient getClient() {
        AnthropicClient result = client;
        if (result == null) {
            synchronized (this) {
                result = client;
                if (result == null) {
                    result = createClient();
                    client = result;
                }
            }
        }
        return result;
    }

    private AnthropicClient createClient() {
        // never BedrockBackend.fromEnv(): it reads the region and credentials from the environment and throws without them
        BedrockBackend backend = BedrockBackend.builder()
                .region(Region.of(config.getRegion()))
                .awsCredentialsProvider(credentialsProvider())
                .build();
        return AnthropicOkHttpClient.builder()
                .backend(backend)
                .timeout(Timeout.builder()
                        .connect(Duration.ofSeconds(config.getConnectTimeoutSeconds()))
                        .read(Duration.ofSeconds(config.getReadTimeoutSeconds()))
                        .request(Duration.ofSeconds(config.getRequestTimeoutSeconds()))
                        .build())
                .maxRetries(config.getMaxRetries())
                .build();
    }

    private AwsCredentialsProvider credentialsProvider() {
        if (StringUtils.isNotBlank(config.getAccessKeyId())) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(config.getAccessKeyId(), config.getSecretAccessKey()));
        }
        if (StringUtils.isNotBlank(config.getProfile())) {
            return ProfileCredentialsProvider.create(config.getProfile());
        }
        // environment, system properties, ~/.aws profile, then the EC2 instance profile
        return DefaultCredentialsProvider.builder().build();
    }

    @Override
    public void close() {
        AnthropicClient result = client;
        if (result != null) {
            result.close();
        }
    }
}
