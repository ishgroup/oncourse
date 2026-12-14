/**
 * Copyright ish group pty ltd. All rights reserved. http://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */
package ish.oncourse.server.lifecycle

import groovy.transform.CompileDynamic
import groovy.transform.CompileStatic
import ish.TestWithDatabase
import ish.DatabaseSetup
import ish.common.types.*
import ish.oncourse.server.ISHDataContext
import ish.oncourse.common.SystemEvent
import ish.oncourse.server.cayenne.*
import ish.oncourse.server.integration.EventService
import ish.oncourse.server.integration.OnCourseEventListener
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.PersistenceState
import org.apache.cayenne.access.DataContext
import org.apache.cayenne.annotation.PreRemove
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.query.SelectById
import org.apache.cayenne.query.SelectQuery
import org.apache.commons.lang3.time.DateUtils
import org.dbunit.dataset.ReplacementDataSet
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito

@CompileStatic
@DatabaseSetup(value = "ish/oncourse/server/lifecycle/enrolmentLifecycleTest.xml")
class EnrolmentLifecycleListenerTest extends TestWithDatabase {

    @Override
    protected void dataSourceReplaceValues(ReplacementDataSet rDataSet) {
        Date start1 = DateUtils.addDays(new Date(), -2)
        Date start2 = DateUtils.addDays(new Date(), -2)
        rDataSet.addReplacementObject("[start_date1]", start1)
        rDataSet.addReplacementObject("[start_date2]", start2)
        rDataSet.addReplacementObject("[end_date1]", DateUtils.addHours(start1, 2))
        rDataSet.addReplacementObject("[end_date2]", DateUtils.addHours(start2, 2))
        rDataSet.addReplacementObject("[null]", null)
    }
    
    @Test
    void testUnsubscribeWaitingList() {
        Course course1 = SelectById.query(Course.class, 1).selectOne(cayenneContext)
        Course course2 = SelectById.query(Course.class, 2).selectOne(cayenneContext)

        CourseClass courseClass1 = SelectById.query(CourseClass.class, 1).selectOne(cayenneContext)
        SelectById.query(CourseClass.class, 2).selectOne(cayenneContext)

        Student student = SelectById.query(Student.class, 1).selectOne(cayenneContext)

        Expression studentCourse1WaitListQualifier = WaitingList.COURSE.eq(course1).andExp(WaitingList.STUDENT.eq(student))
        Expression studentCourse2WaitListQualifier = WaitingList.COURSE.eq(course2).andExp(WaitingList.STUDENT.eq(student))

        Assertions.assertEquals(2, cayenneContext.select(SelectQuery.query(WaitingList.class)).size())

        Enrolment enrol1 = cayenneContext.newObject(Enrolment.class)
        enrol1.setStudent(student)
        enrol1.setCourseClass(courseClass1)
        enrol1.setEligibilityExemptionIndicator(false)
        enrol1.setSource(PaymentSource.SOURCE_ONCOURSE)
        enrol1.setStudyReason(StudyReason.STUDY_REASON_NOT_STATED)
        enrol1.setVetFeeIndicator(false)
        enrol1.setVetIsFullTime(false)
        enrol1.setStatus(EnrolmentStatus.IN_TRANSACTION)

        cayenneContext.commitChanges()

        Assertions.assertFalse(cayenneContext.select(SelectQuery.query(WaitingList.class, studentCourse1WaitListQualifier)).isEmpty())

        enrol1.setStatus(EnrolmentStatus.SUCCESS)

        cayenneContext.commitChanges()

        Assertions.assertTrue(cayenneContext.select(SelectQuery.query(WaitingList.class, studentCourse1WaitListQualifier)).isEmpty())
        Assertions.assertFalse(cayenneContext.select(SelectQuery.query(WaitingList.class, studentCourse2WaitListQualifier)).isEmpty())
        Assertions.assertEquals(1, cayenneContext.select(SelectQuery.query(WaitingList.class)).size())
    }

    /**
     * Enrolments received by inbound replication are committed in non-replicating context,
     * waiting lists must be deleted in context which queues the deletion for replication.
     */
    @Test
    void testUnsubscribeWaitingListForReplicatedEnrolment() {
        WaitingListRemovalListener listener = new WaitingListRemovalListener()
        cayenneService.addListener(listener)

        DataContext inboundContext = cayenneService.getNewNonReplicatingContext()

        Course course1 = SelectById.query(Course.class, 1).selectOne(inboundContext)
        CourseClass courseClass1 = SelectById.query(CourseClass.class, 1).selectOne(inboundContext)
        Student student = SelectById.query(Student.class, 1).selectOne(inboundContext)

        Expression studentCourse1WaitListQualifier = WaitingList.COURSE.eq(course1).andExp(WaitingList.STUDENT.eq(student))
        Assertions.assertFalse(inboundContext.select(SelectQuery.query(WaitingList.class, studentCourse1WaitListQualifier)).isEmpty())

        Enrolment enrol = inboundContext.newObject(Enrolment.class)
        enrol.setStudent(student)
        enrol.setCourseClass(courseClass1)
        enrol.setEligibilityExemptionIndicator(false)
        enrol.setSource(PaymentSource.SOURCE_WEB)
        enrol.setStudyReason(StudyReason.STUDY_REASON_NOT_STATED)
        enrol.setVetFeeIndicator(false)
        enrol.setVetIsFullTime(false)
        enrol.setStatus(EnrolmentStatus.IN_TRANSACTION)

        inboundContext.commitChanges()

        Assertions.assertFalse(cayenneService.getNewContext().select(SelectQuery.query(WaitingList.class, studentCourse1WaitListQualifier)).isEmpty())

        // web enrolment status is updated by next replication of the enrolment
        enrol.setStatus(EnrolmentStatus.SUCCESS)

        inboundContext.commitChanges()

        Assertions.assertTrue(cayenneService.getNewContext().select(SelectQuery.query(WaitingList.class, studentCourse1WaitListQualifier)).isEmpty())
        Assertions.assertEquals([true], listener.queueingFlags, "Check waiting list is deleted in replicating context")
    }

    static class WaitingListRemovalListener {
        List<Boolean> queueingFlags = []

        @PreRemove(value = WaitingList.class)
        void preRemove(WaitingList waitingList) {
            queueingFlags.add(((ISHDataContext) waitingList.getObjectContext()).getIsRecordQueueingEnabled())
        }
    }


    @Test
    void testCancelEnrolmentWithCertificates() {
        Student student1 = SelectById.query(Student.class, 1).selectOne(cayenneContext)
        Student student2 = SelectById.query(Student.class, 2).selectOne(cayenneContext)

        CourseClass courseClass1 = SelectById.query(CourseClass.class, 1).selectOne(cayenneContext)

        Enrolment enrol1 = cayenneContext.newObject(Enrolment.class)
        enrol1.setStudent(student1)
        enrol1.setCourseClass(courseClass1)
        enrol1.setEligibilityExemptionIndicator(false)
        enrol1.setSource(PaymentSource.SOURCE_ONCOURSE)
        enrol1.setStudyReason(StudyReason.STUDY_REASON_NOT_STATED)
        enrol1.setVetFeeIndicator(false)
        enrol1.setVetIsFullTime(false)
        enrol1.setStatus(EnrolmentStatus.IN_TRANSACTION)
        enrol1.setConfirmationStatus(ConfirmationStatus.NOT_SENT)
        enrol1.setAttendanceType(CourseClassAttendanceType.NO_INFORMATION)

        cayenneContext.commitChanges()

        Enrolment enrol2 = cayenneContext.newObject(Enrolment.class)
        enrol2.setStudent(student2)
        enrol2.setCourseClass(courseClass1)
        enrol2.setEligibilityExemptionIndicator(false)
        enrol2.setSource(PaymentSource.SOURCE_ONCOURSE)
        enrol2.setStudyReason(StudyReason.STUDY_REASON_NOT_STATED)
        enrol2.setVetFeeIndicator(false)
        enrol2.setVetIsFullTime(false)
        enrol2.setStatus(EnrolmentStatus.IN_TRANSACTION)
        enrol2.setConfirmationStatus(ConfirmationStatus.NOT_SENT)
        enrol2.setAttendanceType(CourseClassAttendanceType.NO_INFORMATION)

        cayenneContext.commitChanges()

        enrol1.setStatus(EnrolmentStatus.SUCCESS)
        enrol1.setStatus(EnrolmentStatus.SUCCESS)

        cayenneContext.commitChanges()

        enrol1.setPersistenceState(PersistenceState.HOLLOW)
        enrol2.setPersistenceState(PersistenceState.HOLLOW)
        Assertions.assertFalse(enrol1.getOutcomes().isEmpty())
        Assertions.assertFalse(enrol2.getOutcomes().isEmpty())

        Certificate cert = cayenneContext.newObject(Certificate.class)
        cert.setCertificateNumber(1L)
        cert.setAwardedOn(cert.getCreatedOn().toLocalDate())
        cert.setIsQualification(true)
        cert.setStudent(student1)

        CertificateOutcome co = cayenneContext.newObject(CertificateOutcome.class)
        co.setCertificate(cert)
        co.setOutcome(enrol1.getOutcomes().get(0))

        cayenneContext.commitChanges()

        enrol1.setStatus(EnrolmentStatus.CANCELLED)
        enrol2.setStatus(EnrolmentStatus.CANCELLED)

        cayenneContext.commitChanges()

        enrol1.setPersistenceState(PersistenceState.HOLLOW)
        enrol2.setPersistenceState(PersistenceState.HOLLOW)

        enrol1 = SelectById.query(Enrolment, enrol1.objectId).selectOne(cayenneContext)
        enrol2 = SelectById.query(Enrolment, enrol2.objectId).selectOne(cayenneContext)

        // do not delete outcomes when user perform cancel/refund
        Assertions.assertFalse(enrol1.getOutcomes().isEmpty())
        Assertions.assertNotNull(enrol1.getOutcomes().get(0).getCertificateOutcomes())
        Assertions.assertFalse(enrol2.getOutcomes().isEmpty())
    }

    /**
     * A web enrolment replicated while its payment was in progress arrives as IN_TRANSACTION
     * and is updated to SUCCESS by a later replication: the confirmation event must be posted then.
     */
    @CompileDynamic
    @Test
    void testEnrolmentSuccessfulEventWhenReplicatedWebEnrolmentBecomesSuccessful() {
        OnCourseEventListener listener = registerEnrolmentSuccessfulListener()
        DataContext inboundContext = cayenneService.getNewNonReplicatingContext()

        Enrolment enrol = newEnrolment(inboundContext, PaymentSource.SOURCE_WEB, EnrolmentStatus.IN_TRANSACTION)
        inboundContext.commitChanges()
        Mockito.verify(listener, Mockito.never()).dispatchEvent(Mockito.any())

        enrol.setStatus(EnrolmentStatus.SUCCESS)
        inboundContext.commitChanges()

        ArgumentCaptor<SystemEvent> event = ArgumentCaptor.forClass(SystemEvent.class)
        Mockito.verify(listener, Mockito.times(1)).dispatchEvent(event.capture())
        Assertions.assertEquals(SystemEventType.ENROLMENT_SUCCESSFUL, event.value.eventType)
        // SystemEvent keeps ObjectIds of Cayenne objects
        Assertions.assertEquals(enrol.objectId, event.value.value)

        // further changes of the successful enrolment don't post it again
        enrol.setConfirmationStatus(ConfirmationStatus.SENT)
        inboundContext.commitChanges()
        Mockito.verify(listener, Mockito.times(1)).dispatchEvent(Mockito.any())
    }

    /**
     * A web enrolment replicated as SUCCESS gets the event once, from postPersist.
     */
    @CompileDynamic
    @Test
    void testEnrolmentSuccessfulEventPostedOnceForWebEnrolmentCreatedSuccessful() {
        OnCourseEventListener listener = registerEnrolmentSuccessfulListener()
        DataContext inboundContext = cayenneService.getNewNonReplicatingContext()

        newEnrolment(inboundContext, PaymentSource.SOURCE_WEB, EnrolmentStatus.SUCCESS)
        inboundContext.commitChanges()

        Mockito.verify(listener, Mockito.times(1)).dispatchEvent(Mockito.any())
    }

    /**
     * Office checkout posts the event itself, the status listener must not post it for non-web enrolments.
     */
    @CompileDynamic
    @Test
    void testNoEnrolmentSuccessfulEventForOfficeEnrolmentBecomingSuccessful() {
        OnCourseEventListener listener = registerEnrolmentSuccessfulListener()

        Enrolment enrol = newEnrolment(cayenneContext, PaymentSource.SOURCE_ONCOURSE, EnrolmentStatus.IN_TRANSACTION)
        cayenneContext.commitChanges()
        enrol.setStatus(EnrolmentStatus.SUCCESS)
        cayenneContext.commitChanges()

        Mockito.verify(listener, Mockito.never()).dispatchEvent(Mockito.any())
    }

    private OnCourseEventListener registerEnrolmentSuccessfulListener() {
        OnCourseEventListener listener = Mockito.mock(OnCourseEventListener.class)
        injector.getInstance(EventService.class).registerListener(listener, SystemEventType.ENROLMENT_SUCCESSFUL)
        return listener
    }

    private static Enrolment newEnrolment(ObjectContext context, PaymentSource source, EnrolmentStatus status) {
        Enrolment enrol = context.newObject(Enrolment.class)
        enrol.setStudent(SelectById.query(Student.class, 1).selectOne(context))
        enrol.setCourseClass(SelectById.query(CourseClass.class, 1).selectOne(context))
        enrol.setEligibilityExemptionIndicator(false)
        enrol.setSource(source)
        enrol.setStudyReason(StudyReason.STUDY_REASON_NOT_STATED)
        enrol.setVetFeeIndicator(false)
        enrol.setVetIsFullTime(false)
        enrol.setStatus(status)
        enrol.setConfirmationStatus(ConfirmationStatus.NOT_SENT)
        enrol.setAttendanceType(CourseClassAttendanceType.NO_INFORMATION)
        return enrol
    }
}
