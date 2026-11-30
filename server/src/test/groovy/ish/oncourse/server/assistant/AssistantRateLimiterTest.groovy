/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant

import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

@CompileStatic
class AssistantRateLimiterTest {

    static class ClockedLimiter extends AssistantRateLimiter {
        long now = 1_000_000L

        ClockedLimiter(int maxMessagesPerMinute) {
            super(maxMessagesPerMinute)
        }

        @Override
        protected long currentTimeMillis() {
            return now
        }
    }

    @Test
    void userCanSendTheLimitInAMinute() {
        ClockedLimiter limiter = new ClockedLimiter(3)

        (1..3).each {
            Assertions.assertTrue(limiter.tryAcquire(1L))
            limiter.now += 1000
        }
        Assertions.assertFalse(limiter.tryAcquire(1L))
        // refused messages aren't counted
        Assertions.assertFalse(limiter.tryAcquire(1L))
        Assertions.assertTrue(limiter.tryAcquire(2L))

        // a minute after the first message
        limiter.now = 1_000_000L + AssistantRateLimiter.WINDOW_MILLIS
        Assertions.assertTrue(limiter.tryAcquire(1L))
        Assertions.assertFalse(limiter.tryAcquire(1L))
    }

    @Test
    void releasedMessageIsNotCounted() {
        ClockedLimiter limiter = new ClockedLimiter(2)

        long first = limiter.acquire(1L)
        limiter.now += 1000
        long failed = limiter.acquire(1L)
        Assertions.assertFalse(limiter.tryAcquire(1L))

        // the model call of the second message failed
        limiter.release(1L, failed)
        limiter.now += 1000
        Assertions.assertTrue(limiter.tryAcquire(1L))
        Assertions.assertFalse(limiter.tryAcquire(1L))

        // the first message still counts until a minute after it was sent
        limiter.now = first + AssistantRateLimiter.WINDOW_MILLIS
        Assertions.assertTrue(limiter.tryAcquire(1L))
    }

    @Test
    void releaseTakesBackOnlyThatMessage() {
        ClockedLimiter limiter = new ClockedLimiter(2)
        long expired = limiter.acquire(1L)

        // the model call took longer than a minute: its message no longer counts
        limiter.now += AssistantRateLimiter.WINDOW_MILLIS
        Assertions.assertTrue(limiter.tryAcquire(1L))
        Assertions.assertTrue(limiter.tryAcquire(1L))
        limiter.release(1L, expired)
        Assertions.assertFalse(limiter.tryAcquire(1L))

        // other users' messages and unknown messages aren't touched
        limiter.release(2L, limiter.now)
        limiter.release(1L, 42L)
        Assertions.assertFalse(limiter.tryAcquire(1L))
    }

    @Test
    void zeroIsNoLimit() {
        AssistantRateLimiter limiter = new AssistantRateLimiter(0)

        (1..100).each { Assertions.assertTrue(limiter.tryAcquire(1L)) }
        limiter.release(1L, limiter.acquire(1L))
        Assertions.assertNotEquals(AssistantRateLimiter.NOT_ACQUIRED, limiter.acquire(1L))
    }
}
