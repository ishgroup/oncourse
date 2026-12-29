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

package ish.oncourse.server.api.v1.service.impl

import com.google.inject.Inject
import groovy.transform.CompileStatic
import ish.oncourse.server.api.v1.model.AssistantAccessRightStatusDTO
import ish.oncourse.server.api.v1.model.AssistantCardChoiceDTO
import ish.oncourse.server.api.v1.model.AssistantCardDTO
import ish.oncourse.server.api.v1.model.AssistantCardTypeDTO
import ish.oncourse.server.api.v1.model.AssistantChangeDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetRequestDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetResultDTO
import ish.oncourse.server.api.v1.model.AssistantChangeSetStatusDTO
import ish.oncourse.server.api.v1.model.AssistantChangeStatusDTO
import ish.oncourse.server.api.v1.model.AssistantConflictDTO
import ish.oncourse.server.api.v1.model.AssistantConflictSessionDTO
import ish.oncourse.server.api.v1.model.AssistantConflictTypeDTO
import ish.oncourse.server.api.v1.model.AssistantScheduleDTO
import ish.oncourse.server.api.v1.model.AssistantScheduleSessionDTO
import ish.oncourse.server.api.v1.model.AssistantConversationDTO
import ish.oncourse.server.api.v1.model.AssistantConversationMessageDTO
import ish.oncourse.server.api.v1.model.AssistantFeedbackDTO
import ish.oncourse.server.api.v1.model.AssistantFeedbackRatingDTO
import ish.oncourse.server.api.v1.model.AssistantFeedbackRequestDTO
import ish.oncourse.server.api.v1.model.AssistantMessageRequestDTO
import ish.oncourse.server.api.v1.model.AssistantMessageRoleDTO
import ish.oncourse.server.api.v1.model.AssistantReplyDTO
import ish.oncourse.server.api.v1.model.AssistantSideEffectTypeDTO
import ish.oncourse.server.api.v1.model.AssistantUsageDTO
import ish.oncourse.server.api.v1.service.AssistantApi
import ish.oncourse.server.assistant.AssistantChangeSetService
import ish.oncourse.server.assistant.AssistantConversationService
import ish.oncourse.server.assistant.AssistantConversationStore
import ish.oncourse.server.assistant.AssistantFeedbackService
import ish.oncourse.server.assistant.AssistantUsageService
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantConflict
import ish.oncourse.server.assistant.tool.AssistantSchedule

@CompileStatic
class AssistantApiImpl implements AssistantApi {

    @Inject
    private AssistantConversationService conversationService

    @Inject
    private AssistantUsageService usageService

    @Inject
    private AssistantFeedbackService feedbackService

    @Inject
    private AssistantChangeSetService changeSetService

    @Override
    AssistantReplyDTO sendMessage(AssistantMessageRequestDTO request) {
        AssistantConversationService.Reply reply = conversationService.send(request?.conversationId, request?.text,
                Boolean.TRUE == request?.isGuidanceOnly(), request?.page)
        return new AssistantReplyDTO(conversationId: reply.conversationId, text: reply.text, replyId: reply.replyId,
                cards: toDTO(reply.cards), suggestions: new ArrayList<String>(reply.suggestions))
    }

    @Override
    AssistantConversationDTO getConversation() {
        AssistantConversationStore.Conversation conversation = conversationService.currentConversation()
        if (conversation == null) {
            return new AssistantConversationDTO(messages: [])
        }
        return new AssistantConversationDTO(
                conversationId: conversation.id,
                // only what the user typed and the assistant's answers: tool calls aren't kept, and never shown
                messages: conversation.messages
                        .findAll { ModelMessage message -> message.toolCalls.empty && message.toolResults.empty }
                        .collect { ModelMessage message -> toDTO(message, conversation.cardsOf(message)) }
        )
    }

    @Override
    void clearConversation() {
        conversationService.clearConversations()
    }

    @Override
    AssistantChangeSetResultDTO confirmChangeSet(AssistantChangeSetRequestDTO request) {
        return toDTO(changeSetService.confirm(request?.changeSetId))
    }

    @Override
    AssistantChangeSetResultDTO getChangeSet(String id) {
        // one lookup: the status and whether it can be undone come from the same change set
        AssistantChangeSetService.Lookup lookup = changeSetService.lookUp(id)
        AssistantChangeSet.Status status = lookup.status
        // a message only when the card has to say why: still being applied or undone, stale or expired. Proposed,
        // applied, cancelled and undone speak for themselves
        boolean explained = status in [AssistantChangeSet.Status.APPLYING, AssistantChangeSet.Status.UNDOING,
                                       AssistantChangeSet.Status.STALE, AssistantChangeSet.Status.EXPIRED]
        return new AssistantChangeSetResultDTO(changeSetId: id, status: toDTO(status),
                errorMessage: explained ? AssistantChangeSetService.conflictMessage(status) : null,
                canUndo: lookup.canUndo)
    }

    @Override
    AssistantChangeSetResultDTO cancelChangeSet(AssistantChangeSetRequestDTO request) {
        return toDTO(changeSetService.cancel(request?.changeSetId))
    }

    @Override
    AssistantChangeSetResultDTO undoChangeSet(AssistantChangeSetRequestDTO request) {
        return toDTO(changeSetService.undo(request?.changeSetId))
    }

    @Override
    void sendFeedback(AssistantFeedbackRequestDTO feedback) {
        Boolean helpful = feedback?.rating == null ? null : feedback.rating == AssistantFeedbackRatingDTO.UP
        feedbackService.rate(feedback?.replyId, helpful, feedback?.comment)
    }

    @Override
    List<AssistantFeedbackDTO> getFeedback(Integer limit) {
        return usageService.latestFeedback(limit)
    }

    @Override
    AssistantUsageDTO getUsage() {
        return usageService.usage()
    }

    private static AssistantConversationMessageDTO toDTO(ModelMessage message, List<AssistantCard> cards) {
        AssistantMessageRoleDTO role = message.role == ModelMessage.Role.USER ? AssistantMessageRoleDTO.USER : AssistantMessageRoleDTO.ASSISTANT
        return new AssistantConversationMessageDTO(role: role, text: message.text, replyId: message.replyId,
                cards: toDTO(cards), suggestions: new ArrayList<String>(message.suggestions))
    }

    private static AssistantChangeSetResultDTO toDTO(AssistantChangeSet changeSet) {
        return new AssistantChangeSetResultDTO(changeSetId: changeSet.id, status: toDTO(changeSet.status),
                canUndo: changeSet.undoable)
    }

    private static AssistantChangeSetStatusDTO toDTO(AssistantChangeSet.Status status) {
        return AssistantChangeSetStatusDTO.valueOf(status.name())
    }

    // the review card is display only: a value the API doesn't know yet mustn't fail the whole card
    private static AssistantChangeStatusDTO toDTO(AssistantChangeSet.ChangeStatus status) {
        return status == null ? null : AssistantChangeStatusDTO.values().find { it.name() == status.name() }
    }

    private static AssistantSideEffectTypeDTO toDTO(AssistantChangeSet.SideEffectType type) {
        return AssistantSideEffectTypeDTO.values().find { it.name() == type?.name() } ?: AssistantSideEffectTypeDTO.OTHER
    }

    private static List<AssistantCardDTO> toDTO(List<AssistantCard> cards) {
        return cards.collect { AssistantCard card ->
            if (card.reviewCard) {
                AssistantChangeSet changeSet = card.changeSet
                // the change set's status now, e.g. applied after a reload
                return new AssistantCardDTO(type: AssistantCardTypeDTO.REVIEW, title: card.title, changeSetId: changeSet.id,
                        changes: changeSet.changes.collect { AssistantChangeSet.Change change ->
                            new AssistantChangeDTO(entity: change.entity, entityId: change.entityId, record: change.record,
                                    field: change.field, before: change.before, after: change.after,
                                    status: toDTO(change.status))
                        },
                        notAffected: new ArrayList<String>(changeSet.notAffected), warnings: new ArrayList<String>(changeSet.warnings),
                        sideEffects: new ArrayList<String>(changeSet.sideEffects),
                        sideEffectTypes: changeSet.sideEffectTypes.collect { AssistantChangeSet.SideEffectType it -> toDTO(it) },
                        problems: new ArrayList<String>(changeSet.problems), canConfirm: changeSet.confirmable,
                        status: toDTO(changeSet.status), canUndo: changeSet.undoable,
                        notUndoable: new ArrayList<String>(changeSet.notUndoable),
                        batch: changeSet.batch ? changeSet.batchNumber : null,
                        batchCount: changeSet.batch ? changeSet.batchCount : null,
                        batchSummary: changeSet.batch ? changeSet.batchSummary : null, prefilledFields: [])
            }
            if (card.sideEffectsCard) {
                return new AssistantCardDTO(type: AssistantCardTypeDTO.SIDE_EFFECTS, title: card.title, entity: card.entity,
                        entityId: card.entityId, sideEffects: new ArrayList<String>(card.sideEffects),
                        sideEffectTypes: card.sideEffectTypes.collect { AssistantChangeSet.SideEffectType it -> toDTO(it) },
                        asOf: card.asOf, prefilledFields: [])
            }
            if (card.type == AssistantCard.TABLE) {
                return new AssistantCardDTO(type: AssistantCardTypeDTO.TABLE, title: card.title,
                        columns: new ArrayList<String>(card.columns),
                        rows: card.rows.collect { List<String> row -> new ArrayList<String>(row) as List },
                        source: card.source, asOf: card.asOf, prefilledFields: [])
            }
            if (card.type == AssistantCard.CHOICES) {
                return new AssistantCardDTO(type: AssistantCardTypeDTO.CHOICES, title: card.title,
                        choices: card.choices.collect { AssistantCard.Choice it -> new AssistantCardChoiceDTO(label: it.label, message: it.message) },
                        prefilledFields: [])
            }
            if (card.stepsCard || card.refusalCard) {
                return new AssistantCardDTO(type: card.refusalCard ? AssistantCardTypeDTO.REFUSAL : AssistantCardTypeDTO.STEPS,
                        title: card.title, steps: new ArrayList<String>(card.steps),
                        helpUrl: card.helpUrl, helpTitle: card.helpTitle, helpRelease: card.helpRelease,
                        docsAvailable: card.docsAvailable, canDoForUser: card.canDoForUser, reason: card.reason,
                        accessRight: card.accessRight,
                        accessRightStatus: card.accessRightStatus ? AssistantAccessRightStatusDTO.fromValue(card.accessRightStatus) : null,
                        roles: new ArrayList<String>(card.roles), prefilledFields: [])
            }
            if (card.draftCard) {
                return new AssistantCardDTO(type: AssistantCardTypeDTO.DRAFT, title: card.title, recipients: card.recipients,
                        subject: card.subject, body: card.body, prefilledFields: [])
            }
            if (card.filterCard) {
                return new AssistantCardDTO(type: AssistantCardTypeDTO.FILTER, title: card.title, route: card.route,
                        entity: card.entity, search: card.search, count: card.count, explanation: card.explanation,
                        canSave: card.canSave, prefilledFields: [])
            }
            if (card.conflictsCard) {
                return new AssistantCardDTO(type: AssistantCardTypeDTO.CONFLICTS, title: card.title,
                        conflictCount: card.conflictCount, fromDate: card.fromDate, toDate: card.toDate,
                        siteName: card.siteName, conflicts: card.conflicts.collect { AssistantConflict it -> toDTO(it) },
                        prefilledFields: [])
            }
            if (card.scheduleCard) {
                return new AssistantCardDTO(type: AssistantCardTypeDTO.SCHEDULE, title: card.title, entity: card.entity,
                        entityId: card.entityId, schedule: toDTO(card.schedule), prefilledFields: [])
            }
            return new AssistantCardDTO(type: AssistantCardTypeDTO.LINK, title: card.title, route: card.route, screen: card.screen,
                    entity: card.entity, entityId: card.entityId, prefilledFields: new ArrayList<String>(card.prefilledFields),
                    prefillValues: card.prefillValues ? new LinkedHashMap<String, String>(card.prefillValues) : null)
        }
    }

    private static AssistantScheduleDTO toDTO(AssistantSchedule schedule) {
        return new AssistantScheduleDTO(courseId: schedule.courseId, courseCode: schedule.courseCode,
                courseName: schedule.courseName, places: schedule.places, siteName: schedule.siteName,
                timeZone: schedule.timeZone,
                sessions: schedule.sessions.collect { AssistantSchedule.Session it ->
                    new AssistantScheduleSessionDTO(sessionNumber: it.number, date: it.date, start: it.start, end: it.end,
                            roomId: it.roomId, roomName: it.roomName, tutorContactId: it.tutorContactId,
                            tutorName: it.tutorName, changed: it.changed, unresolved: it.unresolved)
                },
                changes: new ArrayList<String>(schedule.changes), unresolvedCount: schedule.unresolvedCount,
                conflictCount: schedule.conflictCount,
                conflicts: schedule.conflicts.collect { AssistantConflict it -> toDTO(it) })
    }

    private static AssistantConflictDTO toDTO(AssistantConflict conflict) {
        return new AssistantConflictDTO(type: AssistantConflictTypeDTO.fromValue(conflict.type), date: conflict.date,
                name: conflict.name, sessions: conflict.sessions.collect { AssistantConflict.Session it ->
            new AssistantConflictSessionDTO(classId: it.classId, classCode: it.classCode, route: it.route,
                    start: it.start, end: it.end, roomName: it.roomName)
        })
    }
}
