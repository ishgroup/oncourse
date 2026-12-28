/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant

import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantRequest
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

@CompileStatic
class AssistantConversationStoreTest {

    static class ClockedStore extends AssistantConversationStore {
        long now = 1_000_000L

        @Override
        protected long currentTimeMillis() {
            return now
        }
    }

    private ClockedStore store = new ClockedStore()

    @Test
    void conversationIsFoundByIdForItsOwner() {
        AssistantConversationStore.Conversation conversation = saved(1L)

        Assertions.assertSame(conversation, store.find(conversation.id, 1L))
        Assertions.assertEquals(1, store.size())
    }

    @Test
    void unknownIdOrOtherOwnerFindsNothing() {
        AssistantConversationStore.Conversation conversation = saved(1L)

        Assertions.assertNull(store.find(null, 1L))
        Assertions.assertNull(store.find('unknown', 1L))
        Assertions.assertNull(store.find(conversation.id, 2L))
        Assertions.assertSame(conversation, store.find(conversation.id, 1L))
    }

    @Test
    void startedConversationIsKeptOnlyWhenSaved() {
        AssistantConversationStore.Conversation conversation = store.start(1L)

        Assertions.assertEquals(0, store.size())
        Assertions.assertNull(store.find(conversation.id, 1L))

        store.save(conversation)
        store.save(conversation)

        Assertions.assertEquals(1, store.size())
        Assertions.assertSame(conversation, store.find(conversation.id, 1L))
    }

    @Test
    void historyKeepsLatestExchangesStartingWithUser() {
        AssistantConversationStore.Conversation conversation = store.start(1L)

        (1..30).each { int i -> conversation.addExchange(ModelMessage.user("q$i".toString()), ModelMessage.assistant("a$i".toString())) }

        List<ModelMessage> messages = conversation.messages
        Assertions.assertEquals(AssistantConversationStore.MAX_MESSAGES, messages.size())
        Assertions.assertEquals(ModelMessage.user('q11'), messages.first())
        Assertions.assertEquals(ModelMessage.assistant('a30'), messages.last())
    }

    @Test
    void idleConversationsAreDropped() {
        AssistantConversationStore.Conversation idle = saved(1L)
        store.now += AssistantConversationStore.MAX_IDLE_MILLIS + 1

        Assertions.assertNull(store.find(idle.id, 1L))
        Assertions.assertEquals(0, store.size())
    }

    @Test
    void latestIsTheUsersConversationSavedLast() {
        Assertions.assertNull(store.latest(1L))

        AssistantConversationStore.Conversation first = saved(1L)
        AssistantConversationStore.Conversation second = saved(1L)
        // saved in the same millisecond, by another user
        AssistantConversationStore.Conversation other = saved(2L)
        Assertions.assertSame(second, store.latest(1L))
        Assertions.assertSame(other, store.latest(2L))

        // the user went back to the first conversation
        Assertions.assertSame(first, store.find(first.id, 1L))
        store.save(first)
        Assertions.assertSame(first, store.latest(1L))
        Assertions.assertNull(store.latest(3L))
    }

    @Test
    void conversationBelongsToItsLoginSession() {
        AssistantConversationStore.Conversation earlier = store.start(1L, 'session-1')
        store.save(earlier)

        // the user logged in again
        Assertions.assertNull(store.find(earlier.id, 1L, 'session-2'))
        Assertions.assertNull(store.find(earlier.id, 1L))
        Assertions.assertNull(store.latest(1L, 'session-2'))

        AssistantConversationStore.Conversation current = store.start(1L, 'session-2')
        store.save(current)
        Assertions.assertSame(current, store.find(current.id, 1L, 'session-2'))
        Assertions.assertSame(current, store.latest(1L, 'session-2'))
        Assertions.assertSame(earlier, store.latest(1L, 'session-1'))
    }

    @Test
    void latestIsNotAConversationWaitingForItsFirstReply() {
        AssistantConversationStore.Conversation kept = saved(1L)
        store.start(1L)

        Assertions.assertSame(kept, store.latest(1L))
    }

    @Test
    void latestIsGoneAfterClearOrWhenIdle() {
        saved(1L)
        store.clearForUser(1L)
        Assertions.assertNull(store.latest(1L))

        saved(1L)
        store.now += AssistantConversationStore.MAX_IDLE_MILLIS + 1
        Assertions.assertNull(store.latest(1L))
    }

    @Test
    void clearForUserDropsOnlyTheirConversations() {
        saved(1L)
        saved(1L)
        AssistantConversationStore.Conversation other = saved(2L)

        store.clearForUser(1L)

        Assertions.assertEquals(1, store.size())
        Assertions.assertSame(other, store.find(other.id, 2L))
    }

    @Test
    void conversationInProgressIsNotKeptAfterClear() {
        AssistantConversationStore.Conversation existing = saved(1L)
        AssistantConversationStore.Conversation started = store.start(1L)

        store.clearForUser(1L)
        // replies to both arrive after the user logged out
        store.save(existing)
        store.save(started)

        Assertions.assertEquals(0, store.size())

        AssistantConversationStore.Conversation afterLogin = saved(1L)
        Assertions.assertSame(afterLogin, store.find(afterLogin.id, 1L))
    }

    @Test
    void conversationDroppedWhileWaitingIsNotKeptAfterClear() {
        AssistantConversationStore.Conversation waiting = saved(1L)
        // the user's newer conversations drop it while its reply is awaited
        AssistantConversationStore.MAX_CONVERSATIONS_PER_USER.times {
            store.now++
            saved(1L)
        }
        Assertions.assertNull(store.find(waiting.id, 1L))

        store.clearForUser(1L)
        store.save(waiting)

        Assertions.assertEquals(0, store.size())
    }

    @Test
    void clearingOneUserLeavesOtherUsersConversationsInProgress() {
        AssistantConversationStore.Conversation started = store.start(2L)
        AssistantConversationStore.Conversation existing = saved(2L)

        store.clearForUser(1L)
        store.save(started)
        store.save(existing)

        Assertions.assertEquals(2, store.size(2L))
    }

    @Test
    void historyIsBoundedByCharactersKeepingTheLatestExchange() {
        AssistantConversationStore.Conversation conversation = store.start(1L)
        String half = 'x' * (AssistantConversationStore.MAX_CHARACTERS.intdiv(5) as int)

        (1..3).each { int i -> conversation.addExchange(ModelMessage.user("q$i$half".toString()), ModelMessage.assistant(half)) }

        List<ModelMessage> messages = conversation.messages
        Assertions.assertEquals(4, messages.size())
        Assertions.assertEquals(ModelMessage.user("q2$half".toString()), messages.first())
        int characters = messages.sum(0) { ModelMessage it -> it.text.length() } as int
        Assertions.assertTrue(characters <= AssistantConversationStore.MAX_CHARACTERS)

        String huge = 'y' * AssistantConversationStore.MAX_CHARACTERS
        conversation.addExchange(ModelMessage.user('long'), ModelMessage.assistant(huge))
        Assertions.assertEquals([ModelMessage.user('long'), ModelMessage.assistant(huge)], conversation.messages)
    }

    @Test
    void newConversationDropsTheUsersOwnOldestOverTheirLimit() {
        AssistantConversationStore.Conversation other = saved(2L)
        List<AssistantConversationStore.Conversation> own = (1..AssistantConversationStore.MAX_CONVERSATIONS_PER_USER).collect {
            store.now++
            saved(1L)
        }
        // used recently, so the next oldest goes
        store.now++
        store.find(own[0].id, 1L)

        store.now++
        AssistantConversationStore.Conversation newest = saved(1L)

        Assertions.assertEquals(AssistantConversationStore.MAX_CONVERSATIONS_PER_USER, store.size(1L))
        Assertions.assertNull(store.find(own[1].id, 1L))
        ([own[0], newest] + own.drop(2)).each { Assertions.assertSame(it, store.find(it.id, 1L)) }
        Assertions.assertSame(other, store.find(other.id, 2L))
    }

    @Test
    void numberOfConversationsIsCapped() {
        AssistantConversationStore.Conversation oldest = saved(0L)
        (1..AssistantConversationStore.MAX_CONVERSATIONS).each { int i ->
            store.now++
            saved(i.toLong())
        }

        Assertions.assertEquals(AssistantConversationStore.MAX_CONVERSATIONS, store.size())
        Assertions.assertNull(store.find(oldest.id, 0L))
    }

    @Test
    void startedButUnsavedConversationsEvictNothing() {
        List<AssistantConversationStore.Conversation> kept = (1..AssistantConversationStore.MAX_CONVERSATIONS).collect { int i ->
            store.now++
            saved(i.toLong())
        }

        // first messages that failed
        (1..10).each { store.start(1L) }

        Assertions.assertEquals(AssistantConversationStore.MAX_CONVERSATIONS, store.size())
        kept.each { Assertions.assertSame(it, store.find(it.id, it.userId)) }
    }

    @Test
    void concurrentSavesNeverExceedTheCaps() {
        AssistantConversationStore realClock = new AssistantConversationStore()
        (1..AssistantConversationStore.MAX_CONVERSATIONS - 1).each { int i -> realClock.save(realClock.start(1000L + i)) }

        ExecutorService executor = Executors.newFixedThreadPool(8)
        try {
            CountDownLatch go = new CountDownLatch(1)
            List<Future<?>> saves = (1..200).collect { int i ->
                executor.submit({
                    go.await()
                    realClock.save(realClock.start((i % 5).toLong()))
                } as Runnable) as Future<?>
            }
            go.countDown()
            saves.each { it.get(10, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }

        Assertions.assertEquals(AssistantConversationStore.MAX_CONVERSATIONS, realClock.size())
        (0..4).each { int user -> Assertions.assertTrue(realClock.size(user.toLong()) <= AssistantConversationStore.MAX_CONVERSATIONS_PER_USER) }
    }

    @Test
    void userIdsListsUsersWithKeptConversations() {
        saved(1L)
        saved(2L)
        saved(2L)
        store.start(3L)

        Assertions.assertEquals([1L, 2L] as Set<Long>, store.userIds())

        store.clearForUser(2L)
        Assertions.assertEquals([1L] as Set<Long>, store.userIds())
    }

    @Test
    void onlyOneMessageOfAConversationIsSentAtATime() {
        AssistantConversationStore.Conversation conversation = saved(1L)

        Assertions.assertTrue(conversation.startSending())
        Assertions.assertFalse(conversation.startSending())
        Assertions.assertTrue(saved(1L).startSending())

        conversation.finishSending()
        Assertions.assertTrue(conversation.startSending())
    }

    private AssistantConversationStore.Conversation saved(Long userId) {
        AssistantConversationStore.Conversation conversation = store.start(userId)
        store.save(conversation)
        return conversation
    }

    @Test
    void cardsAreKeptWithTheirReply() {
        AssistantConversationStore.Conversation conversation = store.start(1L)
        AssistantCard card = new AssistantCard('Open refund for Invoice 304', '/paymentOut/new?invoiceId=11', 'refund',
                'Invoice', 11L, ['payeeName', 'invoices', 'amount'])
        ModelMessage refund = ModelMessage.assistant('Prefilled')
        conversation.addExchange(ModelMessage.user('Refund Invoice 304'), refund, [card])
        // an equal reply without cards keeps none
        ModelMessage again = ModelMessage.assistant('Prefilled')
        conversation.addExchange(ModelMessage.user('Refund Invoice 304'), again)

        List<ModelMessage> messages = conversation.messages
        Assertions.assertEquals([card], conversation.cardsOf(messages[1]))
        Assertions.assertTrue(conversation.cardsOf(messages[0]).isEmpty())
        Assertions.assertTrue(conversation.cardsOf(messages[3]).isEmpty())
    }

    @Test
    void cardsGoWithTheirDroppedExchange() {
        AssistantConversationStore.Conversation conversation = store.start(1L)
        AssistantCard card = new AssistantCard('Open Invoice 304', '/invoice/11', null, 'Invoice', 11L, [])
        ModelMessage first = ModelMessage.assistant('First')
        conversation.addExchange(ModelMessage.user('Open Invoice 304'), first, [card])
        (1..(AssistantConversationStore.MAX_MESSAGES.intdiv(2) as int)).each { int i ->
            conversation.addExchange(ModelMessage.user("q${i}".toString()), ModelMessage.assistant("a${i}".toString()))
        }

        Assertions.assertFalse(conversation.messages.any { ModelMessage it -> it.is(first) })
        Assertions.assertTrue(conversation.cardsOf(first).isEmpty())
    }

    @Test
    void changeSetsBelongToTheUserAndSessionAndExpireWithThem() {
        AssistantChangeSet own = changeSet(1L, 's1')
        AssistantChangeSet other = changeSet(2L, 's2')
        store.addChangeSet(own)
        store.addChangeSet(other)

        Assertions.assertSame(own, store.findChangeSet(own.id, 1L, 's1'))
        Assertions.assertNull(store.findChangeSet(own.id, 1L, 's2'))
        Assertions.assertNull(store.findChangeSet(own.id, 2L, 's1'))
        Assertions.assertEquals([1L, 2L] as Set<Long>, store.userIds())

        // logout, a restart of the conversation or the assistant turned off for the user
        store.clearForUser(1L)

        Assertions.assertEquals(AssistantChangeSet.Status.EXPIRED, own.status)
        Assertions.assertNull(store.findChangeSet(own.id, 1L, 's1'))
        Assertions.assertSame(other, store.findChangeSet(other.id, 2L, 's2'))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, other.status)
    }

    @Test
    void idleAndExtraChangeSetsExpire() {
        AssistantChangeSet old = changeSet(1L, 's1')
        store.addChangeSet(old)
        store.now += AssistantConversationStore.MAX_IDLE_MILLIS + 1

        Assertions.assertNull(store.findChangeSet(old.id, 1L, 's1'))
        Assertions.assertEquals(AssistantChangeSet.Status.EXPIRED, old.status)

        List<AssistantChangeSet> many = (1..AssistantConversationStore.MAX_CHANGE_SETS_PER_USER + 1).collect { int it -> changeSet(1L, 's1') }
        many.each { AssistantChangeSet it -> store.addChangeSet(it) }

        Assertions.assertEquals(AssistantConversationStore.MAX_CHANGE_SETS_PER_USER, store.changeSetCount(1L))
        Assertions.assertEquals(AssistantChangeSet.Status.EXPIRED, many[0].status)
        Assertions.assertSame(many[-1], store.findChangeSet(many[-1].id, 1L, 's1'))
    }

    @Test
    void appliedChangeSetStaysAppliedWhenItExpires() {
        AssistantChangeSet applied = changeSet(1L, 's1')
        store.addChangeSet(applied)
        Assertions.assertTrue(applied.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.APPLYING))
        Assertions.assertFalse(applied.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.APPLYING))
        Assertions.assertTrue(applied.moveTo(AssistantChangeSet.Status.APPLYING, AssistantChangeSet.Status.APPLIED))

        store.clearForUser(1L)

        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, applied.status)
    }

    @Test
    void changeSetsWaitingForTheUserAreNotEvictedByDecidedOnes() {
        AssistantChangeSet waiting = changeSet(1L, 's1')
        store.addChangeSet(waiting)
        // decided ones don't count towards the limit, and go when the next one comes
        List<AssistantChangeSet> decided = (1..AssistantConversationStore.MAX_CHANGE_SETS_PER_USER).collect { int it ->
            AssistantChangeSet cancelled = changeSet(1L, 's1')
            store.addChangeSet(cancelled)
            Assertions.assertTrue(cancelled.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.CANCELLED))
            return cancelled
        }

        store.addChangeSet(changeSet(1L, 's1'))

        Assertions.assertSame(waiting, store.findChangeSet(waiting.id, 1L, 's1'))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, waiting.status)
        Assertions.assertEquals(2, store.changeSetCount(1L))
        Assertions.assertNull(store.findChangeSet(decided[0].id, 1L, 's1'))
    }

    @Test
    void appliedChangeSetsTheUserMayUndoStayWhenTheNextOneComes() {
        List<AssistantChangeSet> undoable = (1..AssistantConversationStore.MAX_UNDOABLE_CHANGE_SETS_PER_USER + 1).collect { int it ->
            AssistantChangeSet applied = changeSet(1L, 's1')
            store.addChangeSet(applied)
            Assertions.assertTrue(applied.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.APPLIED))
            applied.appliedAs([])
            return applied
        }
        AssistantChangeSet undone = changeSet(1L, 's1')
        store.addChangeSet(undone)
        Assertions.assertTrue(undone.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.UNDONE))

        store.addChangeSet(changeSet(1L, 's1'))

        // the latest ones the user may undo stay; the oldest over the limit and the undone one go
        Assertions.assertNull(store.findChangeSet(undoable[0].id, 1L, 's1'))
        Assertions.assertFalse(undoable[0].undoable)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, undoable[0].status)
        Assertions.assertSame(undoable[1], store.findChangeSet(undoable[1].id, 1L, 's1'))
        Assertions.assertTrue(undoable[-1].undoable)
        Assertions.assertNull(store.findChangeSet(undone.id, 1L, 's1'))

        // they expire with the session: still applied, but no longer undoable
        store.clearForUser(1L)
        Assertions.assertFalse(undoable[-1].undoable)
        Assertions.assertEquals(AssistantChangeSet.Status.APPLIED, undoable[-1].status)
    }

    @Test
    void changeSetBeingAppliedStaysWhenTheNextOneComes() {
        AssistantChangeSet applying = changeSet(1L, 's1')
        store.addChangeSet(applying)
        Assertions.assertTrue(applying.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.APPLYING))
        AssistantChangeSet applied = changeSet(1L, 's1')
        store.addChangeSet(applied)
        Assertions.assertTrue(applied.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.APPLIED))

        // the next proposal makes room by the decided ones only
        store.addChangeSet(changeSet(1L, 's1'))

        Assertions.assertSame(applying, store.findChangeSet(applying.id, 1L, 's1'))
        Assertions.assertNull(store.findChangeSet(applied.id, 1L, 's1'))
        // its Confirm failed: it waits for the user again, and can be confirmed once more
        Assertions.assertTrue(applying.moveTo(AssistantChangeSet.Status.APPLYING, AssistantChangeSet.Status.PROPOSED))
        Assertions.assertSame(applying, store.findChangeSet(applying.id, 1L, 's1'))
    }

    @Test
    void changeSetsBeingAppliedDontCountTowardsTheLimit() {
        AssistantChangeSet applying = changeSet(1L, 's1')
        store.addChangeSet(applying)
        Assertions.assertTrue(applying.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.APPLYING))

        (1..AssistantConversationStore.MAX_CHANGE_SETS_PER_USER + 1).each { int it -> store.addChangeSet(changeSet(1L, 's1')) }

        Assertions.assertSame(applying, store.findChangeSet(applying.id, 1L, 's1'))
        Assertions.assertEquals(AssistantChangeSet.Status.APPLYING, applying.status)
    }

    @Test
    void changeSetExpiresWhenIdleNotWhenOld() {
        AssistantChangeSet used = changeSet(1L, 's1')
        store.addChangeSet(used)
        store.now += AssistantConversationStore.MAX_IDLE_MILLIS - 1
        // looked up: it is in use
        Assertions.assertSame(used, store.findChangeSet(used.id, 1L, 's1'))
        store.now += AssistantConversationStore.MAX_IDLE_MILLIS - 1

        Assertions.assertSame(used, store.findChangeSet(used.id, 1L, 's1'))
        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, used.status)
    }

    @Test
    void changeSetStaysWhileItsConversationIsUsed() {
        AssistantConversationStore.Conversation conversation = saved(1L)
        AssistantChangeSet proposed = new AssistantChangeSet(UUID.randomUUID().toString(),
                new AssistantRequest(1L, 's1', 'Raise the fee', conversation.id), 'propose_class_fee', 'Change the fee',
                [], [], [], [], store.now)
        store.addChangeSet(proposed)

        // the user goes on talking with the card on screen, never looking it up
        (1..3).each { int it ->
            store.now += AssistantConversationStore.MAX_IDLE_MILLIS - 1
            Assertions.assertSame(conversation, store.find(conversation.id, 1L))
        }

        Assertions.assertEquals(AssistantChangeSet.Status.PROPOSED, proposed.status)
        Assertions.assertSame(proposed, store.findChangeSet(proposed.id, 1L, 's1'))

        // the conversation idle: both go
        store.now += AssistantConversationStore.MAX_IDLE_MILLIS + 1
        Assertions.assertNull(store.findChangeSet(proposed.id, 1L, 's1'))
        Assertions.assertEquals(AssistantChangeSet.Status.EXPIRED, proposed.status)
    }

    @Test
    void changeSetsGoWithTheirConversation() {
        AssistantConversationStore.Conversation conversation = saved(1L)
        AssistantChangeSet proposed = new AssistantChangeSet(UUID.randomUUID().toString(),
                new AssistantRequest(1L, 's1', 'Raise the fee', conversation.id), 'propose_class_fee', 'Change the fee',
                [], [], [], [], store.now)
        AssistantChangeSet elsewhere = changeSet(1L, 's1')
        store.addChangeSet(proposed)
        store.addChangeSet(elsewhere)

        // the conversation is dropped when the user has too many
        (1..AssistantConversationStore.MAX_CONVERSATIONS_PER_USER).each { int it ->
            store.now++
            saved(1L)
        }

        Assertions.assertNull(store.find(conversation.id, 1L))
        Assertions.assertNull(store.findChangeSet(proposed.id, 1L, 's1'))
        Assertions.assertEquals(AssistantChangeSet.Status.EXPIRED, proposed.status)
        Assertions.assertSame(elsewhere, store.findChangeSet(elsewhere.id, 1L, 's1'))
    }

    /**
     * Pen test P5: a change set proposed without a login session (a request with an API token) was confirmed by
     * another request without one. Without a session nothing matches (SST-264, F19).
     */
    @Test
    void withoutALoginSessionNoChangeSetMatches() {
        AssistantChangeSet sessionless = changeSet(1L, null)
        AssistantChangeSet own = changeSet(1L, 's1')
        store.addChangeSet(sessionless)
        store.addChangeSet(own)

        Assertions.assertNull(store.findChangeSet(sessionless.id, 1L, null))
        Assertions.assertNull(store.findChangeSet(sessionless.id, 1L, 's1'))
        Assertions.assertNull(store.findChangeSet(own.id, 1L, null))
        Assertions.assertSame(own, store.findChangeSet(own.id, 1L, 's1'))
    }

    private AssistantChangeSet changeSet(Long userId, String sessionId) {
        return new AssistantChangeSet(UUID.randomUUID().toString(), new AssistantRequest(userId, sessionId, 'Raise the fee'),
                'propose_class_fee', 'Change the fee', [], [], [], [], store.now)
    }
}
