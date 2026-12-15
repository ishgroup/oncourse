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
package ish.oncourse.server.cayenne

import groovy.transform.CompileDynamic
import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.mockito.Mockito

import static org.mockito.Mockito.when

/**
 * CS-669: "Must have completed enrolment in" takes several courses, a student completing any one of them qualifies.
 */
@CompileStatic
class DiscountCourseMustEnrolTest {

    @CompileDynamic
    private static Discount discountRequiring(List<Long> courseIds) {
        Discount discount = Mockito.spy(new Discount())
        Mockito.doReturn(courseIds).when(discount).getCourseIdsMustEnrol()
        return discount
    }

    @CompileDynamic
    private static Enrolment enrolment(Long courseId, boolean completed) {
        Course course = Mockito.mock(Course)
        when(course.getId()).thenReturn(courseId)
        CourseClass courseClass = Mockito.mock(CourseClass)
        when(courseClass.getCourse()).thenReturn(course)
        Enrolment enrolment = Mockito.mock(Enrolment)
        when(enrolment.getCourseClass()).thenReturn(courseClass)
        when(enrolment.isCompleted()).thenReturn(completed)
        return enrolment
    }

    @CompileDynamic
    private static Contact studentWith(List<Enrolment> enrolments) {
        Student student = Mockito.mock(Student)
        when(student.getEnrolments()).thenReturn(enrolments)
        Contact contact = Mockito.mock(Contact)
        when(contact.getStudent()).thenReturn(student)
        return contact
    }

    @Test
    void testNoRequiredCourses() {
        Contact notAStudent = Mockito.mock(Contact)
        Assertions.assertTrue(discountRequiring([]).enrolledAndCompletedOnRequiredCourse(notAStudent))
        Assertions.assertTrue(discountRequiring(null).enrolledAndCompletedOnRequiredCourse(notAStudent))
    }

    @Test
    void testNotAStudent() {
        Assertions.assertFalse(discountRequiring([1L]).enrolledAndCompletedOnRequiredCourse(Mockito.mock(Contact)))
    }

    @Test
    void testCompletedOneOfSeveralCourses() {
        Contact contact = studentWith([enrolment(2L, true)])
        Assertions.assertTrue(discountRequiring([1L, 2L, 3L]).enrolledAndCompletedOnRequiredCourse(contact))
    }

    @Test
    void testCompletedAllCourses() {
        Contact contact = studentWith([enrolment(1L, true), enrolment(2L, true)])
        Assertions.assertTrue(discountRequiring([1L, 2L]).enrolledAndCompletedOnRequiredCourse(contact))
    }

    @Test
    void testEnrolledButNotCompleted() {
        Contact contact = studentWith([enrolment(1L, false), enrolment(2L, false)])
        Assertions.assertFalse(discountRequiring([1L, 2L]).enrolledAndCompletedOnRequiredCourse(contact))
    }

    @Test
    void testCompletedOtherCourseOnly() {
        Contact contact = studentWith([enrolment(4L, true), enrolment(1L, false)])
        Assertions.assertFalse(discountRequiring([1L, 2L]).enrolledAndCompletedOnRequiredCourse(contact))
    }

    /**
     * The replication plugin built before CS-669 calls Discount.getCourseIdMustEnrol()Ljava/lang/Long; statically.
     * Without it every outbound replication run stops on a queued Discount with NoSuchMethodError.
     */
    @Test
    void testLegacyCourseIdMustEnrolSignature() {
        def method = Discount.getMethod("getCourseIdMustEnrol")
        Assertions.assertEquals(Long, method.returnType)
    }

    @Test
    void testLegacyCourseIdMustEnrolValue() {
        Assertions.assertNull(discountRequiring([]).getCourseIdMustEnrol())
        Assertions.assertEquals(7L, discountRequiring([7L]).getCourseIdMustEnrol())
        Assertions.assertEquals(2L, discountRequiring([5L, 2L, 9L]).getCourseIdMustEnrol())
        Assertions.assertEquals(3L, discountRequiring([null, 3L]).getCourseIdMustEnrol())
    }
}
