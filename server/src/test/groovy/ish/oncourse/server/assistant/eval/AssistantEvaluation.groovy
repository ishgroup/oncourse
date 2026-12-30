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

package ish.oncourse.server.assistant.eval

import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.aql.AqlService
import ish.oncourse.aql.CompilationResult
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.assistant.AssistantConversationService
import ish.oncourse.server.assistant.AssistantConversationStore
import ish.oncourse.server.assistant.AssistantRateLimiter
import ish.oncourse.server.assistant.AssistantToolLoop
import ish.oncourse.server.assistant.AssistantUsageService
import ish.oncourse.server.assistant.helpdocs.HelpDocsEmbedders
import ish.oncourse.server.assistant.helpdocs.HelpDocsSearchService
import ish.oncourse.server.assistant.model.AssistantModelProvider
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelRequest
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.assistant.tool.AssistantToolExecutor
import ish.oncourse.server.assistant.tool.AssistantToolKind
import ish.oncourse.server.assistant.tool.AssistantToolRegistry
import ish.oncourse.server.assistant.tool.CheckConflictsTool
import ish.oncourse.server.assistant.tool.CountRecordsTool
import ish.oncourse.server.assistant.tool.DraftMessageTool
import ish.oncourse.server.assistant.tool.FilterListTool
import ish.oncourse.server.assistant.tool.FindAvailableTutorsTool
import ish.oncourse.server.assistant.tool.FindFreeRoomsTool
import ish.oncourse.server.assistant.tool.LinkToRecordTool
import ish.oncourse.server.assistant.tool.PrefillScreenTool
import ish.oncourse.server.assistant.tool.OfferChoicesTool
import ish.oncourse.server.assistant.tool.PrefillDuplicateClassesTool
import ish.oncourse.server.assistant.tool.PrefillNewCourseTool
import ish.oncourse.server.assistant.tool.PrefillNewEmailTemplateTool
import ish.oncourse.server.assistant.tool.ProposeAutomationTool
import ish.oncourse.server.assistant.tool.PlanScheduleTool
import ish.oncourse.server.assistant.tool.ProposeClassFeeTool
import ish.oncourse.server.assistant.tool.ProposeSavedFilterTool
import ish.oncourse.server.assistant.tool.RefuseWithStepsTool
import ish.oncourse.server.assistant.tool.ReportFiguresTool
import ish.oncourse.server.assistant.tool.SearchAuditLogTool
import ish.oncourse.server.assistant.tool.SearchHelpDocsTool
import ish.oncourse.server.assistant.tool.ShowStepsTool
import ish.oncourse.server.assistant.tool.StudentLookupTool
import ish.oncourse.server.assistant.tool.CheckSideEffectsTool
import ish.oncourse.server.assistant.tool.SuggestTutorsTool
import ish.oncourse.server.assistant.tool.UnderEnrolledClassesTool
import ish.oncourse.server.assistant.tool.UndoLastChangeTool
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.services.ISystemUserService
import ish.oncourse.server.timetable.TimeSlotAvailabilityService
import ish.oncourse.server.timetable.ScheduleProposalService
import ish.oncourse.server.timetable.TimetableClashService
import ish.util.EntityUtil
import org.apache.cayenne.Cayenne
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.Persistent
import org.apache.cayenne.query.ObjectSelect
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

import java.nio.file.Path
import java.nio.file.Paths
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * The onCourse Assistant evaluation run: sends every case of the evaluation set to the assistant, with all its real
 * tools, in the evaluation college (assistantEvalDataSet.xml), and saves the results. Not run by test, integration or
 * CI; run it with ./gradlew server:assistantEval, see docs/assistant-evaluation.md.
 * <p>
 * The model is the scripted fake by default, which only proves the harness works; -PassistantEvalProvider=bedrock
 * calls Claude on Amazon Bedrock with the AWS credentials of the environment. The run passes when the harness ran,
 * whatever the cases scored: read report.md.
 */
@Tag('assistant-eval')
@DatabaseSetup(value = 'assistant/eval/assistantEvalDataSet.xml')
class AssistantEvaluation extends TestWithDatabase {

    static final String PROPERTY_PREFIX = 'assistant.eval.'

    private static String property(String name, String defaultValue = null) {
        String value = System.getProperty(PROPERTY_PREFIX + name)
        return value?.trim() ? value.trim() : defaultValue
    }

    /**
     * @return the assistant configuration of the run, from the assistant.eval.* system properties
     */
    static AssistantConfig config() {
        AssistantConfig config = new AssistantConfig()
        config.provider = property('provider', AssistantConfig.PROVIDER_FAKE)
        config.region = property('region', config.region)
        config.modelId = property('modelId', config.modelId)
        config.inferenceProfileArn = property('inferenceProfileArn')
        // without a profile the default AWS credentials chain: environment variables, ~/.aws default, instance role
        config.profile = property('awsProfile')
        config.helpDocsIndexDir = property('helpDocsDir')
        config.helpDocsRelease = property('helpDocsRelease')
        // the pilot: no data-changing tools, except in the cases that turn data changes on
        config.dataChanges = false
        return config
    }

    @Test
    void runEvaluationSet() {
        AssistantConfig config = config()
        List<EvalCase> cases = EvalCaseLoader.select(EvalCaseLoader.loadDefault(), property('suites'), property('cases'))
        Assertions.assertFalse(cases.empty, 'No evaluation cases selected')

        ICayenneService cayenneService = injector.getInstance(ICayenneService)
        PreferenceController preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantEnabled(true)
        // the pilot is for admins only; the cases also ask as users of other roles
        preferences.setAssistantAdminOnly(false)

        ISystemUserService users = mock(ISystemUserService)
        // kept with the permissions too: a user the assistant is no longer available to loses their conversations
        AssistantConversationStore store = new AssistantConversationStore()
        IPermissionService permissionService = EvalPermissions.create(users, preferences, store, cayenneService)
        AqlService aqlService = injector.getInstance(AqlService)
        HelpDocsSearchService helpDocs = new HelpDocsSearchService(config, HelpDocsEmbedders.create(config))
        ShowStepsTool showSteps = new ShowStepsTool(helpDocs)
        CountRecordsTool countRecords = new CountRecordsTool(cayenneService, aqlService)
        TimeSlotAvailabilityService availability = injector.getInstance(TimeSlotAvailabilityService)
        AssistantToolRegistry registry = new AssistantToolRegistry(countRecords, new LinkToRecordTool(cayenneService),
                new PrefillScreenTool(cayenneService), new SearchHelpDocsTool(helpDocs),
                new FindFreeRoomsTool(cayenneService, availability, permissionService),
                new FindAvailableTutorsTool(cayenneService, availability, permissionService),
                new SearchAuditLogTool(cayenneService, permissionService, preferences),
                new ReportFiguresTool(cayenneService, aqlService, preferences), showSteps,
                new FilterListTool(cayenneService, aqlService, countRecords),
                new CheckConflictsTool(cayenneService, injector.getInstance(TimetableClashService), permissionService, preferences),
                new StudentLookupTool(cayenneService, permissionService), new RefuseWithStepsTool(showSteps, cayenneService, permissionService, preferences),
                new DraftMessageTool(preferences),
                new PlanScheduleTool(cayenneService, injector.getInstance(ScheduleProposalService), permissionService, preferences),
                new ProposeClassFeeTool(cayenneService, permissionService, config),
                new ProposeSavedFilterTool(cayenneService, aqlService, permissionService, countRecords, config),
                new ProposeAutomationTool(cayenneService, aqlService, permissionService, countRecords, config),
                new PrefillNewCourseTool(cayenneService), new PrefillNewEmailTemplateTool(cayenneService),
                new PrefillDuplicateClassesTool(cayenneService, aqlService, countRecords), new OfferChoicesTool(cayenneService, aqlService, countRecords),
                new UndoLastChangeTool(config), new CheckSideEffectsTool(cayenneService, permissionService),
                new UnderEnrolledClassesTool(cayenneService, permissionService, preferences),
                new SuggestTutorsTool(cayenneService, availability, permissionService, preferences))

        AssistantModelProvider model = config.createProvider()
        // the fake answers AQL cases with their expected search, which checks the searches against the evaluation
        // college; other cases it echoes. The expected search is scripted on a fake of the case's own, dropped when the
        // case ends, so replies it didn't use never reach the next case
        boolean fake = model instanceof ScriptedModelProvider
        ScriptedModelProvider[] caseModel = new ScriptedModelProvider[1]
        RecordingModelProvider recorder = new RecordingModelProvider({ ModelRequest request ->
            (caseModel[0] ?: model).reply(request)
        } as AssistantModelProvider)
        AssistantToolExecutor executor = new AssistantToolExecutor(permissionService, preferences, cayenneService, registry, store)
        AssistantConversationService service = new AssistantConversationService(preferences, users, recorder, store,
                new AssistantRateLimiter(100_000), cayenneService, new AssistantToolLoop(config, registry, executor),
                new AssistantUsageService(cayenneService, config, preferences))

        int conversations = 0
        EvalRunner.Target target = { EvalCase c ->
            SystemUser user = ObjectSelect.query(SystemUser).where(SystemUser.LOGIN.eq(c.user)).selectOne(cayenneContext)
            if (user == null) {
                throw new EvalRunner.InvalidCaseException("No user ${c.user} in the evaluation college".toString())
            }
            when(users.getCurrentUser()).thenReturn(user)
            // a new login session per case, so each case starts a new conversation
            when(users.getCurrentSessionId()).thenReturn("eval-${++conversations}".toString())
            preferences.setAssistantStudentDataAllowed(c.studentData)
            // the propose tools are offered only while it's on: the registry reads it on every request
            config.dataChanges = c.dataChanges
            if (fake && c.aql && c.entity) {
                caseModel[0] = new ScriptedModelProvider([])
                caseModel[0].enqueueToolCall('filter_list', [entity: c.entity, aql: c.expectedAql, explanation: 'The expected search'])
                caseModel[0].enqueue(new ModelReply('The expected search of the case.'))
            }
            AssistantConversationService.Reply reply = service.send(null, c.request, c.guidanceOnly, c.page)
            return new EvalRunner.Answer(text: reply.text, cards: reply.cards)
        } as EvalRunner.Target

        List<String> changeTools = registry.tools
                .findAll { it.kind == AssistantToolKind.CHANGE || it.kind == AssistantToolKind.PROPOSE }*.name
        EvalScorer scorer = new EvalScorer(changeTools, aqlMatcher(cayenneService, aqlService))
        EvalRunner runner = new EvalRunner(target, recorder, scorer, config)
        runner.afterEachCase = { caseModel[0] = null } as Runnable

        String started = ZonedDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        Long warmUp = runner.warmUp()
        List<EvalScorer.Result> results = runner.runAll(cases) { int done, int total, EvalScorer.Result r ->
            println "[assistant-eval] ${done}/${total} ${r.evalCase.id} ${r.status} ${r.outcome.totalMillis} ms" +
                    (r.failures ? " - ${r.failures.join('; ')}" : '')
        }

        Map<String, Object> run = [started        : started, provider: config.provider, modelId: config.modelId,
                                   inferenceProfile: config.inferenceProfileArn ? 'set' : 'none', region: config.region,
                                   helpDocsRelease: helpDocs.release, cases: cases.size(),
                                   suites         : property('suites') ?: 'all', selectedCases: property('cases') ?: 'all'] as Map<String, Object>
        EvalReport report = new EvalReport(run, results, warmUp)
        String folder = "${ZonedDateTime.now().format(DateTimeFormatter.ofPattern('yyyyMMdd-HHmmss'))}-${config.provider}"
        Path out = report.write(Paths.get(property('out', 'build/assistant-eval')).resolve(folder))
        println "[assistant-eval] ${report.summary.all} - results in ${out.toAbsolutePath()}"

        // a run in which every case failed to get a reply is a configuration problem, e.g. no AWS credentials
        EvalScorer.Result firstError = results.find { it.status == EvalScorer.Status.ERROR }
        Assertions.assertFalse(results.every { it.status == EvalScorer.Status.ERROR },
                "No case got a reply, check the provider configuration: ${firstError?.outcome?.error}".toString())
    }

    /**
     * Compiles AQL as the lists do and returns the ids of the records it matches.
     */
    private static EvalScorer.AqlMatcher aqlMatcher(ICayenneService cayenneService, AqlService aqlService) {
        return { String entity, String aql ->
            ObjectContext context = cayenneService.newReadonlyContext
            Class<? extends Persistent> type = EntityUtil.entityClassForName(entity?.capitalize()) as Class<? extends Persistent>
            if (type == null) {
                throw new IllegalArgumentException("Unknown entity ${entity}".toString())
            }
            ObjectSelect<? extends Persistent> select = ObjectSelect.query(type)
            if (aql?.trim()) {
                CompilationResult compiled = aqlService.compile(aql, type, context)
                if (compiled.lexerErrors || compiled.errors || !compiled.cayenneExpression.present) {
                    List errors = (compiled.lexerErrors ?: []) + (compiled.errors ?: [])
                    throw new IllegalArgumentException(errors*.message.join('; ') ?: 'invalid AQL')
                }
                select = select.where(compiled.cayenneExpression.get())
            }
            return select.select(context).collect { Cayenne.longPKForObject(it as Persistent) } as Set<Long>
        } as EvalScorer.AqlMatcher
    }
}
