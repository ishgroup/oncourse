/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.model

import com.anthropic.core.JsonValue
import com.anthropic.core.http.Headers
import com.anthropic.errors.AnthropicInvalidDataException
import com.anthropic.errors.BadRequestException
import com.anthropic.errors.ConflictException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnexpectedStatusCodeException
import com.anthropic.models.messages.StopReason
import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.core.exception.SdkServiceException

@CompileStatic
class BedrockModelProviderTest {

    private static JsonValue errorBody(String message) {
        JsonValue.from([type: 'error', error: [type: 'invalid_request_error', message: message]])
    }

    @Test
    void accessDeniedIsDescribedWithItsMessage() {
        String denied = 'User: arn:aws:iam::123456789012:user/college.test is not authorized to perform: ' +
                'bedrock:InvokeModel on resource: arn:aws:bedrock:ap-southeast-2::foundation-model/amazon.titan-embed-text-v2:0'
        PermissionDeniedException e = PermissionDeniedException.builder()
                .headers(Headers.builder().build())
                .body(errorBody(denied))
                .build()

        String description = BedrockModelProvider.describeFailure(e)

        Assertions.assertTrue(description.startsWith('Bedrock call failed: PermissionDeniedException (HTTP 403): '), description)
        Assertions.assertTrue(description.contains('bedrock:InvokeModel on resource'), description)
    }

    @Test
    void validationErrorIsDescribedWithoutItsMessage() {
        BadRequestException e = BadRequestException.builder()
                .headers(Headers.builder().build())
                .body(errorBody('messages.0.content: Lost message'))
                .build()

        Assertions.assertEquals('Bedrock call failed: BadRequestException (HTTP 400)', BedrockModelProvider.describeFailure(e))
    }

    @Test
    void malformedReplyIsDescribedWithoutItsMessage() {
        Assertions.assertEquals('Bedrock call failed: AnthropicInvalidDataException',
                BedrockModelProvider.describeFailure(new AnthropicInvalidDataException('reply text: Lost message')))
    }

    @Test
    void bedrockAccessDeniedBodyIsDescribedWithItsMessage() {
        // Bedrock answers with a bare {"message": ...}, not the Anthropic API's error object
        String denied = 'User: arn:aws:iam::123456789012:user/college.test is not authorized to perform: ' +
                'bedrock:InvokeModel on resource: arn:aws:bedrock:ap-southeast-2::foundation-model/amazon.titan-embed-text-v2:0 ' +
                'because no identity-based policy allows the bedrock:InvokeModel action'
        PermissionDeniedException e = PermissionDeniedException.builder()
                .headers(Headers.builder().build())
                .body(JsonValue.from([message: denied]))
                .build()

        String description = BedrockModelProvider.describeFailure(e)

        Assertions.assertTrue(description.startsWith('Bedrock call failed: PermissionDeniedException (HTTP 403): '), description)
        Assertions.assertTrue(description.contains('bedrock:InvokeModel on resource'), description)
        Assertions.assertTrue(description.contains('because no identity-based policy'), description)
    }

    @Test
    void unknownFailureIsDescribedWithoutItsMessage() {
        // e.g. building the request failed on one of the messages
        Assertions.assertEquals('Bedrock call failed: IllegalArgumentException',
                BedrockModelProvider.describeFailure(new IllegalArgumentException('messages.0: Lost message')))
    }

    @Test
    void credentialFailureIsDescribedWithItsShortenedMessage() {
        String description = BedrockModelProvider.describeFailure(SdkClientException.create(
                'Unable to load credentials\n from any of the providers ' + 'x' * 1000))

        Assertions.assertTrue(description.startsWith(
                'Bedrock call failed: SdkClientException: Unable to load credentials from any of the providers'), description)
        Assertions.assertTrue(description.length() < 600, description)
    }

    @Test
    void throttlingIsDescribedWithItsMessage() {
        RateLimitException e = RateLimitException.builder()
                .headers(Headers.builder().build())
                .body(JsonValue.from([message: 'Too many requests, please wait before trying again.']))
                .build()

        String description = BedrockModelProvider.describeFailure(e)

        Assertions.assertTrue(description.startsWith('Bedrock call failed: RateLimitException (HTTP 429): '), description)
        Assertions.assertTrue(description.contains('Too many requests, please wait before trying again.'), description)
    }

    @Test
    void otherStatusIsDescribedWithoutItsMessage() {
        ConflictException e = ConflictException.builder()
                .headers(Headers.builder().build())
                .body(JsonValue.from([message: 'messages.0: Lost message']))
                .build()

        Assertions.assertEquals('Bedrock call failed: ConflictException (HTTP 409)', BedrockModelProvider.describeFailure(e))
    }

    @Test
    void awsServiceFailureIsDescribedWithoutItsMessage() {
        SdkServiceException e = SdkServiceException.builder().message('Lost message').statusCode(400).build()

        Assertions.assertEquals('Bedrock call failed: SdkServiceException (HTTP 400)', BedrockModelProvider.describeFailure(e))
    }

    @Test
    void statusBoundariesDecideTheMessage() {
        Closure<String> describe = { int status ->
            BedrockModelProvider.describeFailure(UnexpectedStatusCodeException.builder().statusCode(status)
                    .headers(Headers.builder().build()).body(JsonValue.from([message: 'detail'])).build())
        }
        [401, 403, 404, 408, 429, 500, 503].each { int status ->
            Assertions.assertTrue(describe(status).contains('detail'), describe(status))
        }
        [402, 409, 422, 499].each { int status ->
            Assertions.assertFalse(describe(status).contains('detail'), describe(status))
        }
    }

    /**
     * The stop reason as the provider gives it, which decides whether an empty last reply ends an answer.
     */
    @Test
    void endTurnIsNamedAsTheReplyNamesIt() {
        Assertions.assertEquals(ModelReply.STOP_END_TURN, String.valueOf(StopReason.END_TURN))
        Assertions.assertEquals(ModelReply.STOP_TOOL_USE, String.valueOf(StopReason.TOOL_USE))
    }
}
