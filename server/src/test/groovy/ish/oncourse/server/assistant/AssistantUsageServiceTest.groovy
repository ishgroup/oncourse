/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant

import groovy.transform.CompileStatic
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.v1.model.AssistantFeedbackDTO
import ish.oncourse.server.api.v1.model.AssistantFeedbackRatingDTO
import ish.oncourse.server.api.v1.model.AssistantUsageDTO
import ish.oncourse.server.api.v1.model.AssistantUsageTotalsDTO
import ish.oncourse.server.assistant.model.AssistantModelProvider
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelRequest
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.cayenne.AssistantFeedback
import ish.oncourse.server.cayenne.AssistantUsage
import ish.oncourse.server.cayenne.SystemUser
import org.apache.cayenne.Cayenne
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * Usage rows of the onCourse Assistant, their monthly and weekly totals and the feedback on replies, in the database.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantDataSet.xml')
class AssistantUsageServiceTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long ANN_ID = 2L
    // a Wednesday
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2)

    private AssistantConfig config
    private AssistantUsageService service

    @BeforeEach
    void createService() {
        config = new AssistantConfig()
        config.setPrices([(ScriptedModelProvider.MODEL_ID): new ModelPrice('1', '10', '0.1', '1.25')] as Map<String, ModelPrice>)
        service = new AssistantUsageService(injector.getInstance(ICayenneService), config, injector.getInstance(PreferenceController)) {
            @Override
            protected LocalDate today() {
                return TODAY
            }

            @Override
            protected ZoneId zone() {
                return ZoneId.of('Australia/Sydney')
            }
        }
    }

    /**
     * A meter that measured the fake model's replies.
     */
    private static AssistantUsageMeter meter(int calls) {
        AssistantUsageMeter meter = new AssistantUsageMeter(new ScriptedModelProvider(['tool:fake_tool {}']))
        calls.times { meter.reply(new ModelRequest('system', [ModelMessage.user('hi')])) }
        return meter
    }

    private AssistantUsage usageRow(Long userId, LocalDateTime createdOn, boolean answered, String cost, long inputTokens = 100) {
        ObjectContext context = cayenneService.newContext
        AssistantUsage usage = context.newObject(AssistantUsage)
        usage.createdOn = Date.from(createdOn.atZone(ZoneId.of('Australia/Sydney')).toInstant())
        usage.systemUser = Cayenne.objectForPK(context, SystemUser, userId)
        usage.modelId = 'au.anthropic.claude-sonnet-5-5'
        usage.answered = answered
        usage.modelCalls = 2
        usage.toolCalls = 1
        usage.inputTokens = inputTokens
        usage.outputTokens = 10
        usage.cacheReadTokens = 1000
        usage.cacheWriteTokens = 50
        usage.estimatedCost = cost == null ? (BigDecimal) null : new BigDecimal(cost)
        context.commitChanges()
        return usage
    }

    @Test
    void recordsTheSummedUsageWithItsCost() {
        Long id = service.record(ADMIN_ID, meter(3), true)

        AssistantUsage usage = ObjectSelect.query(AssistantUsage).where(AssistantUsage.ID.eq(id)).selectOne(cayenneService.newContext)
        Assertions.assertEquals(ADMIN_ID, usage.systemUser.id)
        Assertions.assertEquals(ScriptedModelProvider.MODEL_ID, usage.modelId)
        Assertions.assertTrue(usage.answered)
        Assertions.assertEquals(3, usage.modelCalls)
        Assertions.assertEquals(3, usage.toolCalls)
        Assertions.assertEquals(3 * ScriptedModelProvider.FAKE_INPUT_TOKENS, usage.inputTokens)
        Assertions.assertEquals(3 * ScriptedModelProvider.FAKE_OUTPUT_TOKENS, usage.outputTokens)
        Assertions.assertEquals(3 * ScriptedModelProvider.FAKE_CACHE_READ_TOKENS, usage.cacheReadTokens)
        Assertions.assertEquals(3 * ScriptedModelProvider.FAKE_CACHE_WRITE_TOKENS, usage.cacheWriteTokens)
        // 3 × (1,200 × $1 + 80 × $10 + 3,000 × $0.10 + 500 × $1.25) per million
        Assertions.assertEquals(0, new BigDecimal('0.008775').compareTo(usage.estimatedCost), String.valueOf(usage.estimatedCost))
        Assertions.assertNotNull(usage.createdOn)
    }

    @Test
    void modelWithoutPriceHasNoCost() {
        config.setPrices([:])

        Long id = service.record(ADMIN_ID, meter(1), true)

        AssistantUsage usage = ObjectSelect.query(AssistantUsage).where(AssistantUsage.ID.eq(id)).selectOne(cayenneService.newContext)
        Assertions.assertNull(usage.estimatedCost)
        Assertions.assertEquals(ScriptedModelProvider.FAKE_INPUT_TOKENS, usage.inputTokens)
    }

    @Test
    void nothingIsRecordedWithoutAModelCall() {
        Assertions.assertNull(service.record(ADMIN_ID, meter(0), false))
        Assertions.assertEquals(0, ObjectSelect.query(AssistantUsage).selectCount(cayenneService.newContext))
    }

    @Test
    void replyWithoutModelIdIsRecordedAsUnknown() {
        AssistantModelProvider anonymous = { ModelRequest request -> new ModelReply('Hello', 'end_turn', 10, 5, 0, 0) } as AssistantModelProvider
        AssistantUsageMeter meter = new AssistantUsageMeter(anonymous)
        meter.reply(new ModelRequest('system', [ModelMessage.user('hi')]))

        Long id = service.record(ANN_ID, meter, true)

        AssistantUsage usage = ObjectSelect.query(AssistantUsage).where(AssistantUsage.ID.eq(id)).selectOne(cayenneService.newContext)
        Assertions.assertEquals(AssistantUsageService.UNKNOWN_MODEL, usage.modelId)
        Assertions.assertNull(usage.estimatedCost)
    }

    @Test
    void monthTotalsSumTheMonthsRows() {
        usageRow(ADMIN_ID, LocalDateTime.of(2026, 12, 1, 0, 30), true, '0.010000')
        usageRow(ADMIN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, '0.020000')
        usageRow(ANN_ID, LocalDateTime.of(2026, 12, 2, 10, 0), false, null)
        // last month, and the next month
        usageRow(ANN_ID, LocalDateTime.of(2026, 11, 30, 23, 59), true, '0.500000', 7)
        usageRow(ADMIN_ID, LocalDateTime.of(2027, 1, 1, 0, 0), true, '1.000000')

        AssistantUsageTotalsDTO december = service.monthTotals(YearMonth.of(2026, 12))
        Assertions.assertEquals('2026-12', december.month)
        Assertions.assertEquals(2L, december.replies)
        Assertions.assertEquals(1L, december.failedReplies)
        // only users who got a reply
        Assertions.assertEquals(1L, december.activeUsers)
        Assertions.assertEquals(6L, december.modelCalls)
        Assertions.assertEquals(3L, december.toolCalls)
        Assertions.assertEquals(300L, december.inputTokens)
        Assertions.assertEquals(30L, december.outputTokens)
        Assertions.assertEquals(3000L, december.cacheReadTokens)
        Assertions.assertEquals(150L, december.cacheWriteTokens)
        Assertions.assertEquals(new BigDecimal('0.030000'), december.estimatedCost)
        // the failed message had no price, so the cost is known to be too low
        Assertions.assertEquals(1L, december.unpricedReplies)

        AssistantUsageTotalsDTO november = service.monthTotals(YearMonth.of(2026, 11))
        Assertions.assertEquals(1L, november.replies)
        Assertions.assertEquals(1L, november.activeUsers)
        Assertions.assertEquals(7L, november.inputTokens)
        Assertions.assertEquals(new BigDecimal('0.500000'), november.estimatedCost)
        Assertions.assertEquals(0L, november.unpricedReplies)
    }

    @Test
    void usageHasThisAndLastMonthAndEightWeeks() {
        usageRow(ADMIN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, '0.010000')
        usageRow(ANN_ID, LocalDateTime.of(2026, 11, 30, 8, 0), true, '0.010000')
        // the week before: Monday 23 November to Sunday 29 November
        usageRow(ANN_ID, LocalDateTime.of(2026, 11, 29, 23, 0), true, '0.010000')
        usageRow(ANN_ID, LocalDateTime.of(2026, 11, 23, 8, 0), true, '0.010000')
        usageRow(ADMIN_ID, LocalDateTime.of(2026, 11, 25, 8, 0), false, '0.010000')

        AssistantUsageDTO usage = service.usage()

        Assertions.assertEquals('USD', usage.currency)
        Assertions.assertEquals('2026-12', usage.thisMonth.month)
        Assertions.assertEquals(1L, usage.thisMonth.replies)
        Assertions.assertEquals('2026-11', usage.lastMonth.month)
        Assertions.assertEquals(3L, usage.lastMonth.replies)
        Assertions.assertEquals(8, usage.weeklyActiveUsers.size())
        Assertions.assertEquals(LocalDate.of(2026, 10, 12), usage.weeklyActiveUsers[0].weekStart)
        Assertions.assertEquals(LocalDate.of(2026, 11, 30), usage.weeklyActiveUsers[7].weekStart)
        Assertions.assertEquals(2L, usage.weeklyActiveUsers[7].activeUsers)
        // a failed message doesn't make a user active
        Assertions.assertEquals(1L, usage.weeklyActiveUsers[6].activeUsers)
        Assertions.assertEquals(0L, usage.weeklyActiveUsers[0].activeUsers)
    }

    @Test
    void equalRowsAreAllCounted() {
        // equal values in every summed column
        3.times { usageRow(ANN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, '0.010000') }

        AssistantUsageTotalsDTO december = service.monthTotals(YearMonth.of(2026, 12))

        Assertions.assertEquals(3L, december.replies)
        Assertions.assertEquals(300L, december.inputTokens)
        Assertions.assertEquals(new BigDecimal('0.030000'), december.estimatedCost)
    }

    @Test
    void repliesOfDeletedUsersCountButNotAsActiveUsers() {
        usageRow(ANN_ID, LocalDateTime.of(2026, 12, 1, 9, 0), true, '0.010000')
        AssistantUsage orphan = usageRow(ADMIN_ID, LocalDateTime.of(2026, 12, 1, 10, 0), true, '0.020000')
        // the user was deleted: the relationship is nullified
        ObjectContext context = cayenneService.newContext
        AssistantUsage local = context.localObject(orphan)
        local.systemUser = null
        context.commitChanges()

        AssistantUsageTotalsDTO december = service.monthTotals(YearMonth.of(2026, 12))
        Assertions.assertEquals(2L, december.replies)
        Assertions.assertEquals(new BigDecimal('0.030000'), december.estimatedCost)
        Assertions.assertEquals(1L, december.activeUsers)
        Assertions.assertEquals(1L, service.usage().weeklyActiveUsers[7].activeUsers)
    }

    @Test
    void feedbackIsSavedOncePerReplyAndCounted() {
        Long replyId = usageRow(ADMIN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, '0.010000').id
        Long otherId = usageRow(ANN_ID, LocalDateTime.of(2026, 12, 2, 9, 30), true, '0.010000').id

        Assertions.assertTrue(service.saveFeedback(ADMIN_ID, replyId, true, null, 'How many rooms?', 'There are 4 rooms.'))
        // rated again, without the texts after the conversation was cleared
        Assertions.assertTrue(service.saveFeedback(ADMIN_ID, replyId, false, 'Wrong count', null, null))
        // and again with the same rating without a comment, which keeps the comment
        Assertions.assertTrue(service.saveFeedback(ADMIN_ID, replyId, false, null, null, null))
        Assertions.assertTrue(service.saveFeedback(ANN_ID, otherId, true, null, null, null))

        List<AssistantFeedback> saved = ObjectSelect.query(AssistantFeedback).orderBy(AssistantFeedback.ID.asc()).select(cayenneService.newContext)
        Assertions.assertEquals(2, saved.size())
        Assertions.assertFalse(saved[0].helpful)
        Assertions.assertEquals('Wrong count', saved[0].comment)
        Assertions.assertEquals('How many rooms?', saved[0].question)
        Assertions.assertEquals('There are 4 rooms.', saved[0].reply)
        Assertions.assertEquals(ADMIN_ID, saved[0].systemUser.id)

        AssistantUsageTotalsDTO december = service.monthTotals(YearMonth.of(2026, 12))
        Assertions.assertEquals(1L, december.helpfulFeedback)
        Assertions.assertEquals(1L, december.unhelpfulFeedback)

        List<AssistantFeedbackDTO> latest = service.latestFeedback(null)
        Assertions.assertEquals(2, latest.size())
        AssistantFeedbackDTO admins = latest.find { AssistantFeedbackDTO item -> item.replyId == replyId }
        Assertions.assertEquals(AssistantFeedbackRatingDTO.DOWN, admins.rating)
        Assertions.assertEquals('Wrong count', admins.comment)
        Assertions.assertEquals('How many rooms?', admins.question)
        Assertions.assertEquals('au.anthropic.claude-sonnet-5-5', admins.modelId)
        Assertions.assertEquals('onCourse Administrator', admins.userName)
        Assertions.assertNotNull(admins.createdOn)
        Assertions.assertEquals(1, service.latestFeedback(1).size())
    }

    @Test
    void sameRatingWithoutCommentKeepsTheComment() {
        Long replyId = usageRow(ADMIN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, '0.010000').id
        service.saveFeedback(ADMIN_ID, replyId, false, 'Wrong count', null, null)

        service.saveFeedback(ADMIN_ID, replyId, false, null, null, null)

        Assertions.assertEquals('Wrong count', savedComment())
    }

    @Test
    void otherRatingWithoutCommentClearsTheComment() {
        Long replyId = usageRow(ADMIN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, '0.010000').id
        service.saveFeedback(ADMIN_ID, replyId, false, 'Wrong count', null, null)

        service.saveFeedback(ADMIN_ID, replyId, true, null, null, null)

        Assertions.assertNull(savedComment())
    }

    @Test
    void emptyOrBlankCommentClearsTheComment() {
        Long replyId = usageRow(ADMIN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, '0.010000').id
        ['', '   '].each { String blank ->
            service.saveFeedback(ADMIN_ID, replyId, false, 'Wrong count', null, null)

            service.saveFeedback(ADMIN_ID, replyId, false, blank, null, null)

            Assertions.assertNull(savedComment(), "'${blank}'".toString())
        }
    }

    @Test
    void textReplacesTheCommentTrimmed() {
        Long replyId = usageRow(ADMIN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, '0.010000').id
        service.saveFeedback(ADMIN_ID, replyId, false, 'Wrong count', null, null)

        // with the same rating and with the other one
        service.saveFeedback(ADMIN_ID, replyId, false, '  Wrong room  ', null, null)
        Assertions.assertEquals('Wrong room', savedComment())
        service.saveFeedback(ADMIN_ID, replyId, true, 'Right after all', null, null)
        Assertions.assertEquals('Right after all', savedComment())
    }

    private String savedComment() {
        return ObjectSelect.query(AssistantFeedback).selectOne(cayenneService.newContext).comment
    }

    @Test
    void rowWithoutTokensIsNotUnpriced() {
        AssistantUsage empty = usageRow(ANN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, null, 0)
        ObjectContext context = cayenneService.newContext
        AssistantUsage local = context.localObject(empty)
        local.modelCalls = 0
        local.toolCalls = 0
        local.outputTokens = 0
        local.cacheReadTokens = 0
        local.cacheWriteTokens = 0
        context.commitChanges()
        usageRow(ANN_ID, LocalDateTime.of(2026, 12, 2, 10, 0), true, null)

        Assertions.assertEquals(1L, service.monthTotals(YearMonth.of(2026, 12)).unpricedReplies)
    }

    @Test
    void userCannotRateSomeoneElsesReply() {
        Long annsReply = usageRow(ANN_ID, LocalDateTime.of(2026, 12, 2, 9, 0), true, '0.010000').id

        Assertions.assertFalse(service.saveFeedback(ADMIN_ID, annsReply, true, null, null, null))
        Assertions.assertFalse(service.saveFeedback(ADMIN_ID, annsReply + 100, true, null, null, null))
        Assertions.assertFalse(service.saveFeedback(ADMIN_ID, null, true, null, null, null))
        Assertions.assertEquals(0, ObjectSelect.query(AssistantFeedback).selectCount(cayenneService.newContext))
    }
}
