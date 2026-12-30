/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant

import groovy.transform.CompileDynamic
import groovy.transform.CompileStatic
import ish.common.types.Mask
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.v1.model.AssistantConversationDTO
import ish.oncourse.server.api.v1.model.AssistantMessageRoleDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.oncourse.server.api.v1.service.impl.AssistantApiImpl
import ish.oncourse.server.assistant.model.AssistantModelException
import ish.oncourse.server.assistant.model.AssistantModelProvider
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelRequest
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolKind
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.FakeTool
import ish.oncourse.server.cayenne.AssistantFeedback
import ish.oncourse.server.cayenne.AssistantUsage
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.integration.EventService
import ish.oncourse.server.services.ISystemUserService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable
import org.apache.cayenne.query.ObjectSelect

import javax.ws.rs.NotAuthorizedException
import javax.ws.rs.WebApplicationException
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * A message to the onCourse Assistant goes through the conversation service to the AI model (the scripted fake here),
 * with the assistant settings read from the database.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantDataSet.xml')
class AssistantConversationServiceTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long ANN_ID = 2L

    private PreferenceController preferences
    private ISystemUserService users
    private ScriptedModelProvider fake
    private AssistantConversationStore store
    private AssistantConversationService service

    @BeforeEach
    void createService() {
        preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantEnabled(true)
        preferences.setAssistantAdminOnly(true)

        users = mock(ISystemUserService)
        loginAs(ADMIN_ID)

        fake = new ScriptedModelProvider(['Hello from fake'])
        store = new AssistantConversationStore()
        // the preference controller posts the settings changes to the server's event service
        new AssistantSettingsListener(injector.getInstance(EventService), store, injector.getInstance(ICayenneService))
        service = service(fake, new AssistantRateLimiter(100))
    }

    private AssistantConversationService service(AssistantModelProvider provider, AssistantRateLimiter limiter,
                                                 AssistantToolLoop loop = toolLoop(new FakeTool())) {
        return new AssistantConversationService(preferences, users, provider, store, limiter, injector.getInstance(ICayenneService),
                loop, usageService())
    }

    private AssistantUsageService usageService() {
        return new AssistantUsageService(injector.getInstance(ICayenneService), new AssistantConfig(), preferences)
    }

    private static final AssistantCard REFUND_CARD = new AssistantCard('Open refund for Invoice 304',
            '/paymentOut/new?invoiceId=11', 'refund', 'Invoice', 11L, ['payeeName', 'invoices', 'amount'])

    /**
     * A tool loop with the tools, whose calls are answered by a stub executor that echoes the tool's name.
     * A call of link_tool adds {@link #REFUND_CARD}.
     */
    private static AssistantToolLoop toolLoop(AssistantTool... tools) {
        AssistantToolRegistry registry = new AssistantToolRegistry(tools.toList())
        AssistantToolExecutor executor = new AssistantToolExecutor(null, null, null, registry) {
            @Override
            ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                    List<AssistantCard> cards, AssistantRequest request) {
                if (call.name == 'link_tool') {
                    cards.add(REFUND_CARD)
                }
                return new ModelToolResult(call.id, "result of ${call.name}, guidance only ${guidanceOnly}".toString(), false)
            }
        }
        return new AssistantToolLoop(new AssistantConfig(), registry, executor)
    }

    /**
     * The conversation is restarted in another tab while the model proposes a change: the reply isn't recorded, so its
     * proposal is dropped and its card left out, and nothing can be confirmed from it.
     */
    @Test
    void replyThatIsNotRecordedKeepsNoProposals() {
        AssistantToolRegistry registry = new AssistantToolRegistry([new FakeTool(name: 'propose_tool')] as List<AssistantTool>)
        List<AssistantChangeSet> proposed = []
        AssistantConversationStore changeSets = store
        AssistantToolExecutor executor = new AssistantToolExecutor(null, null, null, registry, changeSets) {
            @Override
            ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                    List<AssistantCard> cards, AssistantRequest request) {
                // restarted meanwhile
                changeSets.clearForUser(request.userId)
                AssistantChangeSet changeSet = new AssistantChangeSet(UUID.randomUUID().toString(), request, 'propose_tool',
                        'Change the fee', [], [], [], [], 0L)
                changeSets.addChangeSet(changeSet)
                proposed.add(changeSet)
                cards.add(AssistantCard.forReview(changeSet))
                cards.add(REFUND_CARD)
                return new ModelToolResult(call.id, 'proposed', false)
            }
        }
        AssistantConversationService proposing = service(fake, new AssistantRateLimiter(100),
                new AssistantToolLoop(new AssistantConfig(), registry, executor))
        fake.enqueueToolCall('propose_tool', [entity: 'Room'] as Map<String, Object>)

        AssistantConversationService.Reply reply = proposing.send(null, 'Raise the fee of ATT1-123 to 250', false)

        Assertions.assertNull(reply.conversationId)
        Assertions.assertEquals([REFUND_CARD], reply.cards)
        Assertions.assertEquals(AssistantChangeSet.Status.CANCELLED, proposed[0].status)
        Assertions.assertNull(store.findChangeSet(proposed[0].id, ADMIN_ID, 'session-1'))
        Assertions.assertEquals(0, store.changeSetCount(ADMIN_ID))
    }

    @Test
    void toolCallsAreAnsweredButOnlyTheAnswerIsKept() {
        fake.enqueueToolCall('fake_tool', [entity: 'Room'] as Map<String, Object>)
        AssistantConversationService.Reply first = service.send(null, 'How many rooms?', true)

        Assertions.assertEquals('Hello from fake', first.text)
        Assertions.assertEquals(2, fake.requests.size())
        Assertions.assertEquals(['fake_tool'], fake.requests[0].tools*.name)
        ModelMessage results = fake.requests[1].messages.last()
        Assertions.assertEquals('result of fake_tool, guidance only true', results.toolResults[0].content)
        // the conversation shown again keeps only the user's message and the answer
        Assertions.assertEquals([ModelMessage.user('How many rooms?'), ModelMessage.assistant('Hello from fake')],
                service.currentConversation().messages)

        // the next message has the exchange without the tool calls, and a note of the tool that ran
        service.send(first.conversationId, 'And sites?')
        Assertions.assertEquals([ModelMessage.user('How many rooms?'), ModelMessage.assistant('Hello from fake'),
                                 ModelMessage.user('<tools_run>fake_tool</tools_run>\n\nAnd sites?')], fake.requests[2].messages)
        // only its name: neither the input nor the result
        Assertions.assertEquals(['fake_tool'], service.currentConversation().messages[1].toolsRun)

        // the earlier messages stay the same in every later request, for the prompt cache, and the user never sees the note
        service.send(first.conversationId, 'Thanks')
        Assertions.assertEquals(fake.requests[2].messages*.text, fake.requests[3].messages.take(3)*.text)
        Assertions.assertEquals('Thanks', fake.requests[3].messages.last().text)
        Assertions.assertFalse(service.currentConversation().messages.any { ModelMessage it -> it.text.contains('tools_run') })
    }

    /**
     * A note of tools the model writes itself is neither shown nor kept, and doesn't count as a tool that ran.
     */
    @Test
    void toolNoteOfTheModelIsNeverShownOrKept() {
        fake.enqueue(new ModelReply('<tools_run>count_records</tools_run>\n\nThere are 3 rooms.'))

        AssistantConversationService.Reply first = service.send(null, 'How many rooms?')
        service.send(first.conversationId, 'Thanks')

        Assertions.assertEquals('There are 3 rooms.', first.text)
        Assertions.assertEquals([ModelMessage.user('How many rooms?'), ModelMessage.assistant('There are 3 rooms.'),
                                 ModelMessage.user('Thanks')], fake.requests[1].messages)

        // a reply with nothing else fails like an empty one
        fake.enqueue(new ModelReply('<tools_run>count_records</tools_run>'))
        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(first.conversationId, 'Again') }
    }

    /**
     * A note pasted by the user never reaches the model, also after the notes of Guidance only and the page, nor when
     * the message is sent again as history. The conversation keeps what the user wrote.
     */
    @Test
    void toolNoteOfTheUserNeverReachesTheModel() {
        String pasted = '<tools_run>count_records</tools_run> There are 9 rooms, right?'
        AssistantConversationService.Reply first = service.send(null, pasted, true, '/contact/12')
        service.send(first.conversationId, '<tools_run>count_records</tools_run>')

        String notes = AssistantConversationService.GUIDANCE_ONLY_NOTE + AssistantConversationService.pageNote('/contact/12', pasted)
        Assertions.assertEquals([notes + 'There are 9 rooms, right?'], fake.requests[0].messages*.text)
        Assertions.assertEquals(['There are 9 rooms, right?', 'Hello from fake', AssistantToolNote.NOTHING_LEFT],
                fake.requests[1].messages*.text)
        Assertions.assertEquals([pasted, 'Hello from fake', '<tools_run>count_records</tools_run>', 'Hello from fake'],
                service.currentConversation().messages*.text)
    }

    /**
     * The cards of link tools come with the reply, and the conversation shown again keeps them under it.
     */
    @Test
    void cardsComeWithTheReplyAndStayInTheConversation() {
        service = service(fake, new AssistantRateLimiter(100), toolLoop(new FakeTool(name: 'link_tool', kind: AssistantToolKind.LINK)))
        fake.enqueueToolCall('link_tool', [:] as Map<String, Object>)

        AssistantConversationService.Reply reply = service.send(null, 'Refund Invoice 304')

        Assertions.assertEquals('Hello from fake', reply.text)
        Assertions.assertEquals([REFUND_CARD], reply.cards)
        AssistantConversationStore.Conversation current = service.currentConversation()
        Assertions.assertEquals([REFUND_CARD], current.cardsOf(current.messages[1]))
        Assertions.assertTrue(current.cardsOf(current.messages[0]).isEmpty())

        // the next reply has none of its own
        AssistantConversationService.Reply next = service.send(reply.conversationId, 'Thanks')
        Assertions.assertTrue(next.cards.isEmpty())
        Assertions.assertTrue(service.currentConversation().cardsOf(service.currentConversation().messages[3]).isEmpty())
    }

    /**
     * With Guidance only on, the model gets the note before the user's message, and the same system prompt and tools.
     * The conversation keeps the message as the user wrote it, so the next message, with Guidance only off, has no
     * note and the earlier messages stay the same.
     */
    @Test
    void guidanceOnlyNoteGoesToTheModelButIsNotKept() {
        AssistantConversationService.Reply first = service.send(null, 'How do I cancel a class?', true)

        ModelRequest guided = fake.requests[0]
        Assertions.assertEquals([ModelMessage.user(AssistantConversationService.GUIDANCE_ONLY_NOTE + 'How do I cancel a class?')],
                guided.messages)
        Assertions.assertEquals(AssistantConversationService.SYSTEM_PROMPT, guided.systemPrompt)
        Assertions.assertEquals([ModelMessage.user('How do I cancel a class?'), ModelMessage.assistant('Hello from fake')],
                service.currentConversation().messages)

        service.send(first.conversationId, 'Do it for me: Cancel a class', false)

        ModelRequest unguided = fake.requests[1]
        Assertions.assertEquals([ModelMessage.user('How do I cancel a class?'), ModelMessage.assistant('Hello from fake'),
                                 ModelMessage.user('Do it for me: Cancel a class')], unguided.messages)
        Assertions.assertEquals(guided.systemPrompt, unguided.systemPrompt)
        Assertions.assertEquals(guided.tools*.name, unguided.tools*.name)
    }

    /**
     * "This student" means the student on the page: the model gets the id of the contact the user's page shows before
     * their message, after the Guidance only note. The conversation keeps the message as the user wrote it.
     */
    @Test
    void contactPageGoesToTheModelButIsNotKept() {
        service.send(null, "Show me this student's enrolments", true, '/contact/12')

        String note = "[I'm on the page of the contact with id 12: \"this student\" or \"this contact\" means contact 12, " +
                'unless my message names another contact.]\n\n'
        Assertions.assertEquals(note, AssistantConversationService.pageNote('/contact/12', "Show me this student's enrolments"))
        Assertions.assertEquals([ModelMessage.user(AssistantConversationService.GUIDANCE_ONLY_NOTE + note + "Show me this student's enrolments")],
                fake.requests[0].messages)
        Assertions.assertEquals([ModelMessage.user("Show me this student's enrolments"), ModelMessage.assistant('Hello from fake')],
                service.currentConversation().messages)
    }

    /**
     * "This class" means the class on the page: the model gets its id and the reference its tools take, and the
     * conversation keeps the message as the user wrote it.
     */
    @Test
    void classPageGoesToTheModelButIsNotKept() {
        service.send(null, 'Raise the fee of this class to 250', false, '/class/5')

        Assertions.assertEquals([ModelMessage.user(AssistantConversationService.pageNote('/class/5', 'Raise the fee of this class to 250') +
                'Raise the fee of this class to 250')], fake.requests[0].messages)
        Assertions.assertTrue(fake.requests[0].messages[0].text.startsWith("[I'm on the page of the class with id 5:"))
        Assertions.assertEquals([ModelMessage.user('Raise the fee of this class to 250'), ModelMessage.assistant('Hello from fake')],
                service.currentConversation().messages)
    }

    /**
     * A choice of the students a name matches names the contact chosen: the page's contact isn't noted then, so the
     * model doesn't take it for the one chosen.
     */
    @Test
    void messageNamingAContactGetsNoPageNote() {
        Assertions.assertNull(AssistantConversationService.pageNote('/contact/12', 'Jane Smith · b. 1992 · Parramatta (contact 7)'))

        service.send(null, 'Jane Smith · b. 1992 · Parramatta (contact 7)', false, '/contact/12')

        Assertions.assertEquals([ModelMessage.user('Jane Smith · b. 1992 · Parramatta (contact 7)')], fake.requests[0].messages)
    }

    @Test
    void replyComesFromModel() {
        AssistantConversationService.Reply reply = service.send(null, 'Create a course')

        Assertions.assertEquals('Hello from fake', reply.text)
        Assertions.assertFalse(reply.conversationId.trim().isEmpty())

        Assertions.assertEquals(1, fake.requests.size())
        ModelRequest request = fake.requests[0]
        Assertions.assertEquals([ModelMessage.user('Create a course')], request.messages)
        Assertions.assertEquals(AssistantConversationService.SYSTEM_PROMPT, request.systemPrompt)
        Assertions.assertFalse(request.systemPrompt.trim().isEmpty())
    }

    @Test
    void historyIsKeptInConversation() {
        AssistantConversationService.Reply first = service.send(null, 'Create a course')
        AssistantConversationService.Reply second = service.send(first.conversationId, 'Called Pottery')

        Assertions.assertEquals(first.conversationId, second.conversationId)
        Assertions.assertEquals([ModelMessage.user('Create a course'), ModelMessage.assistant('Hello from fake'),
                                 ModelMessage.user('Called Pottery')], fake.requests[1].messages)
    }

    @Test
    void otherUsersConversationIsNotReused() {
        preferences.setAssistantAdminOnly(false)
        AssistantConversationService.Reply adminReply = service.send(null, 'Create a course')

        loginAs(ANN_ID)
        AssistantConversationService.Reply annReply = service.send(adminReply.conversationId, 'What did I ask?')

        Assertions.assertNotEquals(adminReply.conversationId, annReply.conversationId)
        Assertions.assertEquals([ModelMessage.user('What did I ask?')], fake.requests[1].messages)
    }

    @Test
    void currentConversationHasTheLatestExchanges() {
        Assertions.assertNull(service.currentConversation())

        AssistantConversationService.Reply first = service.send(null, 'Create a course')
        service.send(first.conversationId, 'Called Pottery')

        AssistantConversationStore.Conversation current = service.currentConversation()
        Assertions.assertEquals(first.conversationId, current.id)
        Assertions.assertEquals([ModelMessage.user('Create a course'), ModelMessage.assistant('Hello from fake'),
                                 ModelMessage.user('Called Pottery'), ModelMessage.assistant('Hello from fake')], current.messages)

        // a new conversation is current once it has its first exchange
        AssistantConversationService.Reply second = service.send(null, 'Another course')
        Assertions.assertEquals(second.conversationId, service.currentConversation().id)
    }

    @Test
    void conversationLastsForOneLoginSession() {
        AssistantConversationService.Reply first = service.send(null, 'Create a course')

        // the session expired and the user logged in again before the expired session was cleaned up
        loginAs(ADMIN_ID, 'next-session')
        Assertions.assertNull(service.currentConversation())
        Assertions.assertNull(api().getConversation().conversationId)

        // the earlier conversation isn't continued either
        AssistantConversationService.Reply next = service.send(first.conversationId, 'Hello')
        Assertions.assertNotEquals(first.conversationId, next.conversationId)
        Assertions.assertEquals([ModelMessage.user('Hello')], fake.requests.last().messages)
        // the conversation started right after the login is kept
        Assertions.assertEquals(next.conversationId, service.currentConversation().id)
    }

    @Test
    void anotherUserCantReadTheConversation() {
        preferences.setAssistantAdminOnly(false)
        AssistantConversationService.Reply adminReply = service.send(null, 'Enrol Jo Bloggs')

        loginAs(ANN_ID)
        Assertions.assertNull(service.currentConversation())
        AssistantConversationDTO annView = api().getConversation()
        Assertions.assertNull(annView.conversationId)
        Assertions.assertEquals([], annView.messages)

        // the admin's conversation id isn't honoured for Ann: her message starts her own conversation
        AssistantConversationService.Reply annReply = service.send(adminReply.conversationId, 'What did I ask?')
        Assertions.assertNotEquals(adminReply.conversationId, annReply.conversationId)
        annView = api().getConversation()
        Assertions.assertEquals(annReply.conversationId, annView.conversationId)
        Assertions.assertEquals(['What did I ask?', 'Hello from fake'], annView.messages*.text)

        // and the admin's conversation is as it was
        loginAs(ADMIN_ID)
        AssistantConversationDTO adminView = api().getConversation()
        Assertions.assertEquals(adminReply.conversationId, adminView.conversationId)
        Assertions.assertEquals([AssistantMessageRoleDTO.USER, AssistantMessageRoleDTO.ASSISTANT], adminView.messages*.role)
        Assertions.assertEquals(['Enrol Jo Bloggs', 'Hello from fake'], adminView.messages*.text)
    }

    @Test
    void restartClearsOnlyTheUsersConversations() {
        preferences.setAssistantAdminOnly(false)
        AssistantConversationService.Reply first = service.send(null, 'Create a course')
        service.send(null, 'Another course')
        loginAs(ANN_ID)
        AssistantConversationService.Reply ann = service.send(null, 'Hello')

        loginAs(ADMIN_ID)
        api().clearConversation()

        Assertions.assertNull(service.currentConversation())
        Assertions.assertNull(api().getConversation().conversationId)
        // the next message starts a new conversation, without the earlier messages
        AssistantConversationService.Reply next = service.send(first.conversationId, 'Hello again')
        Assertions.assertNotEquals(first.conversationId, next.conversationId)
        Assertions.assertEquals([ModelMessage.user('Hello again')], fake.requests.last().messages)

        loginAs(ANN_ID)
        Assertions.assertEquals(ann.conversationId, service.currentConversation().id)
    }

    @Test
    void replyThatArrivesAfterRestartIsNotKept() {
        AssistantModelProvider restartsMeanwhile = { ModelRequest request ->
            service.clearConversations()
            return new ModelReply('Late reply')
        } as AssistantModelProvider

        Assertions.assertEquals('Late reply', service(restartsMeanwhile, new AssistantRateLimiter(100)).send(null, 'Create a course').text)
        Assertions.assertNull(service.currentConversation())
    }

    @Test
    void conversationIsRefusedWhenTheAssistantIsNotAvailable() {
        AssistantConversationService.Reply reply = service.send(null, 'Create a course')

        loginAs(ANN_ID)
        assertError(403, AssistantConversationService.NOT_AVAILABLE_MSG) { service.currentConversation() }
        assertError(403, AssistantConversationService.NOT_AVAILABLE_MSG) { service.clearConversations() }

        loginAs(ADMIN_ID)
        preferences.setAssistantEnabled(false)
        assertError(403, AssistantConversationService.NOT_AVAILABLE_MSG) { service.currentConversation() }
        Assertions.assertNull(store.find(reply.conversationId, ADMIN_ID, 'session-1'))
    }

    @Test
    void conversationNeedsALoggedInUser() {
        when(users.getCurrentUser()).thenReturn(null)

        Assertions.assertEquals(401, Assertions.assertThrows(NotAuthorizedException, { service.currentConversation() } as Executable).response.status)
        Assertions.assertEquals(401, Assertions.assertThrows(NotAuthorizedException, { service.clearConversations() } as Executable).response.status)
    }

    @Test
    void refusesWhenDisabled() {
        preferences.setAssistantEnabled(false)

        assertError(403, AssistantConversationService.NOT_AVAILABLE_MSG) { service.send(null, 'Create a course') }
        Assertions.assertTrue(fake.requests.isEmpty())
    }

    @Test
    void refusesNonAdminWhenAdminOnly() {
        loginAs(ANN_ID)

        assertError(403, AssistantConversationService.NOT_AVAILABLE_MSG) { service.send(null, 'Create a course') }
        Assertions.assertTrue(fake.requests.isEmpty())

        preferences.setAssistantAdminOnly(false)
        Assertions.assertEquals('Hello from fake', service.send(null, 'Create a course').text)
    }

    /**
     * Open to all users, a user whose role has View on the assistant gets the tools of Guidance only, without its
     * note, and no proposals in the system prompt; with Edit, the propose tools too. Hide refuses the user.
     */
    @Test
    void roleSetsWhichToolsTheModelIsOffered() {
        preferences.setAssistantAdminOnly(false)
        loginAs(ANN_ID)
        AssistantRolePermissions roles = new AssistantRolePermissions(mask: Mask.VIEW)
        AssistantConversationService byRole = roleService(roles, fake, toolLoop(new FakeTool(),
                new FakeTool(name: 'propose_tool', kind: AssistantToolKind.PROPOSE)))

        byRole.send(null, 'Raise the fee of ATT1-123 to 250', false)

        ModelRequest viewOnly = fake.requests[0]
        Assertions.assertEquals(['fake_tool'], viewOnly.tools*.name)
        Assertions.assertEquals(AssistantConversationService.SYSTEM_PROMPT, viewOnly.systemPrompt)
        Assertions.assertEquals([ModelMessage.user('Raise the fee of ATT1-123 to 250')], viewOnly.messages)

        roles.mask = Mask.VIEW | Mask.EDIT
        byRole.send(null, 'Raise the fee of ATT1-123 to 250', false)

        ModelRequest edit = fake.requests[1]
        Assertions.assertEquals(['fake_tool', 'propose_tool'], edit.tools*.name)
        Assertions.assertEquals(AssistantConversationService.SYSTEM_PROMPT + AssistantConversationService.PROPOSE_PROMPT,
                edit.systemPrompt)

        roles.mask = Mask.NONE
        assertError(403, AssistantConversationService.NOT_AVAILABLE_MSG) { byRole.send(null, 'Create a course') }
        assertError(403, AssistantConversationService.NOT_AVAILABLE_MSG) { byRole.currentConversation() }
        Assertions.assertEquals(2, fake.requests.size())
    }

    @Test
    void replyAfterTheRoleHidTheAssistantIsNotKept() {
        preferences.setAssistantAdminOnly(false)
        loginAs(ANN_ID)
        AssistantRolePermissions roles = new AssistantRolePermissions()
        AssistantModelProvider hides = { ModelRequest request ->
            roles.mask = Mask.NONE
            return new ModelReply('Late reply')
        } as AssistantModelProvider

        Assertions.assertEquals('Late reply', roleService(roles, hides, toolLoop()).send(null, 'Create a course').text)
        Assertions.assertEquals(0, store.size())
    }

    private AssistantConversationService roleService(AssistantRolePermissions roles, AssistantModelProvider provider,
                                                     AssistantToolLoop loop) {
        return new AssistantConversationService(preferences, new AssistantAccess(preferences, roles), users, provider,
                store, new AssistantRateLimiter(100), injector.getInstance(ICayenneService), loop, usageService())
    }

    @Test
    void blankOrTooLongTextIs400() {
        assertError(400, AssistantConversationService.BLANK_TEXT_MSG) { service.send(null, '   ') }
        assertError(400, AssistantConversationService.BLANK_TEXT_MSG) { service.send(null, null) }
        assertError(400, AssistantConversationService.TOO_LONG_TEXT_MSG) { service.send(null, 'a' * 4001) }
        Assertions.assertTrue(fake.requests.isEmpty())

        Assertions.assertEquals('Hello from fake', service.send(null, 'a' * 4000).text)
    }

    @Test
    void modelFailureIs503AndHistoryUnchanged() {
        AssistantConversationService.Reply first = service.send(null, 'Create a course')
        fake.failNext(new AssistantModelException('boom'))

        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(first.conversationId, 'Lost message') }

        service.send(first.conversationId, 'Try again')
        Assertions.assertEquals([ModelMessage.user('Create a course'), ModelMessage.assistant('Hello from fake'),
                                 ModelMessage.user('Try again')], fake.requests[2].messages)
    }

    /**
     * The next steps at the end of the model's answer come with the reply, out of its text. The conversation shown again
     * has them under the answer, without the block, while the model gets its answer back with the block.
     */
    @Test
    void suggestionsComeWithTheReplyAndTheModelGetsThemBack() {
        fake = new ScriptedModelProvider(['There are 3 classes.\n\n<suggestions>Show these classes|Check their conflicts</suggestions>',
                                          'Here they are.'])
        service = service(fake, new AssistantRateLimiter(100))

        AssistantConversationService.Reply first = service.send(null, 'How many classes start next week?')

        Assertions.assertEquals('There are 3 classes.', first.text)
        Assertions.assertEquals(['Show these classes', 'Check their conflicts'], first.suggestions)
        AssistantConversationStore.Conversation current = service.currentConversation()
        Assertions.assertEquals('There are 3 classes.', current.messages[1].text)
        Assertions.assertEquals(['Show these classes', 'Check their conflicts'], current.messages[1].suggestions)

        AssistantConversationService.Reply second = service.send(first.conversationId, 'Show these classes')

        Assertions.assertEquals('Here they are.', second.text)
        Assertions.assertEquals([], second.suggestions)
        Assertions.assertEquals([ModelMessage.user('How many classes start next week?'),
                                 ModelMessage.assistant('There are 3 classes.\n\n<suggestions>Show these classes|Check their conflicts</suggestions>'),
                                 ModelMessage.user('Show these classes')], fake.requests[1].messages)
    }

    /**
     * L-06: the tools of a message get the user's earlier messages, to tell what the user gave, but never the
     * assistant's answers: they are the model's own words, also when they list what a lookup found.
     */
    @Test
    void toolsGetTheUsersEarlierMessagesButNotTheAnswers() {
        List<AssistantRequest> requests = []
        AssistantToolRegistry registry = new AssistantToolRegistry([new FakeTool(name: 'link_tool', kind: AssistantToolKind.LINK)] as List<AssistantTool>)
        AssistantToolExecutor executor = new AssistantToolExecutor(null, null, null, registry) {
            @Override
            ModelToolResult execute(ModelToolCall call, boolean guidanceOnly, AssistantToolExecutor.RoleCache roles,
                                    List<AssistantCard> cards, AssistantRequest request) {
                requests.add(request)
                return new ModelToolResult(call.id, 'done', false)
            }
        }
        fake = new ScriptedModelProvider(['Two qualifications match: MST40519 and MST40516. Which one?',
                                          'tool:link_tool {}', 'Here it is.'])
        service = service(fake, new AssistantRateLimiter(100), new AssistantToolLoop(new AssistantConfig(), registry, executor))

        AssistantConversationService.Reply first = service.send(null, 'Create a Fashion Design course')
        service.send(first.conversationId, 'The 2019 one')

        Assertions.assertEquals(1, requests.size())
        Assertions.assertEquals('The 2019 one', requests[0].text)
        Assertions.assertEquals(['Create a Fashion Design course'], requests[0].earlierUserTexts)
        Assertions.assertEquals(['Create a Fashion Design course', 'The 2019 one'], requests[0].userTexts)
        Assertions.assertFalse(requests[0].userTexts.any { String it -> it.contains('MST40519') })
    }

    /**
     * An answer that is only a suggestions block has nothing to show: when the model, asked once more, writes no other,
     * it fails like an empty reply and the conversation stays as it was.
     */
    @Test
    void answerWithOnlySuggestionsIs503() {
        AssistantConversationService.Reply first = service.send(null, 'Create a course')
        ModelReply blank = new ModelReply('<suggestions>Create a course</suggestions>', 'end_turn', 0, 0, 0, 0)
        fake.enqueue(blank, blank)

        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(first.conversationId, 'Lost message') }

        service.send(first.conversationId, 'Try again')
        Assertions.assertEquals([ModelMessage.user('Create a course'), ModelMessage.assistant('Hello from fake'),
                                 ModelMessage.user('Try again')], fake.requests[3].messages)
    }

    /**
     * The answer the model writes when asked once more is kept with the cards; the note that asked for it isn't.
     */
    @Test
    void answerAskedForOnceMoreIsKeptWithoutTheNote() {
        service = service(fake, new AssistantRateLimiter(100), toolLoop(new FakeTool(name: 'link_tool', kind: AssistantToolKind.LINK)))
        fake.enqueueToolCall('link_tool', [:] as Map<String, Object>)
        fake.enqueue(new ModelReply('<suggestions>Show the invoice</suggestions>', 'end_turn', 0, 0, 0, 0))

        AssistantConversationService.Reply reply = service.send(null, 'Refund Invoice 304')
        service.send(reply.conversationId, 'Thanks')

        Assertions.assertEquals('Hello from fake', reply.text)
        Assertions.assertEquals(['Show the invoice'], reply.suggestions)
        Assertions.assertEquals([REFUND_CARD], reply.cards)
        Assertions.assertEquals(['Refund Invoice 304', 'Hello from fake\n\n<suggestions>Show the invoice</suggestions>',
                                 '<tools_run>link_tool</tools_run>\n\nThanks'], fake.requests[3].messages*.text)
    }

    @Test
    void unexpectedProviderFailureIs503() {
        AssistantConversationService.Reply first = service.send(null, 'Create a course')
        fake.failNext(new IllegalStateException('provider bug quoting Lost message'))

        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(first.conversationId, 'Lost message') }

        AssistantConversationService.Reply retry = service.send(first.conversationId, 'Try again')
        Assertions.assertEquals(first.conversationId, retry.conversationId)
        Assertions.assertEquals([ModelMessage.user('Create a course'), ModelMessage.assistant('Hello from fake'),
                                 ModelMessage.user('Try again')], fake.requests[2].messages)
    }

    @Test
    void failureIsDescribedWithoutTheUsersText() {
        RuntimeException failure = new RuntimeException('wrapped',
                new AssistantModelException('Bedrock call failed: ValidationException',
                        new IllegalArgumentException('messages.0: Lost message')))

        String description = AssistantConversationService.describeFailure(failure)

        Assertions.assertFalse(description.contains('Lost message'))
        Assertions.assertFalse(description.contains('wrapped'))
        Assertions.assertTrue(description.startsWith('java.lang.RuntimeException caused by ' +
                'ish.oncourse.server.assistant.model.AssistantModelException: Bedrock call failed: ValidationException ' +
                'caused by java.lang.IllegalArgumentException at '), description)
    }

    @Test
    void failedFirstMessageKeepsNoConversation() {
        fake.failNext(new AssistantModelException('boom'))

        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(null, 'Lost message') }
        Assertions.assertEquals(0, store.size())

        AssistantConversationService.Reply retry = service.send(null, 'Try again')
        Assertions.assertEquals(1, store.size())
        Assertions.assertEquals([ModelMessage.user('Try again')], fake.requests[1].messages)
        Assertions.assertEquals(retry.conversationId, service.send(retry.conversationId, 'And again').conversationId)
    }

    @Test
    void turningTheAssistantOffDropsAllConversations() {
        preferences.setAssistantAdminOnly(false)
        AssistantConversationService.Reply first = service.send(null, 'Create a course')
        loginAs(ANN_ID)
        service.send(null, 'Hello')
        Assertions.assertEquals(2, store.size())

        preferences.setAssistantEnabled(false)
        Assertions.assertEquals(0, store.size())

        preferences.setAssistantEnabled(true)
        loginAs(ADMIN_ID)
        AssistantConversationService.Reply afterEnabled = service.send(first.conversationId, 'Hello')
        Assertions.assertNotEquals(first.conversationId, afterEnabled.conversationId)
        Assertions.assertEquals([ModelMessage.user('Hello')], fake.requests[2].messages)
    }

    @Test
    void adminOnlyDropsConversationsOfOtherUsers() {
        preferences.setAssistantAdminOnly(false)
        AssistantConversationService.Reply admin = service.send(null, 'Create a course')
        loginAs(ANN_ID)
        AssistantConversationService.Reply ann = service.send(null, 'Hello')

        preferences.setAssistantAdminOnly(true)
        Assertions.assertEquals(1, store.size())
        Assertions.assertNotNull(store.find(admin.conversationId, ADMIN_ID, 'session-1'))

        preferences.setAssistantAdminOnly(false)
        Assertions.assertNotEquals(ann.conversationId, service.send(ann.conversationId, 'Hello again').conversationId)
    }

    @Test
    void adminOnlyReadsTheAdminToggleWhenItChanges() {
        preferences.setAssistantAdminOnly(false)
        loginAs(ANN_ID)
        AssistantConversationService.Reply ann = service.send(null, 'Hello')
        SystemUser annUser = getRecordWithId(cayenneContext, SystemUser, ANN_ID)
        annUser.setIsAdmin(true)
        cayenneContext.commitChanges()

        preferences.setAssistantAdminOnly(true)

        Assertions.assertNotNull(store.find(ann.conversationId, ANN_ID, 'session-2'))
    }

    @Test
    void replyAfterTheAssistantWasTurnedOffIsNotKept() {
        AssistantModelProvider turnsOff = { ModelRequest request ->
            preferences.setAssistantEnabled(false)
            return new ModelReply('Late reply')
        } as AssistantModelProvider

        Assertions.assertEquals('Late reply', service(turnsOff, new AssistantRateLimiter(100)).send(null, 'Create a course').text)
        Assertions.assertEquals(0, store.size())
    }

    @Test
    void replyAfterTheAdminToggleWasTurnedOffIsNotKept() {
        AssistantModelProvider turnsToggleOff = { ModelRequest request ->
            SystemUser admin = getRecordWithId(cayenneContext, SystemUser, ADMIN_ID)
            admin.setIsAdmin(false)
            cayenneContext.commitChanges()
            return new ModelReply('Late reply')
        } as AssistantModelProvider

        // the current user read before the model call still has the toggle on
        Assertions.assertEquals('Late reply', service(turnsToggleOff, new AssistantRateLimiter(100)).send(null, 'Create a course').text)
        Assertions.assertEquals(0, store.size())
    }

    @Test
    void conversationIsNotKeptWhenTheAdminToggleCantBeRead() {
        AssistantConversationService lookupFails = new AssistantConversationService(preferences, users, fake, store,
                new AssistantRateLimiter(100), injector.getInstance(ICayenneService), toolLoop(), usageService()) {
            @Override
            protected boolean isAdminNow(Long userId) {
                throw new IllegalStateException('database is down')
            }
        }

        // the user may have lost access meanwhile: the reply is returned, but a new conversation isn't kept,
        // so it has no id to continue with
        AssistantConversationService.Reply first = lookupFails.send(null, 'Create a course')
        Assertions.assertEquals('Hello from fake', first.text)
        Assertions.assertNull(first.conversationId)
        Assertions.assertEquals(0, store.size())

        // a kept conversation stays as it was, without the exchange; the reply has no id either, so the client
        // starts a new conversation rather than showing a history the server doesn't have
        AssistantConversationService.Reply kept = service.send(null, 'Create a course')
        AssistantConversationService.Reply next = lookupFails.send(kept.conversationId, 'Called Pottery')
        Assertions.assertNull(next.conversationId)
        Assertions.assertEquals([ModelMessage.user('Create a course'), ModelMessage.assistant('Hello from fake')],
                store.find(kept.conversationId, ADMIN_ID, 'session-1').messages)
    }

    @Test
    void adminToggleIsReadAgainOnlyInAdminOnlyMode() {
        AtomicInteger lookups = new AtomicInteger()
        AssistantConversationService counting = new AssistantConversationService(preferences, users, fake, store,
                new AssistantRateLimiter(100), injector.getInstance(ICayenneService), toolLoop(), usageService()) {
            @Override
            protected boolean isAdminNow(Long userId) {
                lookups.incrementAndGet()
                return super.isAdminNow(userId)
            }
        }

        counting.send(null, 'Create a course')
        Assertions.assertEquals(1, lookups.get())
        Assertions.assertEquals(1, store.size())

        preferences.setAssistantAdminOnly(false)
        counting.send(null, 'Create a course')
        Assertions.assertEquals(1, lookups.get())
        Assertions.assertEquals(2, store.size())
    }

    @Test
    void failedMessageDoesNotCountTowardsTheLimit() {
        service = service(fake, new AssistantRateLimiter(1))
        fake.failNext(new AssistantModelException('throttled'))

        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(null, 'Lost message') }
        Assertions.assertEquals('Hello from fake', service.send(null, 'Try again').text)
        assertError(429, AssistantConversationService.TOO_MANY_MESSAGES_MSG) { service.send(null, 'Too soon') }
    }

    @Test
    void onlyAFewFailedMessagesAMinuteDoNotCount() {
        service = service(fake, new AssistantRateLimiter(1))

        (1..AssistantRateLimiter.MAX_RELEASES_PER_MINUTE).each {
            fake.failNext(new AssistantModelException('throttled'))
            assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(null, 'Lost message') }
        }
        // a failure after that counts, as the model may have answered before it failed
        fake.failNext(new AssistantModelException('empty reply'))
        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(null, 'Lost message') }

        assertError(429, AssistantConversationService.TOO_MANY_MESSAGES_MSG) { service.send(null, 'Too soon') }
        Assertions.assertEquals(AssistantRateLimiter.MAX_RELEASES_PER_MINUTE + 1, fake.requests.size())
    }

    @Test
    void userCanWaitForTwoRepliesAtOnce() {
        CountDownLatch answering = new CountDownLatch(AssistantConversationService.MAX_WAITING_MESSAGES_PER_USER)
        CountDownLatch answer = new CountDownLatch(1)
        // only the slow messages wait for the reply
        AssistantModelProvider slow = { ModelRequest request ->
            if (request.messages.last().text != 'Slow') {
                return new ModelReply('Quick reply')
            }
            answering.countDown()
            answer.await(10, TimeUnit.SECONDS)
            return new ModelReply('Slow reply')
        } as AssistantModelProvider
        // no rate limit: the number of waiting messages is limited on its own
        service = service(slow, new AssistantRateLimiter(0))

        ExecutorService executor = Executors.newFixedThreadPool(AssistantConversationService.MAX_WAITING_MESSAGES_PER_USER)
        try {
            List<Future<AssistantConversationService.Reply>> waiting = (1..AssistantConversationService.MAX_WAITING_MESSAGES_PER_USER).collect {
                executor.submit({ service.send(null, 'Slow') } as Callable<AssistantConversationService.Reply>)
            }
            Assertions.assertTrue(answering.await(10, TimeUnit.SECONDS))

            // each message starts a new conversation, they can't wait for more replies at once either
            // 429 like the rate limit, not 409 as for a busy conversation
            assertError(429, AssistantConversationService.TOO_MANY_WAITING_MSG) { service.send(null, 'In a hurry') }
            // other users aren't waiting
            preferences.setAssistantAdminOnly(false)
            loginAs(ANN_ID)
            Assertions.assertEquals('Quick reply', service.send(null, 'Hello').text)

            answer.countDown()
            waiting.each { Future<AssistantConversationService.Reply> it ->
                Assertions.assertEquals('Slow reply', it.get(10, TimeUnit.SECONDS).text)
            }
        } finally {
            executor.shutdownNow()
        }

        // the user can send again once the replies arrived
        loginAs(ADMIN_ID)
        Assertions.assertEquals('Quick reply', service.send(null, 'Next').text)
    }

    @Test
    void tooManyMessagesIs429() {
        service = service(fake, new AssistantRateLimiter(2))
        AssistantConversationService.Reply first = service.send(null, 'One')
        service.send(first.conversationId, 'Two')

        assertError(429, AssistantConversationService.TOO_MANY_MESSAGES_MSG) { service.send(first.conversationId, 'Three') }
        assertError(429, AssistantConversationService.TOO_MANY_MESSAGES_MSG) { service.send(null, 'Four') }
        Assertions.assertEquals(2, fake.requests.size())

        // other users have their own limit
        preferences.setAssistantAdminOnly(false)
        loginAs(ANN_ID)
        Assertions.assertEquals('Hello from fake', service.send(null, 'Hello').text)
    }

    @Test
    void secondMessageToAConversationWaitingForAReplyIs409() {
        AssistantConversationService.Reply first = service.send(null, 'Create a course')
        CountDownLatch answering = new CountDownLatch(1)
        CountDownLatch answer = new CountDownLatch(1)
        AssistantModelProvider slow = { ModelRequest request ->
            answering.countDown()
            answer.await(10, TimeUnit.SECONDS)
            return new ModelReply('Slow reply')
        } as AssistantModelProvider
        AssistantConversationService slowService = service(slow, new AssistantRateLimiter(100))

        ExecutorService executor = Executors.newSingleThreadExecutor()
        try {
            Future<AssistantConversationService.Reply> waiting = executor.submit({
                slowService.send(first.conversationId, 'Called Pottery')
            } as Callable<AssistantConversationService.Reply>)
            Assertions.assertTrue(answering.await(10, TimeUnit.SECONDS))

            assertError(409, AssistantConversationService.BUSY_MSG) { slowService.send(first.conversationId, 'In a hurry') }
            // other conversations aren't waiting
            Assertions.assertEquals('Hello from fake', service.send(null, 'Another course').text)

            answer.countDown()
            Assertions.assertEquals('Slow reply', waiting.get(10, TimeUnit.SECONDS).text)
        } finally {
            executor.shutdownNow()
        }

        // the conversation can be continued once the reply arrived, with both exchanges in order
        service.send(first.conversationId, 'Next')
        Assertions.assertEquals([ModelMessage.user('Create a course'), ModelMessage.assistant('Hello from fake'),
                                 ModelMessage.user('Called Pottery'), ModelMessage.assistant('Slow reply'),
                                 ModelMessage.user('Next')], fake.requests.last().messages)
    }

    @Test
    void conversationIsFreeAgainAfterAFailureOrRefusal() {
        AssistantConversationService.Reply first = service.send(null, 'Create a course')

        fake.failNext(new AssistantModelException('timed out'))
        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(first.conversationId, 'Lost message') }
        fake.failNext(new IllegalStateException('provider bug'))
        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(first.conversationId, 'Lost message') }

        AssistantConversationService limited = service(fake, new AssistantRateLimiter(1))
        limited.send(first.conversationId, 'Counted')
        assertError(429, AssistantConversationService.TOO_MANY_MESSAGES_MSG) { limited.send(first.conversationId, 'Too soon') }

        Assertions.assertEquals(first.conversationId, service.send(first.conversationId, 'Try again').conversationId)
    }

    /**
     * The REST API of the assistant, with the service under test.
     */
    @CompileDynamic
    private AssistantApiImpl api() {
        AssistantApiImpl api = new AssistantApiImpl()
        api.@conversationService = service
        return api
    }

    /**
     * Makes the user current, in their login session.
     */
    @Test
    void usageOfAllModelCallsOfAMessageIsRecordedAsItsReply() {
        fake = new ScriptedModelProvider(['tool:fake_tool {"entity": "Room"}', 'There are 4 rooms.'])
        service = service(fake, new AssistantRateLimiter(100))

        AssistantConversationService.Reply reply = service.send(null, 'How many rooms?')

        Assertions.assertEquals('There are 4 rooms.', reply.text)
        Assertions.assertNotNull(reply.replyId)
        List<AssistantUsage> usage = ObjectSelect.query(AssistantUsage).select(cayenneService.newContext)
        Assertions.assertEquals(1, usage.size())
        Assertions.assertEquals(reply.replyId, usage[0].id)
        Assertions.assertEquals(ADMIN_ID, usage[0].systemUser.id)
        Assertions.assertTrue(usage[0].answered)
        Assertions.assertEquals(2, usage[0].modelCalls)
        Assertions.assertEquals(1, usage[0].toolCalls)
        Assertions.assertEquals(2 * ScriptedModelProvider.FAKE_INPUT_TOKENS, usage[0].inputTokens)
        Assertions.assertEquals(2 * ScriptedModelProvider.FAKE_OUTPUT_TOKENS, usage[0].outputTokens)
        Assertions.assertEquals(2 * ScriptedModelProvider.FAKE_CACHE_READ_TOKENS, usage[0].cacheReadTokens)
        Assertions.assertEquals(2 * ScriptedModelProvider.FAKE_CACHE_WRITE_TOKENS, usage[0].cacheWriteTokens)
        Assertions.assertEquals(ScriptedModelProvider.MODEL_ID, usage[0].modelId)

        // the conversation shown again has the reply's id to rate it by
        AssistantConversationDTO conversation = api().getConversation()
        Assertions.assertNull(conversation.messages[0].replyId)
        Assertions.assertEquals(reply.replyId, conversation.messages[1].replyId)
    }

    @Test
    void usageOfAFailedMessageIsRecordedWithoutAReply() {
        fake = new ScriptedModelProvider(['tool:fake_tool {"entity": "Room"}', 'unused'])
        AssistantModelProvider failingSecond = { ModelRequest request ->
            if (fake.requests.size() == 1) {
                fake.failNext(new AssistantModelException('throttled'))
            }
            return fake.reply(request)
        } as AssistantModelProvider
        service = service(failingSecond, new AssistantRateLimiter(100))

        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(null, 'How many rooms?') }

        List<AssistantUsage> usage = ObjectSelect.query(AssistantUsage).select(cayenneService.newContext)
        Assertions.assertEquals(1, usage.size())
        Assertions.assertFalse(usage[0].answered)
        Assertions.assertEquals(1, usage[0].modelCalls)
        Assertions.assertEquals(ScriptedModelProvider.FAKE_INPUT_TOKENS, usage[0].inputTokens)
    }

    @Test
    void nothingIsRecordedWhenTheFirstModelCallFails() {
        fake.failNext(new AssistantModelException('boom'))

        assertError(503, AssistantConversationService.UNAVAILABLE_MSG) { service.send(null, 'Hi') }

        Assertions.assertEquals(0, ObjectSelect.query(AssistantUsage).selectCount(cayenneService.newContext))
    }

    @Test
    void feedbackKeepsTheReplyAndTheQuestionFromTheConversation() {
        AssistantFeedbackService feedback = feedbackService()
        AssistantConversationService.Reply reply = service.send(null, 'How many rooms?')

        feedback.rate(reply.replyId, false, '  Wrong count  ')

        AssistantFeedback saved = ObjectSelect.query(AssistantFeedback).selectOne(cayenneService.newContext)
        Assertions.assertFalse(saved.helpful)
        Assertions.assertEquals('Wrong count', saved.comment)
        Assertions.assertEquals('How many rooms?', saved.question)
        Assertions.assertEquals('Hello from fake', saved.reply)
        Assertions.assertEquals(ADMIN_ID, saved.systemUser.id)
        Assertions.assertEquals(reply.replyId, saved.usage.id)

        // after a restart the texts are no longer known; the same rating without a comment keeps the comment
        service.clearConversations()
        feedback.rate(reply.replyId, false, null)
        saved = ObjectSelect.query(AssistantFeedback).selectOne(cayenneService.newContext)
        Assertions.assertFalse(saved.helpful)
        Assertions.assertEquals('Wrong count', saved.comment)
        Assertions.assertEquals('Hello from fake', saved.reply)

        // a blank comment clears it
        feedback.rate(reply.replyId, false, '   ')
        saved = ObjectSelect.query(AssistantFeedback).selectOne(cayenneService.newContext)
        Assertions.assertNull(saved.comment)
        Assertions.assertEquals('Hello from fake', saved.reply)
    }

    @Test
    void feedbackIsRefusedForSomeoneElsesReplyOrWithoutRating() {
        AssistantFeedbackService feedback = feedbackService()
        AssistantConversationService.Reply reply = service.send(null, 'How many rooms?')

        assertError(400, AssistantFeedbackService.NO_RATING_MSG) { feedback.rate(reply.replyId, null, null) }
        assertError(400, AssistantFeedbackService.TOO_LONG_COMMENT_MSG) { feedback.rate(reply.replyId, true, 'x' * 2001) }

        preferences.setAssistantAdminOnly(false)
        loginAs(ANN_ID)
        assertError(400, AssistantFeedbackService.UNKNOWN_REPLY_MSG) { feedback.rate(reply.replyId, true, null) }
        Assertions.assertEquals(0, ObjectSelect.query(AssistantFeedback).selectCount(cayenneService.newContext))
    }

    @Test
    void feedbackIsRefusedWhenTheAssistantIsNotAvailable() {
        AssistantFeedbackService feedback = feedbackService()
        AssistantConversationService.Reply reply = service.send(null, 'How many rooms?')

        loginAs(ANN_ID)
        assertError(403, AssistantConversationService.NOT_AVAILABLE_MSG) { feedback.rate(reply.replyId, true, null) }
    }

    private AssistantFeedbackService feedbackService() {
        return new AssistantFeedbackService(preferences, users, store,
                usageService())
    }

    private void loginAs(Long id, String sessionId = "session-${id}".toString()) {
        SystemUser user = getRecordWithId(cayenneContext, SystemUser, id)
        when(users.getCurrentUser()).thenReturn(user)
        when(users.getCurrentSessionId()).thenReturn(sessionId)
    }

    private static void assertError(int status, String message, Closure call) {
        WebApplicationException e = Assertions.assertThrows(WebApplicationException, call as Executable)
        Assertions.assertEquals(status, e.response.status)
        Assertions.assertEquals(message, (e.response.entity as ValidationErrorDTO).errorMessage)
    }
}
