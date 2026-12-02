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
import ish.oncourse.server.assistant.AssistantConfig

import java.time.Duration

/**
 * Chooses the embedder of the help-docs search by the assistant's model provider: the bedrock provider embeds through
 * Bedrock in the same region with the same credentials, the fake one with {@link FakeHelpDocsEmbedder}, and without a
 * model the search ranks by keywords only.
 */
@CompileStatic
class HelpDocsEmbedders {

    static HelpDocsEmbedder create(AssistantConfig config) {
        String provider = config.provider?.trim()?.toLowerCase(Locale.ROOT) ?: AssistantConfig.PROVIDER_NONE
        switch (provider) {
            case AssistantConfig.PROVIDER_BEDROCK:
                return new BedrockHelpDocsEmbedder(config.region, config.embeddingModelId,
                        BedrockHelpDocsEmbedder.credentialsProvider(config.accessKeyId, config.secretAccessKey, config.profile),
                        Duration.ofSeconds(config.connectTimeoutSeconds), Duration.ofSeconds(config.readTimeoutSeconds))
            case AssistantConfig.PROVIDER_FAKE:
                return new FakeHelpDocsEmbedder()
            default:
                return new UnconfiguredHelpDocsEmbedder()
        }
    }
}
