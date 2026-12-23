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

import com.google.inject.AbstractModule
import com.google.inject.Guice
import com.google.inject.Provider
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.common.types.AutomationStatus
import ish.common.types.KeyCode
import ish.common.types.MessageType
import ish.common.types.TriggerType
import ish.oncourse.aql.AqlService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.dao.ScriptDao
import ish.oncourse.server.api.service.ScriptApiService
import ish.oncourse.server.api.v1.model.ExecuteScriptRequestDTO
import ish.oncourse.server.api.v1.model.SearchQueryDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.oncourse.server.api.validation.EntityValidator
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.tool.AssistantCard
import ish.oncourse.server.assistant.tool.AssistantChangeSet
import ish.oncourse.server.assistant.tool.AssistantRequest
import ish.oncourse.server.assistant.tool.AssistantTool
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.CountRecordsTool
import ish.oncourse.server.assistant.tool.ProposeAutomationTool
import ish.oncourse.server.cayenne.ACLAccessKey
import ish.oncourse.server.cayenne.ACLRole
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.EmailTemplate
import ish.oncourse.server.cayenne.Message
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.concurrent.ExecutorManager
import ish.oncourse.server.license.LicenseService
import ish.oncourse.server.scripting.GroovyScriptService
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.server.users.SystemUserService
import ish.scripting.ScriptResult
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import javax.ws.rs.ForbiddenException
import java.lang.reflect.Field

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Who may run an automation on demand (SST-264, F15, found by the agent pen test as P1): the Automations screen's Run
 * (POST /v1/list/entity/script/execute) needs only view permission of Scripts, which every role has, so it must check
 * the automation's status, its trigger and the records it runs on itself.
 */
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantAutomationDraftDataSet.xml')
class AssistantAutomationRunTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long SAM_ID = 2L
    private static final Long VERA_ID = 3L
    private static final Long VIEWER_ROLE_ID = 11L
    private static final Long VIEWER_ENROLMENT_KEY_ID = 110L
    private static final String SESSION = 'session-1'

    private ISystemUserService users
    private LicenseService licence
    private IPermissionService permissionService
    private PreferenceController preferences
    private AssistantConversationStore store
    private AssistantToolExecutor executor
    private AssistantChangeSetService service

    @BeforeEach
    void createServices() {
        users = mock(ISystemUserService)
        when(users.getCurrentSessionId()).thenReturn(SESSION)
        preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantEnabled(true)
        preferences.setAssistantAdminOnly(false)
        licence = [getLisense: { String key -> key == 'license.scripting' ? true : null }] as LicenseService

        PermissionServiceFactory factory = new PermissionServiceFactory()
        factory.setApiPackage('ish.oncourse.server.api.v1.service')
        IPermissionService[] created = new IPermissionService[1]
        def currentUsers = users
        def currentPreferences = preferences
        store = new AssistantConversationStore()
        def currentStore = store
        def currentLicence = licence
        permissionService = factory.createPermissionService(Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ISystemUserService).toInstance(currentUsers)
                bind(PreferenceController).toInstance(currentPreferences)
                bind(AssistantConversationStore).toInstance(currentStore)
                bind(LicenseService).toInstance(currentLicence)
                bind(IPermissionService).toProvider(new Provider<IPermissionService>() {
                    @Override
                    IPermissionService get() {
                        return created[0]
                    }
                })
            }
        }))
        created[0] = permissionService

        AssistantConfig config = new AssistantConfig(dataChanges: true)
        AqlService aqlService = injector.getInstance(AqlService)
        ProposeAutomationTool tool = new ProposeAutomationTool(cayenneService, aqlService, permissionService,
                new CountRecordsTool(cayenneService, aqlService), config)
        AssistantToolRegistry registry = new AssistantToolRegistry([tool as AssistantTool])
        executor = new AssistantToolExecutor(permissionService, preferences, cayenneService, registry, store)
        service = new AssistantChangeSetService(preferences, users, store, registry, config, cayenneService)
        // every role saved on the Roles screen has a Scripts row, and its mask always includes view
        addAccessKey(VIEWER_ROLE_ID, KeyCode.SCRIPT_TEMPLATE, 0)
    }

    /**
     * Pen test P1: a draft of the assistant is saved disabled, and a user who may only view automations ran it, and so
     * did a disabled draft on a schedule. Now no one runs it, admins included, until a person enables it.
     */
    @Test
    void disabledDraftNeverRunsOnDemand() {
        Script onDemand = confirmed(SAM_ID, [name   : 'Disabled query', description: '',
                                             trigger: [type: 'On demand', entity: 'Enrolment', schedule: ''],
                                             blocks : [[type: 'query', entity: 'Enrolment', query: 'createdOn last week']]])
        Script scheduled = confirmed(SAM_ID, [name   : 'Disabled schedule', description: '',
                                              trigger: [type: 'Schedule', entity: '', schedule: 'Hourly'],
                                              blocks : [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                                                        [type: 'message', template: 'ish.email.enrolmentConfirmation']]])
        Assertions.assertEquals(AutomationStatus.INSTALLED_DISABLED, onDemand.automationStatus)
        Assertions.assertEquals(AutomationStatus.INSTALLED_DISABLED, scheduled.automationStatus)

        loginAs(VERA_ID)
        Assertions.assertTrue(permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/list/entity/script/execute', 'POST').successful,
                'the Run operation itself stays allowed to a role that may view automations')
        [VERA_ID, SAM_ID, ADMIN_ID].each { Long user ->
            Assertions.assertEquals(ScriptApiService.DISABLED_ASSISTANT_AUTOMATION, refusal(user, onDemand, 'id > 0'))
            Assertions.assertEquals(ScriptApiService.DISABLED_ASSISTANT_AUTOMATION, refusal(user, scheduled, null))
        }
    }

    /**
     * Pen test P1: a disabled On demand draft with a Contact template, run by a user who may only view automations with
     * a search of their choosing, messaged the three contacts they picked. Now it is refused and nothing is sent.
     */
    @Test
    void disabledTemplateDraftNeverMessagesTheRecordsTheCallerPicks() {
        ObjectContext context = cayenneService.newContext
        EmailTemplate contacts = context.newObject(EmailTemplate)
        contacts.keyCode = 'test.contactNewsletter'
        contacts.name = 'Newsletter'
        contacts.entity = 'Contact'
        contacts.type = MessageType.EMAIL
        contacts.subject = 'News'
        contacts.bodyPlain = 'Hello'
        contacts.automationStatus = AutomationStatus.ENABLED
        (1..3).each { int i ->
            Contact contact = context.newObject(Contact)
            contact.firstName = "Victim${i}"
            contact.lastName = 'Test'
            contact.email = "victim${i}@victim.example"
            contact.isCompany = false
        }
        context.commitChanges()
        Script saved = confirmed(ADMIN_ID, [name   : 'Newsletter on demand', description: '',
                                            trigger: [type: 'On demand', entity: 'Contact', schedule: ''],
                                            blocks : [[type: 'message', template: 'test.contactNewsletter']]])
        Assertions.assertEquals(AutomationStatus.INSTALLED_DISABLED, saved.automationStatus)

        long before = ObjectSelect.query(Message).selectCount(cayenneService.newContext)
        Assertions.assertEquals(ScriptApiService.DISABLED_ASSISTANT_AUTOMATION, refusal(VERA_ID, saved, 'email like "%@victim.example"'))
        Assertions.assertEquals(before, ObjectSelect.query(Message).selectCount(cayenneService.newContext))
    }

    /**
     * Once a person enables it, an On demand automation of the assistant runs for any user allowed to view its records,
     * as it does from a list's Scripts menu; one on a schedule still doesn't run on demand.
     */
    @Test
    void enabledAssistantAutomationRunsOnDemandOnlyIfItsTriggerIsOnDemand() {
        Script onDemand = confirmed(SAM_ID, [name   : 'Enabled query', description: '',
                                             trigger: [type: 'On demand', entity: 'Enrolment', schedule: ''],
                                             blocks : [[type: 'query', entity: 'Enrolment', query: 'createdOn last week']]])
        Script scheduled = confirmed(SAM_ID, [name   : 'Enabled schedule', description: '',
                                              trigger: [type: 'Schedule', entity: '', schedule: 'Hourly'],
                                              blocks : [[type: 'query', entity: 'Enrolment', query: 'createdOn last week'],
                                                        [type: 'message', template: 'ish.email.enrolmentConfirmation']]])
        enable(onDemand)
        enable(scheduled)

        Assertions.assertEquals(ScriptResult.ResultType.SUCCESS, run(VERA_ID, onDemand, 'id > 0').type)
        Assertions.assertEquals(ScriptApiService.ASSISTANT_AUTOMATION_NOT_ON_DEMAND, refusal(ADMIN_ID, scheduled, null))
    }

    /**
     * The college's own scripts: an enabled On demand script runs for anyone allowed to view its records; one that isn't
     * enabled runs only for someone allowed to edit automations, as its author tries it from the Automations screen.
     */
    @Test
    void collegeScriptThatIsNotEnabledRunsOnlyForSomeoneAllowedToEditIt() {
        Script enabled = collegeScript('custom.enabledOnDemand', AutomationStatus.ENABLED, 'Enrolment')
        Script disabled = collegeScript('custom.disabledOnDemand', AutomationStatus.INSTALLED_DISABLED, null)

        Assertions.assertEquals(ScriptResult.ResultType.SUCCESS, run(VERA_ID, enabled, 'id > 0').type)
        Assertions.assertEquals(ScriptResult.ResultType.SUCCESS, run(SAM_ID, disabled, null).type)
        Assertions.assertEquals(ScriptResult.ResultType.SUCCESS, run(ADMIN_ID, disabled, null).type)
        Assertions.assertEquals(ScriptApiService.DISABLED_SCRIPT, refusal(VERA_ID, disabled, null))
    }

    /**
     * Pen test P1: nothing checked the caller's view permission on the records a script runs on before selecting them
     * with the caller's search.
     */
    @Test
    void recordsAreSelectedOnlyForAUserAllowedToViewThem() {
        Script enabled = collegeScript('custom.enrolmentsOnDemand', AutomationStatus.ENABLED, 'Enrolment')
        deleteAccessKey(VIEWER_ENROLMENT_KEY_ID)

        Assertions.assertEquals("Your role doesn't allow viewing Enrolment records, which this automation runs on.",
                refusal(VERA_ID, enabled, 'id > 0'))
        Assertions.assertEquals(ScriptResult.ResultType.SUCCESS, run(SAM_ID, enabled, 'id > 0').type)
    }

    /**
     * The view check never refuses an enabled script to everyone: an entity with a view permission of its own (the
     * bundled On demand scripts run on classes) is checked, and one without (Student, part of a contact, has no list
     * permission configured, so even an admin would be refused) isn't.
     */
    @Test
    void enabledScriptsOfEveryEntityStillRunForAnAllowedUser() {
        Script classes = collegeScript('custom.classesOnDemand', AutomationStatus.ENABLED, 'CourseClass')
        Script students = collegeScript('custom.studentsOnDemand', AutomationStatus.ENABLED, 'Student')
        Script none = collegeScript('custom.noRecordsOnDemand', AutomationStatus.ENABLED, null)

        loginAs(ADMIN_ID)
        Assertions.assertFalse(permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/list/plain?entity=Student', 'GET').successful,
                'Student has no list permission of its own')
        [classes, students, none].each { Script script ->
            Assertions.assertEquals(ScriptResult.ResultType.SUCCESS, run(ADMIN_ID, script, null).type, script.keyCode)
        }
        [students, none].each { Script script ->
            Assertions.assertEquals(ScriptResult.ResultType.SUCCESS, run(VERA_ID, script, null).type, script.keyCode)
        }
        // the fixture's role has no Class row; one saved on the Roles screen has, and Class view is always allowed
        Assertions.assertEquals("Your role doesn't allow viewing CourseClass records, which this automation runs on.",
                refusal(VERA_ID, classes, null))
        addAccessKey(VIEWER_ROLE_ID, KeyCode.CLASS, 0)
        Assertions.assertEquals(ScriptResult.ResultType.SUCCESS, run(VERA_ID, classes, null).type)
    }

    // ---------------------------------------------------------------- helpers

    private Script confirmed(Long userId, Map<String, Object> input) {
        loginAs(userId)
        List<AssistantCard> cards = []
        ModelToolResult result = executor.execute(new ModelToolCall('call-1', ProposeAutomationTool.NAME, input), false,
                new AssistantToolExecutor.RoleCache(), cards, new AssistantRequest(userId, SESSION, 'run test'))
        Assertions.assertFalse(result.error, result.content)
        AssistantChangeSet changeSet = cards[0].changeSet
        service.confirm(changeSet.id)
        return ObjectSelect.query(Script).where(Script.NAME.eq(input.name as String)).selectFirst(cayenneService.newContext)
    }

    private Script collegeScript(String keyCode, AutomationStatus status, String entity) {
        ObjectContext context = cayenneService.newContext
        Script script = context.newObject(Script)
        script.name = keyCode
        script.keyCode = keyCode
        script.script = 'def checked = true\n'
        script.triggerType = TriggerType.ON_DEMAND
        script.automationStatus = status
        script.entityClass = entity
        context.commitChanges()
        return script
    }

    private void enable(Script script) {
        ObjectContext context = cayenneService.newContext
        Script local = SelectById.query(Script, script.id).selectOne(context)
        local.automationStatus = AutomationStatus.ENABLED
        context.commitChanges()
    }

    private ScriptResult run(Long userId, Script script, String search) {
        ScriptApiService api = scriptApi(userId)
        return api.getResult(api.execute(request(script, search)))
    }

    /**
     * @return the message of the 403 the Run operation answers with
     */
    private String refusal(Long userId, Script script, String search) {
        ScriptApiService api = scriptApi(userId)
        ForbiddenException refused = Assertions.assertThrows(ForbiddenException) { api.execute(request(script, search)) }
        return (refused.response.entity as ValidationErrorDTO).errorMessage
    }

    private static ExecuteScriptRequestDTO request(Script script, String search) {
        ExecuteScriptRequestDTO request = new ExecuteScriptRequestDTO()
        request.scriptId = script.id
        request.variables = [:]
        SearchQueryDTO query = new SearchQueryDTO()
        query.search = search
        request.searchQuery = query
        return request
    }

    private void loginAs(Long id) {
        SystemUser user = SelectById.query(SystemUser, id).selectOne(cayenneService.newContext)
        when(users.getCurrentUser()).thenReturn(user)
    }

    private void deleteAccessKey(Long id) {
        ObjectContext context = cayenneService.newContext
        context.deleteObject(SelectById.query(ACLAccessKey, id).selectOne(context))
        context.commitChanges()
    }

    private void addAccessKey(Long roleId, KeyCode keyCode, int mask) {
        ObjectContext context = cayenneService.newContext
        ACLAccessKey key = context.newObject(ACLAccessKey)
        key.role = SelectById.query(ACLRole, roleId).selectOne(context)
        key.keycode = keyCode
        key.mask = mask
        context.commitChanges()
    }

    /**
     * The service as Guice builds it, logged in as the user: the permission service sees the same user.
     */
    private ScriptApiService scriptApi(Long userId) {
        loginAs(userId)
        ScriptApiService api = new ScriptApiService()
        AqlService aqlService = injector.getInstance(AqlService)
        GroovyScriptService scripts = injector.getInstance(GroovyScriptService)
        setField(scripts, 'licenseService', licence)
        SystemUserService current = mock(SystemUserService)
        when(current.getCurrentUser()).thenReturn(SelectById.query(SystemUser, userId).selectOne(cayenneService.newContext))
        setField(api, 'cayenneService', cayenneService)
        setField(api, 'aqlService', aqlService)
        setField(api, 'aql', aqlService)
        setField(api, 'validator', new EntityValidator())
        setField(api, 'entityDao', new ScriptDao())
        setField(api, 'groovyScriptService', scripts)
        setField(api, 'systemUserService', current)
        setField(api, 'executorManager', new ExecutorManager())
        setField(api, 'permissionService', permissionService)
        return api
    }

    private static void setField(Object target, String name, Object value) {
        for (Class<?> type = target.class; type != null; type = type.superclass) {
            try {
                Field field = type.getDeclaredField(name)
                field.accessible = true
                field.set(target, value)
                return
            } catch (NoSuchFieldException ignored) {
                // a field of a superclass
            }
        }
        throw new IllegalArgumentException("No field ${name}".toString())
    }
}
