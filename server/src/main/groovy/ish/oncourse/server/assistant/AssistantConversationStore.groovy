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

import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet

import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps onCourse Assistant conversations in memory on this server. A conversation belongs to the user who started it
 * and to their login session: it isn't found in another session of the user, so it lasts for one login session.
 * A new conversation is kept only after its first successful exchange. Conversations idle for too long are dropped,
 * each user keeps only their latest conversations, and each conversation keeps only its latest messages.
 * <p>
 * It also keeps the change sets the assistant proposed on review cards, the same way: each belongs to the user and
 * the login session it was proposed in, and expires with the session, when the user's conversations are cleared, when
 * its conversation is dropped, or when it is idle for too long. Only the change sets waiting for the user count
 * towards the user's limit; the others are dropped when the user's next change set comes, except the applied ones the
 * user may still undo, of which the user keeps their latest.
 */
@Singleton
@CompileStatic
class AssistantConversationStore {

    static final int MAX_MESSAGES = 40
    // all messages of a conversation together; the latest exchange is kept even if it is longer
    static final int MAX_CHARACTERS = 60_000
    static final int MAX_CONVERSATIONS_PER_USER = 5
    // a backstop for all users together
    static final int MAX_CONVERSATIONS = 1000
    static final long MAX_IDLE_MILLIS = TimeUnit.HOURS.toMillis(12)
    static final int MAX_CHANGE_SETS_PER_USER = 20
    // applied change sets the user may still undo
    static final int MAX_UNDOABLE_CHANGE_SETS_PER_USER = 20

    static class Conversation {

        final String id
        final Long userId
        // the login session the conversation was started in, null without one (an API token)
        final String sessionId
        // guarded by the store: the user's conversations were cleared while this one was in use
        private boolean cleared
        // guarded by the store: when the conversation was saved last, in the order of all saves
        private long savedOrder
        private final List<ModelMessage> messages = []
        // the cards under the assistant's replies that have any, by the reply itself: equal replies keep their own
        private final Map<ModelMessage, List<AssistantCard>> cards = new IdentityHashMap<>()
        private final AtomicBoolean sending = new AtomicBoolean()
        volatile long lastUsed

        Conversation(String id, Long userId, String sessionId, long now) {
            this.id = id
            this.userId = userId
            this.sessionId = sessionId
            this.lastUsed = now
        }

        /**
         * @return a copy of the messages, oldest first
         */
        synchronized List<ModelMessage> getMessages() {
            return new ArrayList<ModelMessage>(messages)
        }

        /**
         * Adds a user message and the assistant's reply, dropping the oldest exchanges over the limits,
         * so the conversation still starts with a user message.
         */
        synchronized void addExchange(ModelMessage user, ModelMessage assistant) {
            addExchange(user, assistant, [])
        }

        /**
         * Adds a user message and the assistant's reply with the cards under it, dropping the oldest exchanges over
         * the limits, so the conversation still starts with a user message.
         */
        synchronized void addExchange(ModelMessage user, ModelMessage assistant, List<AssistantCard> replyCards) {
            messages.add(user)
            messages.add(assistant)
            if (replyCards) {
                cards.put(assistant, Collections.unmodifiableList(new ArrayList<AssistantCard>(replyCards)))
            }
            while (messages.size() > MAX_MESSAGES || (messages.size() > 2 && characters() > MAX_CHARACTERS)) {
                cards.remove(messages.remove(0))
                cards.remove(messages.remove(0))
            }
        }

        /**
         * @return the cards under the message, one of {@link #getMessages}, empty if it has none
         */
        synchronized List<AssistantCard> cardsOf(ModelMessage message) {
            return cards.get(message) ?: Collections.<AssistantCard>emptyList()
        }

        /**
         * Marks a message of the conversation as waiting for the model's reply.
         *
         * @return false if another message of the conversation is waiting already
         */
        boolean startSending() {
            return sending.compareAndSet(false, true)
        }

        void finishSending() {
            sending.set(false)
        }

        private int characters() {
            int characters = 0
            for (ModelMessage message : messages) {
                characters += message.text.length()
            }
            return characters
        }
    }

    // guarded by this, so that the cap check and the insertion are atomic
    private final Map<String, Conversation> conversations = new HashMap<>()
    // guarded by this: the conversations still in use, kept or waiting for their reply, so that clearing a user's
    // conversations also marks the ones in a request; the garbage collector drops those no longer used.
    // Conversation must keep Object's identity equals and hashCode: equal-by-value conversations would replace each other
    private final Set<Conversation> inUse = Collections.newSetFromMap(new WeakHashMap<Conversation, Boolean>())
    // guarded by this: how many times conversations were saved, orders the saves within the same millisecond
    private long saves
    // guarded by this: the proposed change sets by id, oldest first
    private final Map<String, AssistantChangeSet> changeSets = new LinkedHashMap<>()
    // guarded by this: the change set applied last in each kept conversation, by conversation id, for "Undo that". Kept
    // while its conversation is, even once it can't be undone any more, so that the assistant can say why
    private final Map<String, AssistantChangeSet> latestApplied = new HashMap<>()

    /**
     * Returns the user's conversation with this id in this login session, or null when there is no id,
     * the conversation is gone, it belongs to someone else or to another login session.
     */
    synchronized Conversation find(String id, Long userId, String sessionId = null) {
        long now = currentTimeMillis()
        evictIdle(now)

        Conversation conversation = id ? conversations.get(id) : null
        if (conversation == null || conversation.userId != userId || conversation.sessionId != sessionId) {
            return null
        }
        conversation.lastUsed = now
        return conversation
    }

    /**
     * Returns the user's conversation in this login session that was saved last, the one with the user's latest
     * exchange, or null when the user has none kept. Only the user's own conversations of this session are looked at.
     */
    synchronized Conversation latest(Long userId, String sessionId = null) {
        evictIdle(currentTimeMillis())

        Conversation latest = null
        for (Conversation conversation : conversations.values()) {
            if (conversation.userId == userId && conversation.sessionId == sessionId
                    && (latest == null || conversation.savedOrder > latest.savedOrder)) {
                latest = conversation
            }
        }
        return latest
    }

    /**
     * Starts a new conversation of the user in this login session. It isn't kept until it is saved, so a conversation
     * whose first message failed never takes the place of other conversations.
     */
    synchronized Conversation start(Long userId, String sessionId = null) {
        Conversation conversation = new Conversation(UUID.randomUUID().toString(), userId, sessionId, currentTimeMillis())
        inUse.add(conversation)
        return conversation
    }

    /**
     * Keeps the conversation after a successful exchange, dropping the least recently used conversations
     * over the limits: the user's own first, so a user never drops other users' conversations unless the server
     * holds too many. A conversation started before the user's conversations were cleared isn't kept,
     * so a reply that arrives after logout doesn't bring it back.
     *
     * @return true if the conversation is kept
     */
    synchronized boolean save(Conversation conversation) {
        if (conversation.cleared) {
            return false
        }
        long now = currentTimeMillis()
        evictIdle(now)
        conversation.lastUsed = now
        conversation.savedOrder = ++saves
        if (!conversations.containsKey(conversation.id)) {
            evictOldestOverLimit(MAX_CONVERSATIONS_PER_USER) { Conversation it -> it.userId == conversation.userId }
            evictOldestOverLimit(MAX_CONVERSATIONS) { Conversation it -> true }
            conversations.put(conversation.id, conversation)
        }
        return true
    }

    /**
     * Drops all conversations of the user, including the ones still waiting for their first reply.
     */
    synchronized void clearForUser(Long userId) {
        conversations.values().removeIf { Conversation it -> it.userId == userId }
        dropChangeSets { AssistantChangeSet it -> it.userId == userId }
        latestApplied.values().removeIf { AssistantChangeSet it -> it.userId == userId }
        for (Iterator<Conversation> it = inUse.iterator(); it.hasNext();) {
            Conversation conversation = it.next()
            if (conversation.userId == userId) {
                conversation.cleared = true
                it.remove()
            }
        }
    }

    /**
     * @return ids of the users who have kept conversations or change sets
     */
    synchronized Set<Long> userIds() {
        Set<Long> users = conversations.values().collect { Conversation it -> it.userId } as Set<Long>
        users.addAll(changeSets.values().collect { AssistantChangeSet it -> it.userId })
        return users
    }

    /**
     * Keeps a change set the assistant proposed, dropping the user's oldest ones over the limit: they expire.
     */
    synchronized void addChangeSet(AssistantChangeSet changeSet) {
        long now = currentTimeMillis()
        evictIdle(now)
        add(changeSet, now)
    }

    /**
     * Keeps the change sets of a proposal in place of the ones it replaces, in one step under the store's lock, so
     * that no other request of the user's comes between the check and the change.
     * <p>
     * A proposal of more than one change set, the batches of a job, is refused, changing nothing, unless all of them
     * fit next to the user's change sets already waiting, across their conversations, other than the replaced ones
     * kept here: keeping them never drops one of the job's own batches. Otherwise the replaced ones are cancelled and
     * dropped first, then the new ones kept as {@link #addChangeSet} keeps one, which drops the user's oldest waiting
     * ones over the limit.
     *
     * @param replacing the change sets of the earlier proposal cards of the reply, which the new ones replace
     * @param adding the new change sets, in order
     * @return null if they were kept; if refused, how many of the user's change sets wait for them
     */
    synchronized Integer proposeChangeSets(Long userId, Collection<AssistantChangeSet> replacing, List<AssistantChangeSet> adding) {
        long now = currentTimeMillis()
        evictIdle(now)
        if (adding.size() > 1) {
            int waiting = changeSets.values().count { AssistantChangeSet it ->
                it.userId == userId && it.status == AssistantChangeSet.Status.PROPOSED &&
                        !replacing.any { AssistantChangeSet replaced -> replaced.is(it) }
            } as int
            if (waiting + adding.size() > MAX_CHANGE_SETS_PER_USER) {
                return waiting
            }
        }
        for (AssistantChangeSet replaced : replacing) {
            replaced.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.CANCELLED)
            changeSets.remove(replaced.id, replaced)
        }
        adding.each { AssistantChangeSet it -> add(it, now) }
        return null
    }

    private void add(AssistantChangeSet changeSet, long now) {
        // the user's decided ones: applied, cancelled, stale, expired or undone. One being applied stays: if it fails,
        // it waits for the user again and can be confirmed once more. So do the applied ones that may still be undone,
        // and one being undone
        changeSets.values().removeIf { AssistantChangeSet it -> it.userId == changeSet.userId && it.decided && !it.keptForUndo }
        List<AssistantChangeSet> undoable = changeSets.values()
                .findAll { AssistantChangeSet it -> it.userId == changeSet.userId && it.undoable }
                .sort { AssistantChangeSet it -> lastUsed(it) }
        for (int i = 0; i < undoable.size() - MAX_UNDOABLE_CHANGE_SETS_PER_USER; i++) {
            undoable[i].expire()
            changeSets.remove(undoable[i].id)
        }
        List<AssistantChangeSet> waiting = changeSets.values()
                .findAll { AssistantChangeSet it -> it.userId == changeSet.userId && it.status == AssistantChangeSet.Status.PROPOSED }
                .sort { AssistantChangeSet it -> lastUsed(it) }
        for (int i = 0; i <= waiting.size() - MAX_CHANGE_SETS_PER_USER; i++) {
            waiting[i].expire()
            changeSets.remove(waiting[i].id)
        }
        changeSet.lastUsed = now
        changeSets.put(changeSet.id, changeSet)
    }

    /**
     * Drops a change set that is never shown or was replaced, so that it can't be confirmed.
     */
    synchronized void removeChangeSet(AssistantChangeSet changeSet) {
        changeSets.remove(changeSet.id, changeSet)
    }

    /**
     * Returns the user's change set with this id in this login session, or null when it is gone (expired), it belongs
     * to someone else or to another login session. Without a login session, e.g. a request with an API token, nothing
     * matches: one token's change set is never confirmed by another (SST-264, F19).
     */
    synchronized AssistantChangeSet findChangeSet(String id, Long userId, String sessionId) {
        long now = currentTimeMillis()
        evictIdle(now)
        AssistantChangeSet changeSet = id ? changeSets.get(id) : null
        if (changeSet == null || changeSet.userId != userId || sessionId == null || changeSet.sessionId != sessionId) {
            return null
        }
        changeSet.lastUsed = now
        return changeSet
    }

    /**
     * Notes the change set as the latest one applied in its conversation, if the conversation is kept.
     */
    synchronized void applied(AssistantChangeSet changeSet) {
        if (changeSet.conversationId != null && conversations.containsKey(changeSet.conversationId)) {
            latestApplied.put(changeSet.conversationId, changeSet)
        }
    }

    /**
     * Returns the change set applied last in the user's conversation in this login session, whatever it is now, e.g.
     * undone or no longer undoable; null if none was applied in it, or it isn't the user's conversation of this login
     * session. Without a login session nothing matches, as for {@link #findChangeSet}.
     */
    synchronized AssistantChangeSet latestApplied(String conversationId, Long userId, String sessionId) {
        AssistantChangeSet changeSet = conversationId ? latestApplied.get(conversationId) : null
        if (changeSet == null || changeSet.userId != userId || sessionId == null || changeSet.sessionId != sessionId) {
            return null
        }
        return changeSet
    }

    synchronized int changeSetCount(Long userId) {
        return changeSets.values().count { AssistantChangeSet it -> it.userId == userId } as int
    }

    synchronized int size() {
        return conversations.size()
    }

    synchronized int size(Long userId) {
        return conversations.values().count { Conversation it -> it.userId == userId } as int
    }

    protected long currentTimeMillis() {
        return System.currentTimeMillis()
    }

    private void evictIdle(long now) {
        List<Conversation> idle = conversations.values().findAll { Conversation it -> now - it.lastUsed > MAX_IDLE_MILLIS }.toList()
        idle.each { Conversation it -> remove(it) }
        dropChangeSets { AssistantChangeSet it -> now - lastUsed(it) > MAX_IDLE_MILLIS }
    }

    /**
     * @return when the change set was used last: proposed or looked up, or its conversation, while kept, was used
     * (e.g. the user went on talking with the card on screen)
     */
    private long lastUsed(AssistantChangeSet changeSet) {
        Conversation conversation = changeSet.conversationId ? conversations.get(changeSet.conversationId) : null
        return conversation == null ? changeSet.lastUsed : Math.max(changeSet.lastUsed, conversation.lastUsed)
    }

    /**
     * Drops the conversation and the change sets proposed in it.
     */
    private void remove(Conversation conversation) {
        conversations.remove(conversation.id)
        latestApplied.remove(conversation.id)
        dropChangeSets { AssistantChangeSet it -> it.conversationId == conversation.id }
    }

    /**
     * Drops the matching change sets: those still waiting for the user expire, and the applied ones can't be undone.
     */
    private void dropChangeSets(Closure<Boolean> matching) {
        changeSets.values().removeIf { AssistantChangeSet it ->
            if (!matching.call(it)) {
                return false
            }
            it.expire()
            return true
        }
    }

    /**
     * Drops the least recently used of the matching conversations until there is room for one more.
     */
    private void evictOldestOverLimit(int limit, Closure<Boolean> matching) {
        List<Conversation> candidates = conversations.values().findAll(matching).sort { Conversation it -> it.lastUsed }
        for (int i = 0; i <= candidates.size() - limit; i++) {
            remove(candidates[i])
        }
    }
}
