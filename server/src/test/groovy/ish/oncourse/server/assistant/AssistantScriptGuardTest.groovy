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

import groovy.transform.CompileStatic
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.common.types.AutomationStatus
import ish.oncourse.aql.AqlService
import ish.oncourse.server.api.dao.ScriptDao
import ish.oncourse.server.api.service.ScriptApiService
import ish.oncourse.server.api.validation.EntityValidator
import ish.oncourse.server.api.v1.model.AutomationStatusDTO
import ish.oncourse.server.api.v1.model.ScriptDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.oncourse.server.assistant.tool.AutomationBlocks
import ish.oncourse.server.assistant.tool.AutomationScriptShapeTest
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.cayenne.ScriptAutomationBinding
import ish.oncourse.server.scripting.GroovyScriptService
import ish.oncourse.server.scripting.ScriptParameters
import ish.scripting.ScriptResult
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.apache.cayenne.validation.ValidationException
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable

import javax.ws.rs.ClientErrorException
import java.lang.reflect.Field

/**
 * An automation the onCourse Assistant drafted (key code assistant.) saves and runs only as its approved blocks
 * (SST-264), however it is saved: through the REST API's PUT and PATCH, or straight to the database, e.g. by an
 * import. The college's own automations aren't checked. Automations: see assistantScriptGuardDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantScriptGuardDataSet.xml')
class AssistantScriptGuardTest extends TestWithDatabase {

    private static final Long ASSISTANT_ID = 1L
    private static final Long WITH_BINDINGS_ID = 3L
    private static final Long COLLEGE_ID = 2L
    private static final String BODY = '\nrecords = query {\n    entity "Enrolment"\n    query "createdOn last week"\n  }\n\n' +
            '\nmessage {\n    template "ish.email.enrolmentConfirmation"\n\t\trecord records\n    attachment file\n  }\n\n'
    private static final String GROOVY = "System.setProperty('sst264.ran', 'yes')"
    // a shell, a process, the network or the JVM's exit
    private static final String HARMFUL = /execute\(|exec\(|exit\(|ProcessBuilder|URL|Runtime|passwd/

    @Test
    void datasetHoldsApprovedBlocks() {
        Assertions.assertEquals(BODY, script(ASSISTANT_ID).script)
        Assertions.assertTrue(AutomationBlocks.compiledShapeAllowed(BODY))
    }

    /**
     * Enabling it on the Automations screen sends the body as the screen renders the cards, which the REST API trims:
     * it saves, as the assistant rendered it.
     */
    @Test
    void enablingItOnTheAutomationsScreenSavesItsBlocks() {
        ScriptApiService api = scriptApi()
        ScriptDTO dto = api.get(ASSISTANT_ID)
        dto.status = AutomationStatusDTO.ENABLED
        dto.content = BODY.trim()

        api.update(ASSISTANT_ID, dto)

        Script saved = script(ASSISTANT_ID)
        Assertions.assertEquals(AutomationStatus.ENABLED, saved.automationStatus)
        Assertions.assertEquals(BODY, saved.script)
    }

    @Test
    void groovyIsNeverSavedThroughTheRestApi() {
        ScriptApiService api = scriptApi()
        AutomationScriptShapeTest.ATTACKS.findAll { String attack, String body -> body.trim() }.each { String attack, String body ->
            ScriptDTO dto = api.get(ASSISTANT_ID)
            dto.content = body

            ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { api.update(ASSISTANT_ID, dto) } as Executable, attack)

            Assertions.assertEquals(400, refused.response.status, attack)
            Assertions.assertEquals(AssistantScriptGuard.NOT_BLOCKS, (refused.response.entity as ValidationErrorDTO).errorMessage, attack)
            Assertions.assertEquals(BODY, script(ASSISTANT_ID).script, attack)
        }
        // approved blocks with more Groovy after them
        ScriptDTO dto = api.get(ASSISTANT_ID)
        dto.content = BODY + GROOVY
        Assertions.assertThrows(ClientErrorException, { api.update(ASSISTANT_ID, dto) } as Executable)
        Assertions.assertEquals(BODY, script(ASSISTANT_ID).script)
    }

    @Test
    void nameThatWouldRunAsGroovyIsNeverSaved() {
        ScriptApiService api = scriptApi()
        ScriptDTO dto = api.get(ASSISTANT_ID)
        dto.name = '${System.setProperty(\'sst264.ran\', \'yes\')}'

        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { api.update(ASSISTANT_ID, dto) } as Executable)

        Assertions.assertEquals(AssistantScriptGuard.NOT_PLAIN_NAME, (refused.response.entity as ValidationErrorDTO).errorMessage)
        Assertions.assertEquals('Weekly enrolment confirmations', script(ASSISTANT_ID).name)
    }

    /**
     * PATCH, as the Automations screen saves the built-in automations, changes only the status and the options already
     * there: the body stays its blocks.
     */
    @Test
    void patchKeepsItsBlocks() {
        ScriptApiService api = scriptApi()
        ScriptDTO dto = api.get(ASSISTANT_ID)
        dto.status = AutomationStatusDTO.ENABLED
        dto.content = GROOVY

        api.updateInternal(dto)

        Assertions.assertEquals(BODY, script(ASSISTANT_ID).script)
    }

    @Test
    void collegesOwnAutomationSavesGroovy() {
        ScriptApiService api = scriptApi()
        ScriptDTO dto = api.get(COLLEGE_ID)
        dto.content = GROOVY

        api.update(COLLEGE_ID, dto)

        Assertions.assertEquals(GROOVY, script(COLLEGE_ID).script)
    }

    /**
     * Straight to the database, e.g. by an import or a script: Script.validateForSave refuses it.
     */
    @Test
    void groovyIsNeverSavedStraightToTheDatabase() {
        ObjectContext context = cayenneService.newContext
        Script saved = SelectById.query(Script, ASSISTANT_ID).selectOne(context)
        saved.script = BODY + GROOVY

        ValidationException refused = Assertions.assertThrows(ValidationException, { context.commitChanges() } as Executable)
        Assertions.assertTrue(refused.message.contains(AssistantScriptGuard.NOT_BLOCKS), refused.message)
        context.rollbackChanges()

        Script created = context.newObject(Script)
        created.name = 'Imported'
        created.keyCode = 'assistant.imported'
        created.script = GROOVY
        created.automationStatus = AutomationStatus.ENABLED
        created.triggerType = ish.common.types.TriggerType.ON_DEMAND
        Assertions.assertThrows(ValidationException, { context.commitChanges() } as Executable)
        context.rollbackChanges()

        Assertions.assertEquals(BODY, script(ASSISTANT_ID).script)
    }

    /**
     * Configs upload (the YAML of the Automations screen) saves through Cayenne: a name that would run as Groovy, an
     * option or a variable is refused, and nothing of it is saved.
     */
    @Test
    void configsUploadNeverChangesItIntoGroovy() {
        ScriptApiService api = scriptApi()
        String[] configs = [
                'name: "${System.setProperty(\'sst264.ran\', \'yes\')}"\n',
                'options:\n  - name: records\n    dataType: TEXT\n    value: "x"\n',
                'variables:\n  - name: records\n    label: Records\n    dataType: TEXT\n',
                // pen test P4: the rename was saved before the options were refused
                'name: "Renamed by configs"\noptions:\n  - name: records\n    dataType: TEXT\n    value: "x"\n',
                'name: "Renamed by configs"\nvariables:\n  - name: records\n    label: Records\n    dataType: TEXT\n',
                // pen test P4: a name ending in a line break passed the guard, trimmed, and broke the script's prefix
                'name: "Weekly enrolment confirmations\\n"\n',
                'name: "Weekly enrolment confirmations\\0"\n',
        ] as String[]
        for (String config : configs) {
            Assertions.assertThrows(ValidationException, { api.updateConfigs(ASSISTANT_ID, config) } as Executable, config)
            Script saved = script(ASSISTANT_ID)
            Assertions.assertEquals('Weekly enrolment confirmations', saved.name, config)
            Assertions.assertEquals(BODY, saved.script, config)
            Assertions.assertTrue(saved.automationBindings.empty, config)
        }
        Assertions.assertNull(System.getProperty('sst264.ran'))
    }

    @Test
    void optionsAreNeverAddedToIt() {
        ObjectContext context = cayenneService.newContext
        ScriptAutomationBinding option = context.newObject(ScriptAutomationBinding)
        option.name = 'records'
        option.value = 'x'
        option.dataType = ish.common.types.DataType.TEXT
        option.automation = SelectById.query(Script, ASSISTANT_ID).selectOne(context)

        Assertions.assertThrows(ValidationException, { context.commitChanges() } as Executable)
        context.rollbackChanges()
        Assertions.assertTrue(script(ASSISTANT_ID).automationBindings.empty)
    }

    /**
     * PR #1667 review: an automation of the assistant that already has an option and a variable (automation 3), as a
     * build before the guard could have left it, is refused whenever it is saved with them, by design (A4). Through the
     * REST API, saving it with both lists empty removes them and saves it.
     */
    @Test
    void automationWithBindingsIsRefusedUntilTheyAreRemoved() {
        ScriptApiService api = scriptApi()
        Script stuck = script(WITH_BINDINGS_ID)
        Assertions.assertEquals(1, stuck.options.size())
        Assertions.assertEquals(1, stuck.variables.size())
        Assertions.assertEquals(AssistantScriptGuard.HAS_BINDINGS, AssistantScriptGuard.problem(stuck))

        // kept as they are: refused through the REST API and through configs, and nothing changes
        ScriptDTO unchanged = api.get(WITH_BINDINGS_ID)
        Assertions.assertEquals(1, unchanged.options.size())
        Assertions.assertEquals(1, unchanged.variables.size())
        unchanged.status = AutomationStatusDTO.ENABLED
        ClientErrorException refused = Assertions.assertThrows(ClientErrorException, { api.update(WITH_BINDINGS_ID, unchanged) } as Executable)
        Assertions.assertEquals(AssistantScriptGuard.HAS_BINDINGS, (refused.response.entity as ValidationErrorDTO).errorMessage)
        ValidationException refusedConfigs = Assertions.assertThrows(ValidationException, {
            api.updateConfigs(WITH_BINDINGS_ID, 'options:\n  - name: threshold\n    dataType: TEXT\n    value: "x"\n' +
                    'variables:\n  - name: note\n    label: Note\n    dataType: TEXT\n')
        } as Executable)
        Assertions.assertTrue(refusedConfigs.message.contains(AssistantScriptGuard.HAS_BINDINGS), refusedConfigs.message)
        Assertions.assertEquals(2, script(WITH_BINDINGS_ID).automationBindings.size())
        Assertions.assertNotEquals(AutomationStatus.ENABLED, script(WITH_BINDINGS_ID).automationStatus)

        // both removed through the REST API: saved, and enabled with it
        ScriptDTO removed = api.get(WITH_BINDINGS_ID)
        removed.options = []
        removed.variables = []
        removed.status = AutomationStatusDTO.ENABLED
        api.update(WITH_BINDINGS_ID, removed)
        Script saved = script(WITH_BINDINGS_ID)
        Assertions.assertTrue(saved.automationBindings.empty)
        Assertions.assertEquals(AutomationStatus.ENABLED, saved.automationStatus)
        Assertions.assertEquals(BODY, saved.script)
        Assertions.assertNull(AssistantScriptGuard.problem(saved))
    }

    /**
     * A configs upload without them removes the option and the variable of an automation with bindings too: the
     * automation is saved only once they are gone (PR #1667 review).
     */
    @Test
    void configsUploadWithoutThemRemovesTheBindings() {
        ScriptApiService api = scriptApi()
        api.updateConfigs(WITH_BINDINGS_ID, 'options: []\nvariables: []\n')
        Script saved = script(WITH_BINDINGS_ID)
        Assertions.assertTrue(saved.automationBindings.empty)
        Assertions.assertEquals(BODY, saved.script)
        Assertions.assertNull(AssistantScriptGuard.problem(saved))
    }

    /**
     * The same with the name in the upload, as an exported configs has it, unchanged: saved without them.
     */
    @Test
    void configsUploadWithItsNameAndWithoutThemRemovesTheBindings() {
        scriptApi().updateConfigs(WITH_BINDINGS_ID, 'name: "Automation with bindings"\noptions: []\nvariables: []\n')
        Script saved = script(WITH_BINDINGS_ID)
        Assertions.assertTrue(saved.automationBindings.empty)
        Assertions.assertEquals('Automation with bindings', saved.name)
    }

    /**
     * A configs upload that changes a field too is refused while the automation still has its bindings: the fields
     * are saved before the options and variables, so the automation is checked with them. Nothing of it is saved; the
     * way out is to remove them first (PR #1667 review).
     */
    @Test
    void configsUploadThatAlsoRenamesItIsRefusedWhileItHasBindings() {
        ValidationException refused = Assertions.assertThrows(ValidationException, {
            scriptApi().updateConfigs(WITH_BINDINGS_ID, 'name: "Renamed without bindings"\noptions: []\nvariables: []\n')
        } as Executable)
        Assertions.assertTrue(refused.message.contains(AssistantScriptGuard.HAS_BINDINGS), refused.message)
        Script after = script(WITH_BINDINGS_ID)
        Assertions.assertEquals('Automation with bindings', after.name)
        Assertions.assertEquals(2, after.automationBindings.size())
    }

    /**
     * An automation of the assistant that still has its option and variable can be deleted through the REST API, and
     * its bindings go with it.
     */
    @Test
    void automationWithBindingsCanBeDeleted() {
        ScriptApiService api = scriptApi()
        Assertions.assertEquals(2, script(WITH_BINDINGS_ID).automationBindings.size())
        api.remove(WITH_BINDINGS_ID)
        Assertions.assertNull(SelectById.query(Script, WITH_BINDINGS_ID).selectOne(cayenneService.newContext))
        Assertions.assertEquals(0L, ObjectSelect.query(ScriptAutomationBinding).selectCount(cayenneService.newContext))
    }

    /**
     * However it was saved, e.g. changed in the database by hand: it runs only as its blocks, and Groovy never runs.
     */
    @Test
    void groovyNeverRuns() {
        System.clearProperty('sst264.ran')
        GroovyScriptService scripts = injector.getInstance(GroovyScriptService)
        ObjectContext context = cayenneService.newContext
        Script changed = context.newObject(Script)
        changed.name = 'Weekly enrolment confirmations'
        changed.keyCode = 'assistant.changed'
        changed.script = BODY + GROOVY
        changed.automationStatus = AutomationStatus.ENABLED

        ScriptResult result = scripts.runScript(changed, ScriptParameters.empty(), context)

        Assertions.assertEquals(ScriptResult.ResultType.FAILURE, result.type)
        Assertions.assertEquals(AssistantScriptGuard.NOT_BLOCKS, result.error)
        Assertions.assertNull(System.getProperty('sst264.ran'))

        changed.script = BODY
        changed.name = '${System.setProperty(\'sst264.ran\', \'yes\')}'
        result = scripts.runScript(changed, ScriptParameters.empty(), context)
        Assertions.assertEquals(AssistantScriptGuard.NOT_PLAIN_NAME, result.error)
        Assertions.assertNull(System.getProperty('sst264.ran'))

        // the attack corpus, alone and after approved blocks; attacks that would harm the machine running the test,
        // if the guard let them through, are checked without running them, in AutomationScriptShapeTest
        changed.name = 'Weekly enrolment confirmations'
        System.clearProperty('sst264')
        AutomationScriptShapeTest.ATTACKS.findAll { String attack, String body -> !(body =~ HARMFUL) }
                .each { String attack, String body ->
                    // a blank attack after the blocks is the blocks alone
                    for (String script : (body.trim() ? [body, BODY + body] : [body])) {
                        changed.script = script
                        result = scripts.runScript(changed, ScriptParameters.empty(), context)
                        Assertions.assertEquals(ScriptResult.ResultType.FAILURE, result.type, attack)
                        Assertions.assertEquals(AssistantScriptGuard.NOT_BLOCKS, result.error, attack)
                    }
                }
        Assertions.assertNull(System.getProperty('sst264'))
        context.rollbackChanges()
    }

    /**
     * The college's own automation runs its Groovy, as before.
     */
    @Test
    void collegesOwnGroovyStillRuns() {
        System.clearProperty('sst264.ran')
        GroovyScriptService scripts = injector.getInstance(GroovyScriptService)
        ObjectContext context = cayenneService.newContext
        Script own = context.newObject(Script)
        own.name = 'Own'
        own.script = GROOVY
        own.automationStatus = AutomationStatus.ENABLED

        ScriptResult result = scripts.runScript(own, ScriptParameters.empty(), context)

        Assertions.assertEquals(ScriptResult.ResultType.SUCCESS, result.type, result.error)
        Assertions.assertEquals('yes', System.getProperty('sst264.ran'))
        System.clearProperty('sst264.ran')
        context.rollbackChanges()
    }

    /**
     * The REST API's service, with what it injects: the test runtime has no binding for it.
     */
    private ScriptApiService scriptApi() {
        ScriptApiService api = new ScriptApiService()
        AqlService aqlService = injector.getInstance(AqlService)
        inject(api, 'cayenneService', cayenneService)
        inject(api, 'aqlService', aqlService)
        inject(api, 'aql', aqlService)
        inject(api, 'validator', new EntityValidator())
        inject(api, 'entityDao', new ScriptDao())
        return api
    }

    private static void inject(Object target, String name, Object value) {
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

    private Script script(Long id) {
        return SelectById.query(Script, id).selectOne(cayenneService.newContext)
    }
}
