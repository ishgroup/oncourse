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

package ish.oncourse.server.assistant.eval

import groovy.transform.CompileStatic

/**
 * Statistics of response times in milliseconds: mean, nearest-rank percentiles, maximum, and the share within
 * a target.
 */
@CompileStatic
class EvalStats {

    final int count
    final Long mean
    final Long p50
    final Long p90
    final Long p95
    final Long max
    private final List<Long> sorted

    EvalStats(Collection<Long> millis) {
        sorted = millis.findAll { it != null }.sort(false) as List<Long>
        count = sorted.size()
        mean = count ? Math.round((sorted.sum() as long) / (double) count) : null
        p50 = percentile(50)
        p90 = percentile(90)
        p95 = percentile(95)
        max = count ? sorted.last() : null
    }

    /**
     * @return the nearest-rank percentile: the smallest time that p percent of the times are at most, or null when
     * there are none
     */
    Long percentile(int p) {
        if (!count) {
            return null
        }
        int rank = (int) Math.ceil(p / 100d * count)
        return sorted[Math.max(0, rank - 1)]
    }

    /**
     * @return how many of the times are at most the target
     */
    int within(long targetMillis) {
        return sorted.count { it <= targetMillis } as int
    }

    /**
     * @return the share of the times at most the target in percent, rounded, or null when there are none
     */
    Integer percentWithin(long targetMillis) {
        return count ? (int) Math.round(within(targetMillis) * 100d / count) : null
    }

    Map<String, Object> toMap(List<Long> targets) {
        Map<String, Object> map = [count: count, meanMillis: mean, p50Millis: p50, p90Millis: p90, p95Millis: p95,
                                   maxMillis: max] as Map<String, Object>
        targets.each { long target ->
            map["within${target}Millis".toString()] = [count: within(target), percent: percentWithin(target)]
        }
        return map
    }
}
