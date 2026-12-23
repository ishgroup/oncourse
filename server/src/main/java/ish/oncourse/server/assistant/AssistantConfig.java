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

package ish.oncourse.server.assistant;

import io.bootique.annotation.BQConfig;
import io.bootique.annotation.BQConfigProperty;
import ish.oncourse.server.assistant.model.AssistantModelProvider;
import ish.oncourse.server.assistant.model.BedrockModelProvider;
import ish.oncourse.server.assistant.model.ScriptedModelProvider;
import ish.oncourse.server.assistant.model.UnconfiguredModelProvider;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Server configuration of the onCourse Assistant's AI model and limits, the {@code assistant:} section of onCourse.yml.
 * Without the section the assistant has no model and can't answer.
 */
@BQConfig("onCourse Assistant AI model")
public class AssistantConfig {

    private static final Logger logger = LogManager.getLogger();

    public static final String PROVIDER_BEDROCK = "bedrock";
    public static final String PROVIDER_FAKE = "fake";
    public static final String PROVIDER_NONE = "none";

    public static final int MAX_TOOL_STEPS = 20;
    public static final int MAX_TOOL_LOOP_TIMEOUT_SECONDS = 600;
    public static final int MAX_RECORDS_PER_CHANGE_SET = 1000;

    private String provider = PROVIDER_NONE;
    private String region = "ap-southeast-2";
    private String modelId = "au.anthropic.claude-sonnet-5-5";
    private String inferenceProfileArn;
    private Map<String, ModelPrice> prices = defaultPrices();
    private String accessKeyId;
    private String secretAccessKey;
    private String profile;
    private long maxTokens = 4000;
    private long connectTimeoutSeconds = 10;
    private long readTimeoutSeconds = 60;
    private long requestTimeoutSeconds = 120;
    private int maxRetries = 1;
    private int maxMessagesPerMinute = 10;
    private int maxToolSteps = 6;
    private long toolLoopTimeoutSeconds = 90;
    private List<String> fakeReplies = new ArrayList<>();
    private String embeddingModelId = "amazon.titan-embed-text-v2:0";
    private String helpDocsIndexDir;
    private String helpDocsRelease;
    private boolean dataChanges = false;
    private int maxRecordsPerChangeSet = 50;

    /**
     * @return the model provider this configuration chooses
     */
    public AssistantModelProvider createProvider() {
        String value = provider == null ? PROVIDER_NONE : provider.trim().toLowerCase(Locale.ROOT);
        switch (value) {
            case PROVIDER_BEDROCK:
                logger.info("onCourse Assistant uses {} on Amazon Bedrock in {}{}", modelId, region,
                        getInvocationModelId().equals(modelId) ? "" : " through the application inference profile " + getInvocationModelId());
                return new BedrockModelProvider(this);
            case PROVIDER_FAKE:
                logger.warn("onCourse Assistant uses the scripted fake model");
                return new ScriptedModelProvider(fakeReplies);
            case PROVIDER_NONE:
            case "":
                return new UnconfiguredModelProvider();
            default:
                logger.error("Unknown onCourse Assistant provider '{}', expected bedrock, fake or none. The assistant has no model.", provider);
                return new UnconfiguredModelProvider();
        }
    }

    public String getProvider() {
        return provider;
    }

    @BQConfigProperty("AI model provider: bedrock, fake or none (default)")
    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getRegion() {
        return region;
    }

    @BQConfigProperty("AWS region of Amazon Bedrock, ap-southeast-2 by default")
    public void setRegion(String region) {
        this.region = region;
    }

    public String getModelId() {
        return modelId;
    }

    @BQConfigProperty("Bedrock model or inference profile id, au.anthropic.claude-sonnet-5-5 by default")
    public void setModelId(String modelId) {
        this.modelId = modelId;
    }

    public String getInferenceProfileArn() {
        return inferenceProfileArn;
    }

    @BQConfigProperty("ARN of this college's Bedrock application inference profile, made from modelId and tagged for cost " +
            "allocation. When set, the model is called through it so that ish can split the Bedrock bill per college; " +
            "modelId still names the model for the price table")
    public void setInferenceProfileArn(String inferenceProfileArn) {
        this.inferenceProfileArn = inferenceProfileArn;
    }

    /**
     * @return the model id to call Bedrock with: the college's application inference profile when configured,
     * otherwise the model or inference profile id
     */
    public String getInvocationModelId() {
        return inferenceProfileArn == null || inferenceProfileArn.trim().isEmpty() ? modelId : inferenceProfileArn.trim();
    }

    public Map<String, ModelPrice> getPrices() {
        return Collections.unmodifiableMap(prices);
    }

    @BQConfigProperty("Prices of models in USD per million tokens by model id, for the estimated cost of the usage. " +
            "Added to the defaults: Bedrock list prices of the au. profiles of Claude Sonnet, Haiku and Opus 5.5")
    public void setPrices(Map<String, ModelPrice> prices) {
        Map<String, ModelPrice> merged = defaultPrices();
        if (prices != null) {
            prices.forEach((id, price) -> {
                if (id != null && price != null) {
                    merged.put(id.trim().toLowerCase(Locale.ROOT), price);
                }
            });
        }
        this.prices = merged;
    }

    /**
     * @return the price of the model, or null when the price table has none
     */
    public ModelPrice priceOf(String modelId) {
        return modelId == null ? null : prices.get(modelId.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Bedrock list prices of the Australian geographic profiles in USD per million tokens (input, output, cache read,
     * 5-minute cache write), from the AWS Price List API for Sydney and Melbourne on 2026-11-24 (SST-272).
     */
    static Map<String, ModelPrice> defaultPrices() {
        Map<String, ModelPrice> prices = new LinkedHashMap<>();
        prices.put("au.anthropic.claude-sonnet-5-5", new ModelPrice("2.20", "11.00", "0.11", "2.75"));
        prices.put("au.anthropic.claude-haiku-5-5", new ModelPrice("0.11", "0.55", "0.011", "0.1375"));
        prices.put("au.anthropic.claude-opus-5-5", new ModelPrice("4.40", "22.00", "0.22", "5.50"));
        return prices;
    }

    public String getAccessKeyId() {
        return accessKeyId;
    }

    @BQConfigProperty("AWS access key id. Without it the profile or the default AWS credentials chain is used")
    public void setAccessKeyId(String accessKeyId) {
        this.accessKeyId = accessKeyId;
    }

    public String getSecretAccessKey() {
        return secretAccessKey;
    }

    @BQConfigProperty("AWS secret access key, used with accessKeyId")
    public void setSecretAccessKey(String secretAccessKey) {
        this.secretAccessKey = secretAccessKey;
    }

    public String getProfile() {
        return profile;
    }

    @BQConfigProperty("AWS profile from ~/.aws, used when accessKeyId isn't set")
    public void setProfile(String profile) {
        this.profile = profile;
    }

    public long getMaxTokens() {
        return maxTokens;
    }

    @BQConfigProperty("Maximum tokens in a reply, 4000 by default")
    public void setMaxTokens(long maxTokens) {
        this.maxTokens = maxTokens;
    }

    public long getConnectTimeoutSeconds() {
        return connectTimeoutSeconds;
    }

    @BQConfigProperty("Connect timeout in seconds, 10 by default")
    public void setConnectTimeoutSeconds(long connectTimeoutSeconds) {
        this.connectTimeoutSeconds = connectTimeoutSeconds;
    }

    public long getReadTimeoutSeconds() {
        return readTimeoutSeconds;
    }

    @BQConfigProperty("Longest wait for data from the model in seconds, 60 by default. The first call after a deploy can take 35 s")
    public void setReadTimeoutSeconds(long readTimeoutSeconds) {
        this.readTimeoutSeconds = readTimeoutSeconds;
    }

    public long getRequestTimeoutSeconds() {
        return requestTimeoutSeconds;
    }

    @BQConfigProperty("Timeout of a whole model call in seconds, 120 by default")
    public void setRequestTimeoutSeconds(long requestTimeoutSeconds) {
        this.requestTimeoutSeconds = requestTimeoutSeconds;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    @BQConfigProperty("Retries of a failed model call, 1 by default")
    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public int getMaxMessagesPerMinute() {
        return maxMessagesPerMinute;
    }

    @BQConfigProperty("Messages a user can send to the assistant in a minute, 10 by default, 0 for no limit")
    public void setMaxMessagesPerMinute(int maxMessagesPerMinute) {
        this.maxMessagesPerMinute = maxMessagesPerMinute;
    }

    public int getMaxToolSteps() {
        return maxToolSteps;
    }

    @BQConfigProperty("Model calls for one message, tool calls in between, 6 by default, from 1 to 20. The last one must answer")
    public void setMaxToolSteps(int maxToolSteps) {
        this.maxToolSteps = clamp("maxToolSteps", maxToolSteps, 1, MAX_TOOL_STEPS);
    }

    public long getToolLoopTimeoutSeconds() {
        return toolLoopTimeoutSeconds;
    }

    @BQConfigProperty("Time for one message in seconds, model and tool calls together, 90 by default, from 1 to 600. " +
            "No new model or tool call starts after it, and a model call gets only the time left")
    public void setToolLoopTimeoutSeconds(long toolLoopTimeoutSeconds) {
        this.toolLoopTimeoutSeconds = clamp("toolLoopTimeoutSeconds", toolLoopTimeoutSeconds, 1, MAX_TOOL_LOOP_TIMEOUT_SECONDS);
    }

    /**
     * A value out of range doesn't stop the server: the nearest allowed value is used.
     */
    private static int clamp(String name, long value, long min, long max) {
        long clamped = Math.max(min, Math.min(max, value));
        if (clamped != value) {
            logger.warn("onCourse Assistant {} must be from {} to {}, {} is used instead of {}", name, min, max, clamped, value);
        }
        return (int) clamped;
    }

    public List<String> getFakeReplies() {
        return fakeReplies;
    }

    @BQConfigProperty("Replies of the fake provider, in turn. Without them it echoes the user's message")
    public void setFakeReplies(List<String> fakeReplies) {
        this.fakeReplies = fakeReplies;
    }

    public String getEmbeddingModelId() {
        return embeddingModelId;
    }

    @BQConfigProperty("Bedrock embedding model of the help-docs search, amazon.titan-embed-text-v2:0 by default. " +
            "It must be the model the help-docs index was built with")
    public void setEmbeddingModelId(String embeddingModelId) {
        this.embeddingModelId = embeddingModelId;
    }

    public String getHelpDocsIndexDir() {
        return helpDocsIndexDir;
    }

    @BQConfigProperty("Directory with help-docs indexes (help-docs-<release>.json.gz), searched before the ones " +
            "shipped with the server. See docs/assistant-help-docs-index.md")
    public void setHelpDocsIndexDir(String helpDocsIndexDir) {
        this.helpDocsIndexDir = helpDocsIndexDir;
    }

    public String getHelpDocsRelease() {
        return helpDocsRelease;
    }

    @BQConfigProperty("Release whose help docs the assistant searches, the server's own release by default. " +
            "For development and test servers")
    public void setHelpDocsRelease(String helpDocsRelease) {
        this.helpDocsRelease = helpDocsRelease;
    }

    public boolean isDataChanges() {
        return dataChanges;
    }

    @BQConfigProperty("Whether the assistant may propose changes to records, for the user to review and confirm on a " +
            "review card: off (false) by default, so the assistant only reads. When off, the AI model is not offered " +
            "the tools that propose changes, and changes can't be confirmed")
    public void setDataChanges(boolean dataChanges) {
        this.dataChanges = dataChanges;
    }

    public int getMaxRecordsPerChangeSet() {
        return maxRecordsPerChangeSet;
    }

    @BQConfigProperty("Most records one proposal of the assistant may change, every record its Confirm writes counted, " +
            "e.g. a class and its fee for a class fee: 50 by default, from 1 to 1000. A larger proposal is refused, and " +
            "Confirm checks it again")
    public void setMaxRecordsPerChangeSet(int maxRecordsPerChangeSet) {
        this.maxRecordsPerChangeSet = clamp("maxRecordsPerChangeSet", maxRecordsPerChangeSet, 1, MAX_RECORDS_PER_CHANGE_SET);
    }
}
