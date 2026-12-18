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

import com.google.inject.AbstractModule
import com.google.inject.Guice
import com.google.inject.Provider
import groovy.json.JsonSlurper
import groovy.transform.CompileStatic
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.aql.AqlService
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.cayenne.Audit
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.types.AuditAction
import ish.oncourse.types.AuditSource
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import javax.ws.rs.HttpMethod
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Audit-log questions: search_audit_log lists the audit log as the Audit log screen does, only for users who may view
 * it, marks the onCourse Assistant's changes, shows the date range and the "as of" time, and never returns secrets,
 * personal data the college doesn't allow, or details of deny-listed areas. Entries, users and roles: see
 * assistantAuditDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantAuditDataSet.xml')
class SearchAuditLogToolTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long ALDO_ID = 2L
    private static final Long TINA_ID = 3L

    private static final ZoneId SYDNEY = ZoneId.of('Australia/Sydney')
    // a Thursday: last week is 2026-11-23 to 2026-11-29
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 12, 3, 12, 0, 0, 0, SYDNEY)

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private SearchAuditLogTool tool

    @BeforeEach
    void createPermissionService() {
        users = mock(ISystemUserService)
        preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantStudentDataAllowed(false)

        // permissions of the real REST API, as configured in application.yml
        PermissionServiceFactory factory = new PermissionServiceFactory()
        factory.setApiPackage('ish.oncourse.server.api.v1.service')
        IPermissionService[] created = new IPermissionService[1]
        ISystemUserService currentUsers = users
        permissionService = factory.createPermissionService(Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ISystemUserService).toInstance(currentUsers)
                bind(IPermissionService).toProvider(new Provider<IPermissionService>() {
                    @Override
                    IPermissionService get() {
                        return created[0]
                    }
                })
            }
        }))
        created[0] = permissionService
        tool = new SearchAuditLogTool(injector.getInstance(ICayenneService), permissionService, preferences,
                Clock.fixed(NOW.toInstant(), SYDNEY))
    }

    private ModelToolResult search(Map<String, Object> input) {
        Map<String, Object> full = [period: '', from: '', to: '', entity: '', recordId: '', user: '', source: '', field: ''] as Map<String, Object>
        full.putAll(input)
        AssistantToolExecutor executor = new AssistantToolExecutor(permissionService, preferences,
                injector.getInstance(ICayenneService), new AssistantToolRegistry([tool as AssistantTool]))
        return executor.execute(new ModelToolCall('call-1', SearchAuditLogTool.NAME, full), false)
    }

    @Test
    void auditorGetsWhenWhoAndWhatWithLinks() {
        loginAs(ALDO_ID)

        ModelToolResult result = search([period: 'last week'] as Map<String, Object>)

        Assertions.assertFalse(result.error, result.content)
        Map data = data(result)
        // the date range searched and the "as of" time
        Assertions.assertEquals('2026-12-03T12:00:00+11:00', data.asOf)
        Map searched = data.searched as Map
        Assertions.assertEquals('2026-11-23T00:00:00+11:00', searched.from)
        Assertions.assertEquals('2026-11-30T00:00:00+11:00', searched.until)
        Assertions.assertEquals('last week', searched.period)
        Assertions.assertEquals('Australia/Sydney', searched.timeZone)
        Assertions.assertEquals(false, data.truncated)

        // every entry of the week, newest first, as the Audit log screen lists them
        List<Map> entries = data.entries as List<Map>
        Assertions.assertEquals([5, 4, 3, 2, 1], entries*.auditId)
        Assertions.assertEquals(5, data.shown)

        Map byTina = entries.find { Map it -> it.auditId == 1 }
        Assertions.assertEquals('2026-11-25T10:00:00+11:00', byTina.when)
        Assertions.assertEquals('Tina Booker', byTina.who)
        Assertions.assertEquals('User', byTina.source)
        Assertions.assertEquals(false, byTina.madeByAssistant)
        Assertions.assertEquals(AuditAction.UPDATE.displayName, byTina.action)
        Assertions.assertEquals('CourseClass', byTina.entity)
        Assertions.assertEquals(1, byTina.recordId)
        // a user's change records the fields, not their values
        Assertions.assertEquals(['feeExGst', 'maximumPlaces'], byTina.changedFields)
        Assertions.assertNull(byTina.changes)
        Assertions.assertEquals([entity: 'CourseClass', reference: 'ATT1-123'], byTina.link)
        // the course name tells the model which class it is
        Assertions.assertEquals('class ATT1-123 (Basic computer skills)', byTina.record)
        // the user is named by who, their email is left out of the message
        Assertions.assertEquals('Updated fields: feeExGst,maximumPlaces', byTina.message)

        Map byAssistant = entries.find { Map it -> it.auditId == 2 }
        Assertions.assertEquals('onCourse Administrator', byAssistant.who)
        Assertions.assertEquals('Assistant', byAssistant.source)
        Assertions.assertEquals(true, byAssistant.madeByAssistant)
        Assertions.assertEquals([[field: 'feeExGst', before: '200.00', after: '220.00']], byAssistant.changes)
        Assertions.assertEquals('Raise the ATT1-123 fee to 220', byAssistant.request)
        Assertions.assertEquals([entity: 'CourseClass', reference: 'ATT1-123'], byAssistant.link)
    }

    @Test
    void userWithoutAuditLogRightsIsToldWhichRoleCan() {
        loginAs(TINA_ID)

        ModelToolResult result = search([period: 'last week'] as Map<String, Object>)

        Assertions.assertTrue(result.error, result.content)
        Assertions.assertTrue(result.content.contains("the user's role doesn't allow this"), result.content)
        Assertions.assertTrue(result.content.contains('Roles that allow it: Auditor.'), result.content)
        Assertions.assertFalse(result.content.contains('feeExGst'), result.content)
    }

    @Test
    void adminMayReadTheAuditLog() {
        loginAs(ADMIN_ID)

        ModelToolResult result = search([period: 'last week'] as Map<String, Object>)

        Assertions.assertFalse(result.error, result.content)
        Assertions.assertEquals([5, 4, 3, 2, 1], (data(result).entries as List<Map>)*.auditId)
    }

    @Test
    void findsTheChangesTheAssistantMade() {
        loginAs(ALDO_ID)

        Map data = data(search([period: 'last week', source: 'ASSISTANT'] as Map<String, Object>))

        List<Map> entries = data.entries as List<Map>
        Assertions.assertEquals([5, 3, 2], entries*.auditId)
        Assertions.assertTrue(entries.every { Map it -> it.madeByAssistant == true })
        Assertions.assertEquals([source: 'ASSISTANT'], data.filters)
    }

    @Test
    void findsWhoChangedAFee() {
        loginAs(ALDO_ID)

        Map data = data(search([period: 'last week', entity: 'courseclass', recordId: '1', field: 'fee'] as Map<String, Object>))

        Assertions.assertEquals([2, 1], (data.entries as List<Map>)*.auditId)
        Assertions.assertEquals([entity: 'CourseClass', recordId: '1', field: 'fee'], data.filters)
    }

    @Test
    void findsTheChangesOfAUser() {
        loginAs(ALDO_ID)

        Map data = data(search([period: 'last 30 days', user: 'tina'] as Map<String, Object>))

        Assertions.assertEquals([7, 1, 6], (data.entries as List<Map>)*.auditId)
    }

    @Test
    void personalDataIsWithheldWhileStudentDataIsNotAllowed() {
        loginAs(ALDO_ID)

        ModelToolResult result = search([period: 'last week', entity: 'Contact'] as Map<String, Object>)

        Assertions.assertFalse(result.error, result.content)
        Map entry = (data(result).entries as List<Map>)[0]
        Assertions.assertEquals(3, entry.auditId)
        Assertions.assertEquals(true, entry.madeByAssistant)
        Assertions.assertEquals(['email'], entry.changedFields)
        Assertions.assertEquals(SearchAuditLogTool.STUDENT_DATA_WITHHELD, entry.withheld)
        Assertions.assertNull(entry.changes)
        Assertions.assertNull(entry.request)
        Assertions.assertNull(entry.message)
        Assertions.assertNull(entry.record)
        ['jane@', 'Jane', 'Smith'].each { String it ->
            Assertions.assertFalse(result.content.contains(it), "${it} in ${result.content}".toString())
        }
    }

    @Test
    void personalDataIsReturnedWhenStudentDataIsAllowed() {
        preferences.setAssistantStudentDataAllowed(true)
        loginAs(ALDO_ID)

        Map entry = (data(search([period: 'last week', entity: 'Contact'] as Map<String, Object>)).entries as List<Map>)[0]

        Assertions.assertNull(entry.withheld)
        Assertions.assertEquals([[field: 'email', before: 'jane@old.example.com', after: 'jane@example.com']], entry.changes)
        Assertions.assertEquals('Change the email of Jane Smith', entry.request)
        Assertions.assertEquals('Jane Smith', entry.record)
        Assertions.assertEquals([entity: 'Contact', reference: '1'], entry.link)
    }

    @Test
    void secretValuesAreNeverReturned() {
        preferences.setAssistantStudentDataAllowed(true)
        loginAs(ALDO_ID)

        ModelToolResult result = search([period: 'last week', entity: 'Site'] as Map<String, Object>)

        Map entry = (data(result).entries as List<Map>)[0]
        Assertions.assertEquals(5, entry.auditId)
        // recorded unmasked under older rules: masked again on reading
        Assertions.assertEquals([[field: 'apiKey', hidden: 'secret, never shown'],
                                 [field: 'name', before: 'Old campus', after: 'Main campus']], entry.changes)
        Assertions.assertFalse(result.content.contains('SECRET-KEY'), result.content)
    }

    @Test
    void deniedAreasShowWhenWhoAndWhatOnly() {
        preferences.setAssistantStudentDataAllowed(true)
        loginAs(ADMIN_ID)

        ModelToolResult result = search([period: 'last week', entity: 'PaymentIn'] as Map<String, Object>)

        Map entry = (data(result).entries as List<Map>)[0]
        Assertions.assertEquals(4, entry.auditId)
        Assertions.assertEquals('PaymentIn', entry.entity)
        Assertions.assertEquals(33, entry.recordId)
        Assertions.assertEquals('onCourse Administrator', entry.who)
        Assertions.assertTrue((entry.withheld as String).contains(AssistantDenyList.PAYMENTS), entry.withheld as String)
        Assertions.assertNull(entry.changedFields)
        Assertions.assertNull(entry.message)
        Assertions.assertNull(entry.link)

        // nor are its fields searched
        Map byField = data(search([period: 'last week', entity: 'PaymentIn', field: 'amount'] as Map<String, Object>))
        Assertions.assertEquals([], byField.entries)
    }

    @Test
    void datesAreSearchedFromTheStartOfTheFirstToTheEndOfTheLastDay() {
        loginAs(ALDO_ID)

        Map data = data(search([from: '2026-11-20', to: '2026-11-20'] as Map<String, Object>))

        Assertions.assertEquals([6], (data.entries as List<Map>)*.auditId)
        Map searched = data.searched as Map
        Assertions.assertEquals('2026-11-20T00:00:00+11:00', searched.from)
        Assertions.assertEquals('2026-11-21T00:00:00+11:00', searched.until)
        Assertions.assertEquals('2026-11-20 to 2026-11-20', searched.period)
    }

    @Test
    void withoutDatesTheLastSevenDaysAreSearched() {
        loginAs(ALDO_ID)

        Map data = data(search([:] as Map<String, Object>))

        List<Map> entries = data.entries as List<Map>
        Assertions.assertEquals([7, 5, 4], entries*.auditId)
        // without student data, the message of a created record, which has its summary, is left out; an update's isn't
        Assertions.assertNull(entries[0].message)
        Assertions.assertEquals('Updated fields: apiKey,name', entries[1].message)
        Map searched = data.searched as Map
        Assertions.assertEquals('2026-11-27T00:00:00+11:00', searched.from)
        Assertions.assertEquals('2026-12-03T12:00:00+11:00', searched.until)
        Assertions.assertEquals(SearchAuditLogTool.DEFAULT_PERIOD, searched.period)
    }

    @Test
    void resultsAreTruncatedToTheNewestEntries() {
        (0..<30).each { int i ->
            Audit audit = cayenneContext.newObject(Audit)
            audit.created = Date.from(ZonedDateTime.of(2026, 11, 10, 10, i, 0, 0, SYDNEY).toInstant())
            audit.action = AuditAction.UPDATE
            audit.entityIdentifier = 'Room'
            audit.entityId = 5L
            audit.source = AuditSource.USER
            audit.message = 'Updated fields: name'
        }
        cayenneContext.commitChanges()
        loginAs(ALDO_ID)

        Map data = data(search([from: '2026-11-10', to: '2026-11-10'] as Map<String, Object>))

        List<Map> entries = data.entries as List<Map>
        Assertions.assertEquals(SearchAuditLogTool.MAX_ENTRIES, entries.size())
        Assertions.assertEquals(SearchAuditLogTool.MAX_ENTRIES, data.shown)
        Assertions.assertEquals(true, data.truncated)
        Assertions.assertNotNull(data.truncatedNote)
        Assertions.assertEquals('2026-11-10T10:29:00+11:00', entries[0].when)
        Assertions.assertEquals('2026-11-10T10:05:00+11:00', entries[-1].when)
    }

    @Test
    void invalidRangesAreCorrectedByTheModel() {
        loginAs(ALDO_ID)

        ModelToolResult both = search([period: 'last week', from: '2026-11-01'] as Map<String, Object>)
        ModelToolResult tooLong = search([from: '2025-01-01', to: '2026-11-30'] as Map<String, Object>)
        ModelToolResult badDate = search([from: '30/11/2026'] as Map<String, Object>)
        ModelToolResult recordWithoutEntity = search([recordId: '1'] as Map<String, Object>)

        Assertions.assertEquals('Give a period or dates, not both.', both.content)
        Assertions.assertTrue(tooLong.content.contains("at most ${SearchAuditLogTool.MAX_DAYS} days".toString()), tooLong.content)
        Assertions.assertEquals('Give dates as YYYY-MM-DD, e.g. 2026-12-01.', badDate.content)
        Assertions.assertEquals('Give the entity of the record too.', recordWithoutEntity.content)
        [both, tooLong, badDate, recordWithoutEntity].each { ModelToolResult it -> Assertions.assertTrue(it.error) }
    }

    @Test
    void aFromDateAfterTodayIsInvalid() {
        loginAs(ALDO_ID)

        ModelToolResult result = search([from: '2026-12-04'] as Map<String, Object>)

        Assertions.assertTrue(result.error)
        Assertions.assertEquals('The from date is after today: the audit log has no entries for it yet.', result.content)
    }

    @Test
    void messagesLeaveOutEmails() {
        preferences.setAssistantStudentDataAllowed(true)
        loginAs(ALDO_ID)

        ModelToolResult result = search([period: 'last 30 days'] as Map<String, Object>)

        List<Map> entries = data(result).entries as List<Map>
        // the default message of a created record, without who created it
        Assertions.assertEquals('Entity created: Room 5', entries.find { Map it -> it.auditId == 7 }.message)
        Assertions.assertEquals('Updated fields: feeExGst', entries.find { Map it -> it.auditId == 6 }.message)
        Assertions.assertEquals("Script failed: notify ${SearchAuditLogTool.EMAIL_REMOVED} of the change".toString(),
                SearchAuditLogTool.message(audit(AuditAction.SCRIPT_FAILED, 'Script failed: notify jo@example.org of the change')))
        ['@example.edu', '@example.org'].each { String it ->
            Assertions.assertFalse(result.content.contains(it), "${it} in ${result.content}".toString())
        }
    }

    @Test
    void aSearchByFieldReadsPastEntriesThatOnlyLookLikeAMatch() {
        // newer entries that match the field only in the user's email, more than one page of results would hold
        (0..<30).each { int i ->
            Audit decoy = audit(AuditAction.UPDATE, 'Updated fields: Updated by coffee@example.edu : name')
            decoy.created = Date.from(ZonedDateTime.of(2026, 11, 10, 10, i, 0, 0, SYDNEY).toInstant())
        }
        Audit fee = audit(AuditAction.UPDATE, 'Updated fields: Updated by tina@example.edu : feeExGst')
        fee.created = Date.from(ZonedDateTime.of(2026, 11, 10, 9, 0, 0, 0, SYDNEY).toInstant())
        cayenneContext.commitChanges()
        loginAs(ALDO_ID)

        Map data = data(search([from: '2026-11-10', to: '2026-11-10', field: 'fee'] as Map<String, Object>))

        List<Map> entries = data.entries as List<Map>
        Assertions.assertEquals(1, entries.size())
        Assertions.assertEquals('2026-11-10T09:00:00+11:00', entries[0].when)
        Assertions.assertEquals(['feeExGst'], entries[0].changedFields)
        Assertions.assertEquals(false, data.truncated)
        Assertions.assertNull(data.truncatedNote)
    }

    @Test
    void aSearchByFieldStopsAtTheScanLimitAndSaysSo() {
        (0..<30).each { int i ->
            Audit decoy = audit(AuditAction.UPDATE, 'Updated fields: Updated by coffee@example.edu : name')
            decoy.created = Date.from(ZonedDateTime.of(2026, 11, 10, 10, i, 0, 0, SYDNEY).toInstant())
        }
        Audit fee = audit(AuditAction.UPDATE, 'Updated fields: Updated by tina@example.edu : feeExGst')
        fee.created = Date.from(ZonedDateTime.of(2026, 11, 10, 9, 0, 0, 0, SYDNEY).toInstant())
        cayenneContext.commitChanges()
        tool.maxScanned = 20
        loginAs(ALDO_ID)

        Map data = data(search([from: '2026-11-10', to: '2026-11-10', field: 'fee'] as Map<String, Object>))

        Assertions.assertEquals([], data.entries)
        Assertions.assertEquals(true, data.truncated)
        Assertions.assertTrue((data.truncatedNote as String).contains('Only the newest 20 entries'), data.truncatedNote as String)
    }

    @Test
    void aSearchByFieldFindsTheFieldsInTheAssistantsRecordedValues() {
        // the assistant's changes whose message doesn't name the field: an undo, and a created class
        Audit undo = audit(AuditAction.UNDO, 'Changes undone')
        undo.created = Date.from(ZonedDateTime.of(2026, 11, 11, 10, 0, 0, 0, SYDNEY).toInstant())
        undo.entityIdentifier = 'CourseClass'
        undo.source = AuditSource.ASSISTANT
        undo.beforeValues = '{"feeExGst":220.00}'
        undo.afterValues = '{"feeExGst":200.00}'
        Audit created = audit(AuditAction.CREATE, 'Entity created by admin@example.edu: class ATT1-124')
        created.created = Date.from(ZonedDateTime.of(2026, 11, 11, 9, 0, 0, 0, SYDNEY).toInstant())
        created.entityIdentifier = 'CourseClass'
        created.source = AuditSource.ASSISTANT
        created.afterValues = '{"code":"124","feeExGst":150.00}'
        cayenneContext.commitChanges()
        loginAs(ALDO_ID)

        Map data = data(search([from: '2026-11-11', to: '2026-11-11', field: 'fee'] as Map<String, Object>))

        List<Map> entries = data.entries as List<Map>
        Assertions.assertEquals(['2026-11-11T10:00:00+11:00', '2026-11-11T09:00:00+11:00'], entries*.when)
        Assertions.assertEquals([[field: 'feeExGst', before: '220.00', after: '200.00']], entries[0].changes)
        Assertions.assertEquals(['code', 'feeExGst'], entries[1].changedFields)
    }

    @Test
    void onlyThisToolMayReadTheAuditLog() {
        CountRecordsTool countRecords = new CountRecordsTool(injector.getInstance(ICayenneService), injector.getInstance(AqlService))

        Assertions.assertNull(AssistantDenyList.denied(tool, tool.apiQuery([:])))
        Assertions.assertEquals(AssistantDenyList.LOGS, AssistantDenyList.denied(countRecords, [entity: 'Audit']))
        Assertions.assertEquals(AssistantDenyList.LOGS, AssistantDenyList.deniedLink('/v1/list/entity/audit/1', HttpMethod.GET))
        Assertions.assertEquals(AssistantDenyList.LOGS, AssistantDenyList.denied(new FakeTool(), [entity: 'Audit']))
        // another tool with the same operation isn't let through either
        FakeTool sameOperation = new FakeTool()
        sameOperation.apiPath = '/v1/list'
        Assertions.assertEquals(AssistantDenyList.LOGS, AssistantDenyList.denied(sameOperation, [entity: 'Audit']))
    }

    /**
     * A new entry about room 5, by a user, without values
     */
    private Audit audit(AuditAction action, String message) {
        Audit audit = cayenneContext.newObject(Audit)
        audit.created = Date.from(NOW.toInstant())
        audit.action = action
        audit.entityIdentifier = 'Room'
        audit.entityId = 5L
        audit.source = AuditSource.USER
        audit.message = message
        return audit
    }

    private void loginAs(Long id) {
        SystemUser user = getRecordWithId(cayenneContext, SystemUser, id)
        when(users.getCurrentUser()).thenReturn(user)
    }

    private static Map data(ModelToolResult result) {
        String content = result.content
        Assertions.assertTrue(content.contains(AssistantToolExecutor.DATA_START), content)
        int start = content.indexOf(AssistantToolExecutor.DATA_START) + AssistantToolExecutor.DATA_START.length()
        return new JsonSlurper().parseText(content.substring(start, content.lastIndexOf(AssistantToolExecutor.DATA_END)).trim()) as Map
    }
}
