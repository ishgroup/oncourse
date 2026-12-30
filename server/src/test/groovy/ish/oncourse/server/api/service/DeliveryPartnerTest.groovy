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
package ish.oncourse.server.api.service

import com.google.inject.AbstractModule
import com.google.inject.Injector
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.entity.services.CourseClassService
import ish.oncourse.server.api.v1.model.CourseClassDTO
import ish.oncourse.server.api.v1.model.OutcomeDTO
import ish.oncourse.server.api.v1.model.ParticipantInvolvementTypeDTO
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Outcome
import ish.oncourse.server.deduplication.ContactMergeService
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.types.ParticipantInvolvementType
import org.apache.cayenne.query.SelectById
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito

import javax.ws.rs.ClientErrorException

/**
 * SST-290: delivery partner of a class, inherited and overridden by its outcomes
 */
@DatabaseSetup(value = "ish/oncourse/server/deduplication/dedupeContactDataSet.xml")
class DeliveryPartnerTest extends TestWithDatabase {

    private Injector services
    private CourseClass courseClass
    private Outcome outcome
    private Contact partnerA
    private Contact partnerB
    private OutcomeApiService outcomeService
    private CourseClassApiService classService

    @BeforeEach
    void loadRecords() {
        // the services depend on the permission service, which the test runtime doesn't bind
        services = injector.getInstance(Injector).createChildInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(IPermissionService).toInstance(Mockito.mock(IPermissionService))
            }
        })
        outcomeService = services.getInstance(OutcomeApiService)
        classService = services.getInstance(CourseClassApiService)
        // the budget isn't tested here, and the enrolments in the data set have no invoices to calculate it
        classService.classService = Mockito.mock(CourseClassService)
        outcome = SelectById.query(Outcome, 1L).selectOne(cayenneContext)
        courseClass = outcome.enrolment.courseClass
        courseClass.expectedHours = 10 // required for self-paced classes
        partnerA = company(3L, '51824753556')
        partnerB = company(4L, '53004085616')
        cayenneContext.commitChanges()
    }

    private Contact company(Long id, String abn) {
        Contact contact = SelectById.query(Contact, id).selectOne(cayenneContext)
        contact.isCompany = true
        contact.abn = abn
        contact
    }

    private void setClassPartner() {
        courseClass.deliveryPartner = partnerA
        courseClass.participantInvolvementType = ParticipantInvolvementType.TRAINING
        cayenneContext.commitChanges()
    }

    private static void assertRejected(String property, Closure action) {
        ClientErrorException e = Assertions.assertThrows(ClientErrorException) { action.call() }
        Assertions.assertEquals(property, e.response.entity.propertyName)
    }

    @Test
    void testNoPartner() {
        Assertions.assertNull(outcome.reportedDeliveryPartner)
        Assertions.assertNull(outcome.reportedParticipantInvolvementType)
    }

    @Test
    void testOutcomeShowsClassPartnerWithoutCopyingIt() {
        setClassPartner()

        Assertions.assertEquals(partnerA, outcome.reportedDeliveryPartner)
        Assertions.assertEquals('51824753556', outcome.reportedDeliveryPartner.abn)
        Assertions.assertEquals(ParticipantInvolvementType.TRAINING, outcome.reportedParticipantInvolvementType)

        OutcomeDTO dto = outcomeService.toRestModel(outcome)
        Assertions.assertEquals(partnerA.id, dto.deliveryPartnerId)
        Assertions.assertEquals(partnerA.fullName, dto.deliveryPartnerName)
        Assertions.assertEquals('51824753556', dto.deliveryPartnerAbn)
        Assertions.assertEquals(ParticipantInvolvementTypeDTO.TRAINING, dto.participantInvolvementType)

        outcomeService.validateModelBeforeSave(dto, cayenneContext, outcome.id)
        outcomeService.toCayenneModel(dto, outcome)
        cayenneContext.commitChanges()
        Assertions.assertNull(outcome.deliveryPartner)
        Assertions.assertNull(outcome.participantInvolvementType)

        courseClass.deliveryPartner = partnerB
        cayenneContext.commitChanges()
        Assertions.assertEquals(partnerB.id, outcomeService.toRestModel(outcome).deliveryPartnerId)
    }

    @Test
    void testOutcomeOverridesOnlyInvolvementType() {
        setClassPartner()

        OutcomeDTO dto = outcomeService.toRestModel(outcome)
        dto.participantInvolvementType = ParticipantInvolvementTypeDTO.ASSESSMENT
        outcomeService.validateModelBeforeSave(dto, cayenneContext, outcome.id)
        outcomeService.toCayenneModel(dto, outcome)
        cayenneContext.commitChanges()

        Assertions.assertEquals(partnerA, outcome.deliveryPartner)
        Assertions.assertEquals(ParticipantInvolvementType.ASSESSMENT, outcome.participantInvolvementType)
    }

    @Test
    void testOutcomeOverridesAndClears() {
        setClassPartner()

        OutcomeDTO dto = outcomeService.toRestModel(outcome)
        dto.deliveryPartnerId = partnerB.id
        dto.participantInvolvementType = ParticipantInvolvementTypeDTO.ASSESSMENT
        outcomeService.validateModelBeforeSave(dto, cayenneContext, outcome.id)
        outcomeService.toCayenneModel(dto, outcome)
        cayenneContext.commitChanges()

        Assertions.assertEquals(partnerB, outcome.reportedDeliveryPartner)
        Assertions.assertEquals(ParticipantInvolvementType.ASSESSMENT, outcome.reportedParticipantInvolvementType)
        Assertions.assertEquals('53004085616', outcomeService.toRestModel(outcome).deliveryPartnerAbn)

        savePartner(null, null, true)
        assertNoPartnerReported()
    }

    private void savePartner(Long partnerId, ParticipantInvolvementTypeDTO type, Boolean noDeliveryPartner) {
        OutcomeDTO dto = outcomeService.toRestModel(outcome)
        dto.deliveryPartnerId = partnerId
        dto.participantInvolvementType = type
        dto.noDeliveryPartner = noDeliveryPartner
        outcomeService.validateModelBeforeSave(dto, cayenneContext, outcome.id)
        outcomeService.toCayenneModel(dto, outcome)
        cayenneContext.commitChanges()
    }

    private void assertNoPartnerReported() {
        Outcome saved = SelectById.query(Outcome, outcome.id).selectOne(cayenneService.newContext)
        Assertions.assertNull(saved.reportedDeliveryPartner)
        Assertions.assertNull(saved.reportedParticipantInvolvementType)
        OutcomeDTO dto = outcomeService.toRestModel(saved)
        Assertions.assertNull(dto.deliveryPartnerId)
        Assertions.assertNull(dto.deliveryPartnerName)
        Assertions.assertNull(dto.deliveryPartnerAbn)
        Assertions.assertNull(dto.participantInvolvementType)
    }

    @Test
    void testOutcomeClearsInheritedPartner() {
        setClassPartner()

        savePartner(null, null, true)
        assertNoPartnerReported()

        // saving again and changing the class don't bring the partner back
        savePartner(null, null, true)
        courseClass.deliveryPartner = partnerB
        cayenneContext.commitChanges()
        assertNoPartnerReported()

        // a partner set directly, e.g. by a script, is reported
        outcome.deliveryPartner = partnerA
        outcome.participantInvolvementType = ParticipantInvolvementType.ASSESSMENT
        Assertions.assertEquals(partnerA, outcome.reportedDeliveryPartner)
        Assertions.assertEquals(ParticipantInvolvementType.ASSESSMENT, outcome.reportedParticipantInvolvementType)

        // the outcome follows the class again after its partner is selected
        savePartner(partnerB.id, ParticipantInvolvementTypeDTO.TRAINING, false)
        Assertions.assertNull(outcome.deliveryPartner)
        Assertions.assertEquals(partnerB, outcome.reportedDeliveryPartner)
        courseClass.deliveryPartner = partnerA
        cayenneContext.commitChanges()
        Assertions.assertEquals(partnerA, outcome.reportedDeliveryPartner)
    }

    @Test
    void testOutcomeSavedWithoutPartnerInheritsLaterClassPartner() {
        savePartner(null, null, false)
        setClassPartner()
        Assertions.assertEquals(partnerA, outcome.reportedDeliveryPartner)
    }

    @Test
    void testClearedOutcomeInheritsPartnerSetAfterClassHadNone() {
        setClassPartner()
        savePartner(null, null, true)

        courseClass.deliveryPartner = null
        courseClass.participantInvolvementType = null
        cayenneContext.commitChanges()
        savePartner(null, null, null)

        setClassPartner()
        Assertions.assertEquals(partnerA, outcome.reportedDeliveryPartner)
    }

    @Test
    void testUpdateWithoutPartnerFieldsKeepsInheritance() {
        setClassPartner()
        savePartner(null, null, null)
        Assertions.assertEquals(partnerA, outcome.reportedDeliveryPartner)
        Assertions.assertEquals(ParticipantInvolvementType.TRAINING, outcome.reportedParticipantInvolvementType)

        savePartner(null, null, true)
        savePartner(null, null, null)
        assertNoPartnerReported()
    }

    @Test
    void testNewOutcomeFollowsClass() {
        setClassPartner()

        OutcomeDTO dto = outcomeService.toRestModel(outcome)
        dto.deliveryPartnerId = null
        dto.participantInvolvementType = null
        Outcome created = outcomeService.toCayenneModel(dto, cayenneContext.newObject(Outcome))
        Assertions.assertEquals(partnerA, created.reportedDeliveryPartner)
    }

    @Test
    void testClassSetAndClear() {
        CourseClassDTO dto = classService.toRestModel(courseClass)
        Assertions.assertNull(dto.deliveryPartnerId)

        dto.deliveryPartnerId = partnerA.id
        dto.participantInvolvementType = ParticipantInvolvementTypeDTO.TRAINING_AND_ASSESSMENT
        classService.validateModelBeforeSave(dto, cayenneContext, courseClass.id)
        classService.toCayenneModel(dto, courseClass)
        cayenneContext.commitChanges()

        CourseClassDTO saved = classService.toRestModel(courseClass)
        Assertions.assertEquals(partnerA.id, saved.deliveryPartnerId)
        Assertions.assertEquals(partnerA.fullName, saved.deliveryPartnerName)
        Assertions.assertEquals('51824753556', saved.deliveryPartnerAbn)
        Assertions.assertEquals(ParticipantInvolvementTypeDTO.TRAINING_AND_ASSESSMENT, saved.participantInvolvementType)

        saved.deliveryPartnerId = null
        saved.participantInvolvementType = null
        classService.validateModelBeforeSave(saved, cayenneContext, courseClass.id)
        classService.toCayenneModel(saved, courseClass)
        cayenneContext.commitChanges()
        Assertions.assertNull(courseClass.deliveryPartner)
        Assertions.assertNull(courseClass.participantInvolvementType)
    }

    @Test
    void testValidation() {
        OutcomeDTO outcomeDTO = outcomeService.toRestModel(outcome)
        CourseClassDTO classDTO = classService.toRestModel(courseClass)
        [[outcomeDTO, outcomeService, outcome.id], [classDTO, classService, courseClass.id]].each { dto, service, id ->
            dto.deliveryPartnerId = partnerA.id
            assertRejected('participantInvolvementType') { service.validateModelBeforeSave(dto, cayenneContext, id) }

            dto.participantInvolvementType = ParticipantInvolvementTypeDTO.TRAINING
            dto.deliveryPartnerId = null
            assertRejected('deliveryPartnerId') { service.validateModelBeforeSave(dto, cayenneContext, id) }

            dto.deliveryPartnerId = 1L
            assertRejected('deliveryPartnerId') { service.validateModelBeforeSave(dto, cayenneContext, id) }

            dto.deliveryPartnerId = 99999L
            assertRejected('deliveryPartnerId') { service.validateModelBeforeSave(dto, cayenneContext, id) }
        }
    }

    @Test
    void testSavedPartnerWhichIsNoLongerCompany() {
        setClassPartner()
        partnerA.isCompany = false
        cayenneContext.commitChanges()

        classService.validateModelBeforeSave(classService.toRestModel(courseClass), cayenneContext, courseClass.id)
        outcomeService.validateModelBeforeSave(outcomeService.toRestModel(outcome), cayenneContext, outcome.id)
    }

    @Test
    void testPartnerCannotBeDeleted() {
        ContactApiService contactService = services.getInstance(ContactApiService)
        contactService.validateModelBeforeRemove(partnerA)

        setClassPartner()
        assertRejected('deliveryPartnerClasses') { contactService.validateModelBeforeRemove(partnerA) }

        outcome.deliveryPartner = partnerB
        outcome.participantInvolvementType = ParticipantInvolvementType.ASSESSMENT
        cayenneContext.commitChanges()
        assertRejected('deliveryPartnerOutcomes') { contactService.validateModelBeforeRemove(partnerB) }
    }

    @Test
    void testMergeMovesPartnerLinks() {
        setClassPartner()
        outcome.deliveryPartner = partnerA
        outcome.participantInvolvementType = ParticipantInvolvementType.ASSESSMENT
        cayenneContext.commitChanges()

        injector.getInstance(ContactMergeService).merge(partnerB, partnerA, [:])

        def context = cayenneService.newContext
        Assertions.assertEquals(partnerB.id, SelectById.query(CourseClass, courseClass.id).selectOne(context).deliveryPartner.id)
        Assertions.assertEquals(partnerB.id, SelectById.query(Outcome, outcome.id).selectOne(context).deliveryPartner.id)
    }
}
