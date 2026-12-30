/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.api.v1.service.impl

import ish.oncourse.server.api.v1.model.AssistantAccessRightStatusDTO
import ish.oncourse.server.api.v1.model.AssistantCardDTO
import ish.oncourse.server.api.v1.model.AssistantCardTypeDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetRequestDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetStatusDTO
import ish.oncourse.server.api.v1.model.AssistantChangeStatusDTO
import ish.oncourse.server.api.v1.model.AssistantSideEffectTypeDTO
import ish.oncourse.server.api.v1.model.AssistantConflictTypeDTO
import ish.oncourse.server.api.v1.model.AssistantConversationDTO
import ish.oncourse.server.api.v1.model.AssistantMessageRequestDTO
import ish.oncourse.server.api.v1.model.AssistantReplyDTO
import ish.oncourse.server.api.v1.service.AssistantApi
import ish.oncourse.server.assistant.AssistantChangeSetService
import ish.oncourse.server.assistant.AssistantConversationService
import ish.oncourse.server.assistant.AssistantConversationStore
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.tool.AssistantAccessRight
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantConflict
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import javax.ws.rs.GET
import javax.ws.rs.POST
import javax.ws.rs.Path
import javax.ws.rs.PathParam

import java.time.LocalDate

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * The cards of a reply go to the client as DTOs: a steps card without a route, next to link cards with theirs.
 * Not statically compiled, to set the injected service.
 */
class AssistantApiImplTest {

    // the page the user is on goes to the service with the message, for "this student"
    private static final String PAGE = '/contact/12'

    private static final List<String> STEPS = ['Go to Classes and open HLTAID011-04 (Sat 19 Dec).', 'Click Cancel class.']

    private static AssistantApiImpl api(AssistantConversationService.Reply reply, boolean guidanceOnly) {
        AssistantConversationService service = mock(AssistantConversationService)
        when(service.send('c1', 'How do I cancel a class?', guidanceOnly, PAGE)).thenReturn(reply)
        AssistantApiImpl api = new AssistantApiImpl()
        api.@conversationService = service
        return api
    }

    private static AssistantMessageRequestDTO request(Boolean guidanceOnly) {
        return new AssistantMessageRequestDTO(conversationId: 'c1', text: 'How do I cancel a class?', guidanceOnly: guidanceOnly,
                page: PAGE)
    }

    @Test
    void stepsCardGoesToTheClientWithoutARoute() {
        AssistantCard steps = AssistantCard.forSteps('Cancel a class', STEPS, 'https://docs.example.test/docs/cancelling-a-class',
                'Cancelling a Class', '124.2', true)
        AssistantCard link = new AssistantCard('Open HLTAID011-04', '/class/12', null, 'CourseClass', 12L, [])
        AssistantReplyDTO reply = api(new AssistantConversationService.Reply('c1', "Here's how.", 7L, [steps, link]), true)
                .sendMessage(request(true))

        Assertions.assertEquals('c1', reply.conversationId)
        Assertions.assertEquals(2, reply.cards.size())

        AssistantCardDTO stepsDTO = reply.cards[0]
        Assertions.assertEquals(AssistantCardTypeDTO.STEPS, stepsDTO.type)
        Assertions.assertEquals('Cancel a class', stepsDTO.title)
        Assertions.assertNull(stepsDTO.route)
        Assertions.assertNull(stepsDTO.screen)
        Assertions.assertNull(stepsDTO.entityId)
        Assertions.assertEquals(STEPS, stepsDTO.steps)
        Assertions.assertEquals('https://docs.example.test/docs/cancelling-a-class', stepsDTO.helpUrl)
        Assertions.assertEquals('Cancelling a Class', stepsDTO.helpTitle)
        Assertions.assertEquals('124.2', stepsDTO.helpRelease)
        Assertions.assertTrue(stepsDTO.docsAvailable)
        // the assistant can't do it, so the client doesn't offer "Do it for me"
        Assertions.assertFalse(stepsDTO.canDoForUser)
        Assertions.assertEquals([], stepsDTO.prefilledFields)

        AssistantCardDTO linkDTO = reply.cards[1]
        Assertions.assertEquals(AssistantCardTypeDTO.LINK, linkDTO.type)
        Assertions.assertEquals('/class/12', linkDTO.route)
        Assertions.assertEquals('CourseClass', linkDTO.entity)
        Assertions.assertEquals(12L, linkDTO.entityId)
        Assertions.assertNull(linkDTO.steps ?: null)
        Assertions.assertNull(linkDTO.docsAvailable)
        Assertions.assertNull(linkDTO.canDoForUser)
    }

    /**
     * The next steps the model suggests go to the client with the reply, and are empty when there are none.
     */
    @Test
    void suggestionsGoToTheClientWithTheReply() {
        AssistantReplyDTO reply = api(new AssistantConversationService.Reply('c1', "Here's how.", 7L, [],
                ['Show these classes', 'Check their conflicts']), false).sendMessage(request(false))
        Assertions.assertEquals(['Show these classes', 'Check their conflicts'], reply.suggestions)

        AssistantReplyDTO none = api(new AssistantConversationService.Reply('c1', "Here's how.", 7L), false)
                .sendMessage(request(false))
        Assertions.assertEquals([], none.suggestions)
    }

    /**
     * The conversation shown again has the suggestions under each answer that has them, and none for the user's messages.
     */
    @Test
    void conversationShownAgainHasTheSuggestionsOfItsAnswers() {
        AssistantConversationStore.Conversation conversation = new AssistantConversationStore.Conversation('c1', 1L, 's1', 0L)
        conversation.addExchange(ModelMessage.user('How many classes?'), ModelMessage.assistant('There are 3.', 7L, ['Show them']))
        conversation.addExchange(ModelMessage.user('Thanks'), ModelMessage.assistant('No worries.', 8L))
        AssistantConversationService service = mock(AssistantConversationService)
        when(service.currentConversation()).thenReturn(conversation)
        AssistantApiImpl api = new AssistantApiImpl()
        api.@conversationService = service

        AssistantConversationDTO dto = api.getConversation()

        Assertions.assertEquals(['How many classes?', 'There are 3.', 'Thanks', 'No worries.'], dto.messages*.text)
        Assertions.assertEquals([[], ['Show them'], [], []], dto.messages*.suggestions)
    }

    @Test
    void stepsCardTellsTheClientWhenTheAssistantCanDoIt() {
        AssistantCard steps = AssistantCard.forSteps('Add a class of HLTAID011', STEPS, null, null, '124.2', true, true)
        AssistantCardDTO stepsDTO = api(new AssistantConversationService.Reply('c1', "Here's how.", 7L, [steps]), false)
                .sendMessage(request(false)).cards[0]

        Assertions.assertEquals(AssistantCardTypeDTO.STEPS, stepsDTO.type)
        Assertions.assertTrue(stepsDTO.canDoForUser)
    }

    @Test
    void stepsCardWithoutHelpDocsForTheRelease() {
        AssistantCard steps = AssistantCard.forSteps('Cancel a class', STEPS, null, null, '125.0.1', false)
        AssistantReplyDTO reply = api(new AssistantConversationService.Reply('c1', "Here's how.", 7L, [steps]), false)
                .sendMessage(request(null))

        AssistantCardDTO stepsDTO = reply.cards[0]
        Assertions.assertEquals(AssistantCardTypeDTO.STEPS, stepsDTO.type)
        Assertions.assertNull(stepsDTO.route)
        Assertions.assertNull(stepsDTO.helpUrl)
        Assertions.assertEquals('125.0.1', stepsDTO.helpRelease)
        Assertions.assertFalse(stepsDTO.docsAvailable)
    }

    @Test
    void refusalAndDraftCardsGoToTheClientWithTheirTypes() {
        AssistantCard steps = AssistantCard.forSteps('Refund Invoice 304', STEPS, null, null, '124.2', true)
        AssistantCard refusal = AssistantCard.forRefusal(steps, "I can't issue refunds: a person must.",
                new AssistantAccessRight('Payment out: Create', ['Finance'], true))
        AssistantCard draft = AssistantCard.forDraft('Students enrolled in HLTAID011-04', null, 'Hi [first name], see you at 9:30am.')
        AssistantReplyDTO reply = api(new AssistantConversationService.Reply('c1', "I can't.", 7L, [refusal, draft]), false)
                .sendMessage(request(false))

        AssistantCardDTO refusalDTO = reply.cards[0]
        Assertions.assertEquals(AssistantCardTypeDTO.REFUSAL, refusalDTO.type)
        Assertions.assertEquals("I can't issue refunds: a person must.", refusalDTO.reason)
        Assertions.assertEquals('Payment out: Create', refusalDTO.accessRight)
        Assertions.assertEquals(AssistantAccessRightStatusDTO.KNOWN, refusalDTO.accessRightStatus)
        Assertions.assertEquals(['Finance'], refusalDTO.roles)
        Assertions.assertEquals(STEPS, refusalDTO.steps)
        Assertions.assertNull(refusalDTO.route)
        // a refusal never offers to do it
        Assertions.assertNull(refusalDTO.canDoForUser)

        AssistantCardDTO draftDTO = reply.cards[1]
        Assertions.assertEquals(AssistantCardTypeDTO.DRAFT, draftDTO.type)
        Assertions.assertEquals('Students enrolled in HLTAID011-04', draftDTO.recipients)
        Assertions.assertNull(draftDTO.subject)
        Assertions.assertEquals('Hi [first name], see you at 9:30am.', draftDTO.body)
        Assertions.assertNull(draftDTO.route)
        Assertions.assertNull(draftDTO.accessRightStatus)

        // when the access right couldn't be read the client is told so, not that only admins can do it
        AssistantCard unknown = AssistantCard.forRefusal(steps, "I can't issue refunds.", AssistantAccessRight.unknown())
        AssistantCardDTO unknownDTO = api(new AssistantConversationService.Reply('c1', "I can't.", 7L, [unknown]), false)
                .sendMessage(request(false)).cards[0]
        Assertions.assertNull(unknownDTO.accessRight)
        Assertions.assertEquals(AssistantAccessRightStatusDTO.UNKNOWN, unknownDTO.accessRightStatus)
    }

    @Test
    void conflictsCardGoesToTheClientWithItsClassLinks() {
        AssistantConflict room = new AssistantConflict(AssistantConflict.ROOM, LocalDate.parse('2026-12-02'), 'Room S1', [
                new AssistantConflict.Session(1L, 'CLASH-1', '/class/1', '10:00', '12:00', 'Room S1'),
                new AssistantConflict.Session(2L, 'CLASH-2', '/class/2', '11:00', '13:00', 'Room S1')])
        AssistantConflict holiday = new AssistantConflict(AssistantConflict.HOLIDAY, LocalDate.parse('2026-12-25'), 'Christmas Day', [
                new AssistantConflict.Session(1L, 'CLASH-1', '/class/1', '10:00', '12:00', null)])
        AssistantCard conflicts = AssistantCard.forConflicts('Conflicts in December 2026', 2, LocalDate.parse('2026-12-01'),
                LocalDate.parse('2026-12-31'), null, [room, holiday])
        AssistantReplyDTO reply = api(new AssistantConversationService.Reply('c1', 'There are 2 conflicts.', 7L, [conflicts]), false)
                .sendMessage(request(null))

        AssistantCardDTO dto = reply.cards[0]
        Assertions.assertEquals(AssistantCardTypeDTO.CONFLICTS, dto.type)
        Assertions.assertEquals('Conflicts in December 2026', dto.title)
        Assertions.assertNull(dto.route)
        Assertions.assertEquals(2, dto.conflictCount)
        Assertions.assertEquals(LocalDate.parse('2026-12-01'), dto.fromDate)
        Assertions.assertEquals(LocalDate.parse('2026-12-31'), dto.toDate)
        Assertions.assertNull(dto.siteName)
        Assertions.assertEquals([AssistantConflictTypeDTO.ROOM, AssistantConflictTypeDTO.HOLIDAY], dto.conflicts*.type)
        Assertions.assertEquals(['Room S1', 'Christmas Day'], dto.conflicts*.name)
        Assertions.assertEquals(['/class/1', '/class/2'], dto.conflicts[0].sessions*.route)
        Assertions.assertEquals(['CLASH-1', 'CLASH-2'], dto.conflicts[0].sessions*.classCode)
        Assertions.assertEquals('11:00', dto.conflicts[0].sessions[1].start)
        Assertions.assertNull(dto.conflicts[1].sessions[0].roomName)
    }

    @Test
    void emptyConflictsCard() {
        AssistantCard conflicts = AssistantCard.forConflicts('Conflicts in December 2026', 0, LocalDate.parse('2026-12-01'),
                LocalDate.parse('2026-12-31'), 'Perth campus', [])
        AssistantCardDTO dto = api(new AssistantConversationService.Reply('c1', 'No conflicts.', 7L, [conflicts]), false)
                .sendMessage(request(null)).cards[0]

        Assertions.assertEquals(AssistantCardTypeDTO.CONFLICTS, dto.type)
        Assertions.assertEquals(0, dto.conflictCount)
        Assertions.assertEquals([], dto.conflicts)
        Assertions.assertEquals('Perth campus', dto.siteName)
    }

    private static AssistantChangeSet changeSet() {
        return new AssistantChangeSet('change-set-1', new AssistantRequest(1L, 's1', 'Raise the ATT1-123 fee to 250'),
                'propose_class_fee', 'Change the fee of ATT1-123 Basic computer skills to 250.00',
                [new AssistantChangeSet.Change('CourseClass', 1L, 'ATT1-123 Basic computer skills', 'Fee (inc tax)',
                        '220.00', '250.00', [classCostId: 11L], [:])],
                ['Discounts and the other budget items of the classes.'], ['ATT1-123 is cancelled.'], [], 0L)
    }

    @Test
    void reviewCardGoesToTheClientWithTheStatusOfItsChangeSetNow() {
        AssistantChangeSet changeSet = changeSet()
        AssistantApiImpl api = api(new AssistantConversationService.Reply('c1', 'I proposed the new fee.', 7L,
                [AssistantCard.forReview(changeSet)]), false)

        AssistantCardDTO review = api.sendMessage(request(null)).cards[0]

        Assertions.assertEquals(AssistantCardTypeDTO.REVIEW, review.type)
        Assertions.assertEquals('Change the fee of ATT1-123 Basic computer skills to 250.00', review.title)
        Assertions.assertEquals('change-set-1', review.changeSetId)
        Assertions.assertNull(review.route)
        Assertions.assertEquals(1, review.changes.size())
        Assertions.assertEquals('CourseClass', review.changes[0].entity)
        Assertions.assertEquals(1L, review.changes[0].entityId)
        Assertions.assertEquals('ATT1-123 Basic computer skills', review.changes[0].record)
        Assertions.assertEquals('Fee (inc tax)', review.changes[0].field)
        Assertions.assertEquals('220.00', review.changes[0].before)
        Assertions.assertEquals('250.00', review.changes[0].after)
        Assertions.assertEquals(['Discounts and the other budget items of the classes.'], review.notAffected)
        Assertions.assertEquals(['ATT1-123 is cancelled.'], review.warnings)
        Assertions.assertEquals([], review.problems)
        Assertions.assertTrue(review.canConfirm)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.PROPOSED, review.status)

        // e.g. the conversation loaded again after Confirm: the card no longer offers it
        changeSet.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.APPLIED)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, api.sendMessage(request(null)).cards[0].status)
    }

    @Test
    void reviewCardWithoutKindsOrClashCheckHasNoSideEffectTypesNorRowStatus() {
        AssistantCardDTO review = api(new AssistantConversationService.Reply('c1', 'I proposed the new fee.', 7L,
                [AssistantCard.forReview(changeSet())]), false).sendMessage(request(null)).cards[0]

        Assertions.assertNull(review.changes[0].status)
        Assertions.assertEquals([], review.sideEffectTypes)
    }

    @Test
    void sideEffectTypesAndRowStatusGoToTheClientNextToTheirText() {
        String notice = 'Automation "Fee change notice" runs when the class is saved and sends messages: it may notify up to 11 enrolled students.'
        String website = 'The website lists this class: it will show the new fee.'
        AssistantChangeSet changeSet = AssistantChangeSet.withSideEffects('change-set-2',
                new AssistantRequest(1L, 's1', 'Move the First Aid class to Room 3'), 'propose_class_fee', 'Move HLTAID011-04',
                [new AssistantChangeSet.Change('CourseClass', 1L, 'HLTAID011-04 Provide First Aid', 'Room', 'Room 1',
                        'Room 3', [:], [:], AssistantChangeSet.ChangeStatus.FREE),
                 new AssistantChangeSet.Change('CourseClass', 1L, 'HLTAID011-04 Provide First Aid', 'Tutor', 'J. Lee',
                         'M. Nguyen', [:], [:], AssistantChangeSet.ChangeStatus.AVAILABLE),
                 new AssistantChangeSet.Change('CourseClass', 1L, 'HLTAID011-04 Provide First Aid', 'Fee (inc tax)',
                         '220.00', '250.00', [:], [:])],
                [], [],
                [new AssistantChangeSet.SideEffect(notice, AssistantChangeSet.SideEffectType.MESSAGE),
                 new AssistantChangeSet.SideEffect(website, AssistantChangeSet.SideEffectType.WEBSITE),
                 new AssistantChangeSet.SideEffect('Automation "Sync class to LMS" runs when the class is saved.', null)],
                [], [], 0L)

        AssistantCardDTO review = api(new AssistantConversationService.Reply('c1', 'I proposed the move.', 7L,
                [AssistantCard.forReview(changeSet)]), false).sendMessage(request(null)).cards[0]

        Assertions.assertEquals([AssistantChangeStatusDTO.FREE, AssistantChangeStatusDTO.AVAILABLE, null],
                review.changes*.status)
        // the text stays as the tool wrote it, the kinds come next to it in the same order; no kind is other
        Assertions.assertEquals([notice, website, 'Automation "Sync class to LMS" runs when the class is saved.'],
                review.sideEffects)
        Assertions.assertEquals([AssistantSideEffectTypeDTO.MESSAGE, AssistantSideEffectTypeDTO.WEBSITE,
                                 AssistantSideEffectTypeDTO.OTHER], review.sideEffectTypes)
    }

    @Test
    void changeSetStatusGoesToTheClientWithWhyItCantBeConfirmed() {
        AssistantChangeSetService service = mock(AssistantChangeSetService)
        // one lookup gives the status and whether it can be undone; an unknown id never gets here, find refuses it with 404
        when(service.lookUp('change-set-1')).thenReturn(new AssistantChangeSetService.Lookup(AssistantChangeSet.Status.PROPOSED, false))
        when(service.lookUp('change-set-2')).thenReturn(new AssistantChangeSetService.Lookup(AssistantChangeSet.Status.STALE, false))
        when(service.lookUp('change-set-3')).thenReturn(new AssistantChangeSetService.Lookup(AssistantChangeSet.Status.APPLIED, true))
        when(service.lookUp('change-set-4')).thenReturn(new AssistantChangeSetService.Lookup(AssistantChangeSet.Status.APPLYING, false))
        when(service.lookUp('change-set-5')).thenReturn(new AssistantChangeSetService.Lookup(AssistantChangeSet.Status.UNDOING, false))
        when(service.lookUp('change-set-6')).thenReturn(new AssistantChangeSetService.Lookup(AssistantChangeSet.Status.UNDONE, false))
        AssistantApiImpl api = new AssistantApiImpl()
        api.@changeSetService = service

        def proposed = api.getChangeSet('change-set-1')
        def stale = api.getChangeSet('change-set-2')
        def applied = api.getChangeSet('change-set-3')
        def applying = api.getChangeSet('change-set-4')
        def undoing = api.getChangeSet('change-set-5')
        def undone = api.getChangeSet('change-set-6')

        Assertions.assertEquals('change-set-1', proposed.changeSetId)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.PROPOSED, proposed.status)
        Assertions.assertNull(proposed.errorMessage)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.STALE, stale.status)
        Assertions.assertEquals(AssistantChangeSetService.STALE_MSG, stale.errorMessage)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, applied.status)
        Assertions.assertNull(applied.errorMessage)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLYING, applying.status)
        Assertions.assertEquals(AssistantChangeSetService.APPLYING_MSG, applying.errorMessage)
        // Undo is offered once applied, while it can be undone
        Assertions.assertTrue(applied.canUndo)
        Assertions.assertFalse(proposed.canUndo)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.UNDOING, undoing.status)
        Assertions.assertEquals(AssistantChangeSetService.UNDOING_MSG, undoing.errorMessage)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.UNDONE, undone.status)
        Assertions.assertNull(undone.errorMessage)
        Assertions.assertFalse(undone.canUndo)
    }

    /**
     * The routes the client calls: the path parameter of getChangeSet comes from its declaration in the API spec, which
     * the code generator appends to the registered path.
     */
    @Test
    void changeSetRoutesAreTheOnesTheClientCalls() {
        Assertions.assertEquals('/v1/assistant/changeSet/{id}',
                AssistantApi.getMethod('getChangeSet', String).getAnnotation(Path).value())
        Assertions.assertNotNull(AssistantApi.getMethod('getChangeSet', String).getAnnotation(GET))
        Assertions.assertEquals('id', AssistantApi.getMethod('getChangeSet', String).parameterAnnotations[0]
                .find { it instanceof PathParam }?.value())
        Assertions.assertEquals('/v1/assistant/changeSet/confirm',
                AssistantApi.getMethod('confirmChangeSet', AssistantChangeSetRequestDTO).getAnnotation(Path).value())
        Assertions.assertNotNull(AssistantApi.getMethod('confirmChangeSet', AssistantChangeSetRequestDTO).getAnnotation(POST))
        Assertions.assertEquals('/v1/assistant/changeSet/cancel',
                AssistantApi.getMethod('cancelChangeSet', AssistantChangeSetRequestDTO).getAnnotation(Path).value())
        Assertions.assertNotNull(AssistantApi.getMethod('cancelChangeSet', AssistantChangeSetRequestDTO).getAnnotation(POST))
    }

    @Test
    void confirmAndCancelGoToTheChangeSetService() {
        AssistantChangeSet changeSet = changeSet()
        AssistantChangeSetService service = mock(AssistantChangeSetService)
        when(service.confirm('change-set-1')).thenAnswer({
            changeSet.moveTo(AssistantChangeSet.Status.PROPOSED, AssistantChangeSet.Status.APPLIED)
            return changeSet
        })
        when(service.cancel('change-set-2')).thenReturn(changeSet)
        AssistantApiImpl api = new AssistantApiImpl()
        api.@changeSetService = service

        def confirmed = api.confirmChangeSet(new AssistantChangeSetRequestDTO(changeSetId: 'change-set-1'))

        Assertions.assertEquals('change-set-1', confirmed.changeSetId)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED, confirmed.status)
        Assertions.assertEquals(AssistantChangeSetStatusDTO.APPLIED,
                api.cancelChangeSet(new AssistantChangeSetRequestDTO(changeSetId: 'change-set-2')).status)
    }
}
