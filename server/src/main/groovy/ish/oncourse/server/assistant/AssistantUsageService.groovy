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

package ish.oncourse.server.assistant

import com.google.inject.Inject
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.v1.model.AssistantFeedbackDTO
import ish.oncourse.server.api.v1.model.AssistantFeedbackRatingDTO
import ish.oncourse.server.api.v1.model.AssistantUsageDTO
import ish.oncourse.server.api.v1.model.AssistantUsageTotalsDTO
import ish.oncourse.server.api.v1.model.AssistantWeeklyUsersDTO
import ish.oncourse.server.cayenne.AssistantFeedback
import ish.oncourse.server.cayenne.AssistantUsage
import ish.oncourse.server.cayenne.SystemUser
import org.apache.cayenne.Cayenne
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.exp.ExpressionFactory
import org.apache.cayenne.exp.Property
import org.apache.cayenne.query.ObjectSelect
import org.apache.commons.lang3.StringUtils
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Records the usage of the onCourse Assistant's AI model, one row per message, with its estimated cost from the price
 * table of the server configuration, and the users' feedback on replies. Totals are per calendar month and week of
 * the college's time zone; the instance is one college, so they are the college's usage.
 */
@Singleton
@CompileStatic
class AssistantUsageService {

    private static final Logger logger = LogManager.logger

    static final String CURRENCY = 'USD'
    static final String UNKNOWN_MODEL = 'unknown'
    static final int MODEL_ID_LENGTH = 128
    static final int WEEKS = 8
    static final int DEFAULT_FEEDBACK_LIMIT = 100
    static final int MAX_FEEDBACK_LIMIT = 1000

    // the user's id read from the usage row itself: a join to the user would drop rows of deleted users, and Cayenne
    // makes column queries with joins DISTINCT, which merges rows of equal values
    private static final Property<Long> USER_ID = Property.create(ExpressionFactory.dbPathExp('systemUserId'), Long)

    private final ICayenneService cayenneService
    private final AssistantConfig config
    private final PreferenceController preferenceController
    // the college's time zone and the preference it was resolved from
    private volatile ResolvedZone resolvedZone
    // models without a price, warned about once
    private final Set<String> unpriced = Collections.synchronizedSet(new HashSet<String>())

    @Inject
    AssistantUsageService(ICayenneService cayenneService, AssistantConfig config, PreferenceController preferenceController) {
        this.cayenneService = cayenneService
        this.config = config
        this.preferenceController = preferenceController
    }

    /**
     * Saves the usage of one message. A failure to save is logged and doesn't fail the message.
     *
     * @param answered false if the model failed after it had already used tokens
     * @return id of the usage row, which is the reply's id for feedback; null when nothing was used or saving failed
     */
    Long record(Long userId, AssistantUsageMeter meter, boolean answered) {
        if (!meter.hasUsage()) {
            return null
        }
        try {
            ObjectContext context = cayenneService.newContext
            AssistantUsage usage = context.newObject(AssistantUsage)
            usage.createdOn = new Date()
            if (userId != null) {
                usage.systemUser = Cayenne.objectForPK(context, SystemUser, userId)
            }
            String modelId = meter.modelId ?: UNKNOWN_MODEL
            usage.modelId = modelId.length() > MODEL_ID_LENGTH ? modelId.substring(0, MODEL_ID_LENGTH) : modelId
            usage.answered = answered
            usage.modelCalls = meter.modelCalls
            usage.toolCalls = meter.toolCalls
            usage.inputTokens = meter.inputTokens
            usage.outputTokens = meter.outputTokens
            usage.cacheReadTokens = meter.cacheReadTokens
            usage.cacheWriteTokens = meter.cacheWriteTokens
            usage.estimatedCost = estimateCost(modelId, meter)
            context.commitChanges()
            return usage.id
        } catch (Exception e) {
            logger.error("onCourse Assistant could not record the usage of a message of user {}", userId, e)
            return null
        }
    }

    /**
     * @return the cost of the meter's tokens in USD, or null if the model has no price
     */
    BigDecimal estimateCost(String modelId, AssistantUsageMeter meter) {
        ModelPrice price = config.priceOf(modelId)
        if (price == null) {
            if (unpriced.add(modelId)) {
                logger.warn("onCourse Assistant has no price for model {}, its usage has no estimated cost. " +
                        "Add it to assistant.prices in onCourse.yml", modelId)
            }
            return null
        }
        return price.cost(meter.inputTokens, meter.outputTokens, meter.cacheReadTokens, meter.cacheWriteTokens)
    }

    /**
     * @return this month's and last month's totals and the weekly active users of the last 8 weeks
     */
    AssistantUsageDTO usage() {
        LocalDate today = today()
        YearMonth thisMonth = YearMonth.from(today)
        LocalDate thisWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return new AssistantUsageDTO(
                currency: CURRENCY,
                thisMonth: monthTotals(thisMonth),
                lastMonth: monthTotals(thisMonth.minusMonths(1)),
                weeklyActiveUsers: weeklyActiveUsers(thisWeek.minusWeeks(WEEKS - 1), WEEKS)
        )
    }

    /**
     * @return totals of the usage in the month
     */
    AssistantUsageTotalsDTO monthTotals(YearMonth month) {
        Date from = toDate(month.atDay(1))
        Date to = toDate(month.plusMonths(1).atDay(1))
        ObjectContext context = cayenneService.newContext
        List<Object[]> rows = ObjectSelect.columnQuery(AssistantUsage,
                USER_ID, AssistantUsage.ANSWERED, AssistantUsage.MODEL_CALLS,
                AssistantUsage.TOOL_CALLS, AssistantUsage.INPUT_TOKENS, AssistantUsage.OUTPUT_TOKENS,
                AssistantUsage.CACHE_READ_TOKENS, AssistantUsage.CACHE_WRITE_TOKENS, AssistantUsage.ESTIMATED_COST,
                // makes every row distinct
                AssistantUsage.ID)
                .where(AssistantUsage.CREATED_ON.gte(from))
                .and(AssistantUsage.CREATED_ON.lt(to))
                .select(context)

        long replies = 0, failedReplies = 0, unpricedReplies = 0, modelCalls = 0, toolCalls = 0
        long inputTokens = 0, outputTokens = 0, cacheReadTokens = 0, cacheWriteTokens = 0
        BigDecimal cost = BigDecimal.ZERO
        Set<Long> users = new HashSet<>()
        for (Object[] row : rows) {
            if (Boolean.TRUE == row[1]) {
                replies++
                if (row[0] != null) {
                    users.add(row[0] as Long)
                }
            } else {
                failedReplies++
            }
            modelCalls += (row[2] as Integer) ?: 0
            toolCalls += (row[3] as Integer) ?: 0
            inputTokens += (row[4] as Long) ?: 0L
            outputTokens += (row[5] as Long) ?: 0L
            cacheReadTokens += (row[6] as Long) ?: 0L
            cacheWriteTokens += (row[7] as Long) ?: 0L
            if (row[8] != null) {
                cost = cost.add(row[8] as BigDecimal)
            } else if (usedModel(row)) {
                // the model had no price: the estimated cost is missing these tokens
                unpricedReplies++
            }
        }
        AssistantUsageTotalsDTO totals = new AssistantUsageTotalsDTO(month: month.toString(), replies: replies,
                failedReplies: failedReplies, unpricedReplies: unpricedReplies, activeUsers: (long) users.size(), modelCalls: modelCalls, toolCalls: toolCalls,
                inputTokens: inputTokens, outputTokens: outputTokens, cacheReadTokens: cacheReadTokens,
                cacheWriteTokens: cacheWriteTokens, estimatedCost: cost.setScale(ModelPrice.COST_SCALE, RoundingMode.HALF_UP))

        totals.helpfulFeedback = feedbackCount(context, from, to, true)
        totals.unhelpfulFeedback = feedbackCount(context, from, to, false)
        return totals
    }

    /**
     * @return true if the month totals' row has model calls or tokens, which cost something
     */
    private static boolean usedModel(Object[] row) {
        return ((row[2] as Integer) ?: 0) > 0 || (4..7).any { int i -> ((row[i] as Long) ?: 0L) > 0L }
    }

    /**
     * @return how many replies created from the start to the end (exclusive) were rated helpful or not
     */
    private static long feedbackCount(ObjectContext context, Date from, Date to, boolean helpful) {
        return ObjectSelect.query(AssistantFeedback)
                .where(AssistantFeedback.USAGE.dot(AssistantUsage.CREATED_ON).gte(from))
                .and(AssistantFeedback.USAGE.dot(AssistantUsage.CREATED_ON).lt(to))
                .and(AssistantFeedback.HELPFUL.eq(helpful))
                .selectCount(context)
    }

    /**
     * Weekly active users: users who got at least one reply in the week. Replies of deleted users aren't counted.
     *
     * @param firstWeek the Monday of the first week
     * @return the weeks, oldest first
     */
    List<AssistantWeeklyUsersDTO> weeklyActiveUsers(LocalDate firstWeek, int weeks) {
        List<Object[]> rows = ObjectSelect.columnQuery(AssistantUsage, AssistantUsage.CREATED_ON, USER_ID)
                .where(AssistantUsage.CREATED_ON.gte(toDate(firstWeek)))
                .and(AssistantUsage.CREATED_ON.lt(toDate(firstWeek.plusWeeks(weeks))))
                .and(AssistantUsage.ANSWERED.isTrue())
                .select(cayenneService.newContext)
        Map<LocalDate, Set<Long>> users = new HashMap<>()
        for (Object[] row : rows) {
            if (row[1] == null) {
                continue
            }
            LocalDate day = (row[0] as Date).toInstant().atZone(zone()).toLocalDate()
            LocalDate week = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            users.computeIfAbsent(week, { LocalDate key -> new HashSet<Long>() }).add(row[1] as Long)
        }
        return (0..<weeks).collect { int i ->
            LocalDate week = firstWeek.plusWeeks(i)
            new AssistantWeeklyUsersDTO(weekStart: week, activeUsers: (long) (users.get(week)?.size() ?: 0))
        }
    }

    /**
     * Saves the user's rating of their reply, replacing an earlier rating of it. The comment:
     * <ul>
     *     <li>null with the same rating as before keeps the comment given before;</li>
     *     <li>null with another rating clears it, as it explained the old rating;</li>
     *     <li>empty or blank clears it;</li>
     *     <li>any other text replaces it, trimmed.</li>
     * </ul>
     *
     * @param question the user's message the reply answered, null when no longer known
     * @param reply the reply's text, null when no longer known
     * @return false if the reply isn't the user's
     */
    boolean saveFeedback(Long userId, Long replyId, boolean helpful, String comment, String question, String reply) {
        ObjectContext context = cayenneService.newContext
        AssistantUsage usage = replyId == null ? null : ObjectSelect.query(AssistantUsage)
                .where(AssistantUsage.ID.eq(replyId))
                .and(AssistantUsage.SYSTEM_USER.dot(SystemUser.ID).eq(userId))
                .selectOne(context)
        if (usage == null) {
            return false
        }
        AssistantFeedback feedback = ObjectSelect.query(AssistantFeedback)
                .where(AssistantFeedback.USAGE.eq(usage))
                .selectOne(context)
        Date now = new Date()
        if (feedback == null) {
            feedback = context.newObject(AssistantFeedback)
            feedback.usage = usage
            feedback.systemUser = usage.systemUser
            feedback.createdOn = now
        }
        feedback.modifiedOn = now
        if (comment != null) {
            feedback.comment = StringUtils.trimToNull(comment)
        } else if (feedback.helpful != helpful) {
            feedback.comment = null
        }
        feedback.helpful = helpful
        // a later rating without the texts, after the conversation was cleared, keeps the ones saved before
        if (question != null) {
            feedback.question = question
        }
        if (reply != null) {
            feedback.reply = reply
        }
        context.commitChanges()
        return true
    }

    /**
     * @param limit how many, 100 when null, at most 1000
     * @return the latest feedback, newest first
     */
    List<AssistantFeedbackDTO> latestFeedback(Integer limit) {
        int count = limit == null || limit <= 0 ? DEFAULT_FEEDBACK_LIMIT : Math.min(limit, MAX_FEEDBACK_LIMIT)
        List<AssistantFeedback> feedback = ObjectSelect.query(AssistantFeedback)
                .orderBy(AssistantFeedback.MODIFIED_ON.desc(), AssistantFeedback.ID.desc())
                .limit(count)
                .prefetch(AssistantFeedback.USAGE.joint())
                .prefetch(AssistantFeedback.SYSTEM_USER.joint())
                .select(cayenneService.newContext)
        return feedback.collect { AssistantFeedback item ->
            new AssistantFeedbackDTO(
                    id: item.id,
                    replyId: item.usage.id,
                    rating: Boolean.TRUE == item.helpful ? AssistantFeedbackRatingDTO.UP : AssistantFeedbackRatingDTO.DOWN,
                    comment: item.comment,
                    userName: item.systemUser?.fullName,
                    question: item.question,
                    reply: item.reply,
                    modelId: item.usage.modelId,
                    createdOn: toLocalDateTime(item.createdOn),
                    modifiedOn: toLocalDateTime(item.modifiedOn)
            )
        }
    }

    protected LocalDate today() {
        return LocalDate.now(zone())
    }

    /**
     * @return the college's time zone, from its preferences; the server's when it isn't set or isn't valid
     */
    protected ZoneId zone() {
        String timezone = preferenceController?.oncourseServerDefaultTimezone
        ResolvedZone resolved = resolvedZone
        if (resolved == null || resolved.preference != timezone) {
            // resolved again, and an invalid zone logged, only when the preference changes
            resolved = new ResolvedZone(timezone, resolve(timezone))
            resolvedZone = resolved
        }
        return resolved.zone
    }

    private static ZoneId resolve(String timezone) {
        if (timezone) {
            try {
                return ZoneId.of(timezone)
            } catch (Exception e) {
                logger.warn("onCourse Assistant can't use the college's time zone {}, the server's is used", timezone)
            }
        }
        return ZoneId.systemDefault()
    }

    private static class ResolvedZone {
        final String preference
        final ZoneId zone

        ResolvedZone(String preference, ZoneId zone) {
            this.preference = preference
            this.zone = zone
        }
    }

    private Date toDate(LocalDate day) {
        return Date.from(day.atStartOfDay(zone()).toInstant())
    }

    private LocalDateTime toLocalDateTime(Date date) {
        return date == null ? null : LocalDateTime.ofInstant(date.toInstant(), zone())
    }
}
