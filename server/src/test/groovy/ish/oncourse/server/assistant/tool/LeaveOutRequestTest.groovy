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

package ish.oncourse.server.assistant.tool

import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * Only the parts the user asked to leave out of the copied classes are unticked in the Duplicate dialog (A-02, L-06):
 * whole words, a leave-out cue before the part, and negations read as the user meant them.
 */
@CompileStatic
class LeaveOutRequestTest {

    private static void leaves(String text, String part = 'tutors') {
        Assertions.assertTrue(LeaveOutRequest.asked([text], part), "${part}: ${text}".toString())
    }

    private static void keeps(String text, String part = 'tutors') {
        Assertions.assertFalse(LeaveOutRequest.asked([text], part), "${part}: ${text}".toString())
    }

    @Test
    void aCueBeforeThePartLeavesItOut() {
        leaves('Copy the Term 1 classes to start 26 April, without the tutors')
        leaves("don't copy the tutors")
        leaves('Don\u2019t copy the tutors')
        leaves('do not include tutors')
        leaves('no tutors')
        leaves('leave out the tutors')
        leaves('leave the tutors out')
        leaves('Copy them but exclude the tutors.')
        leaves('skip the tutors please')
        leaves('without VET', 'VET fields')
        leaves('without the class notes', 'class notes')
        leaves('no costs', 'budget')
        leaves('without copying the tutors')
        leaves('never copy the tutors')
    }

    @Test
    void aNegatedCueKeepsThePart() {
        keeps("don't leave out the tutors")
        keeps("Don't leave the tutors out")
        keeps('no need to leave out the tutors')
        keeps('keep the tutors')
        keeps('copy the tutors too')
        keeps('with the tutors')
        keeps('No, keep the tutors')
        keeps('not without the tutors')
        keeps('why not keep the tutors')
    }

    @Test
    void aCopyVerbKeepsThePartsUnlessANegatorIsRightBeforeIt() {
        keeps("don't forget to copy the tutors")
        keeps('no problem with the rooms', 'sites and rooms')
        keeps('not happy with the budget', 'budget')
        keeps('no keep the tutors')
        Assertions.assertFalse(LeaveOutRequest.asked(['without the tutors', "don't forget to copy the tutors"], 'tutors'))
    }

    @Test
    void aShortAnswerIsNoLeaveOutRequest() {
        keeps('No, the tutors stay')
        keeps('No, tutors are fine')
        leaves('no tutors, no budget')
        leaves('no tutors, no budget', 'budget')
        leaves('No worries, copy everything except the tutors')
    }

    @Test
    void exceptAfterALeaveOutCueKeepsTheParts() {
        keeps('leave out everything except the tutors')
        keeps('drop everything except the tutors')
        keeps('copy nothing except the tutors')
        leaves('copy everything except the tutors')
    }

    @Test
    void aMentionWithoutACueIsNoRequest() {
        keeps('leave the tutors as they are')
        keeps('Copy the Term 1 classes; the tutors are on leave')
        keeps('Copy the classes at the Sydney campus', 'sites and rooms')
        keeps('everything but the tutors')
    }

    @Test
    void onlyWholeWordsNameAPart() {
        keeps('without the tutorial', 'tutors')
        keeps('without the costume', 'budget')
        keeps('no vetting', 'VET fields')
        keeps('without anything noted', 'class notes')
        // the longest name: the roster overrides, not the tutors
        keeps('without the tutor roster overrides', 'tutors')
        leaves('without the tutor roster overrides', 'tutor roster overrides')
    }

    @Test
    void oneCueCoversAListOfParts() {
        String text = 'without tutors, the budget or the class notes'
        leaves(text, 'tutors')
        leaves(text, 'budget')
        leaves(text, 'class notes')
        keeps(text, 'discounts')

        String mixed = 'without the tutors but keep the rooms'
        leaves(mixed, 'tutors')
        keeps(mixed, 'sites and rooms')
    }

    @Test
    void theLastMentionInTheConversationDecides() {
        Assertions.assertFalse(LeaveOutRequest.asked(['Copy them without tutors', 'Actually, keep the tutors'], 'tutors'))
        Assertions.assertTrue(LeaveOutRequest.asked(['Keep the tutors', 'On second thoughts, no tutors'], 'tutors'))
        Assertions.assertTrue(LeaveOutRequest.asked(['Copy them without tutors', 'Start on 26 April'], 'tutors'))
    }
}
