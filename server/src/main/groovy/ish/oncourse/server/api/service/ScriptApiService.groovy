/*
 * Copyright ish group pty ltd 2020.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.api.service

import com.google.inject.Inject
import ish.common.types.AutomationStatus
import ish.common.types.EntityEvent
import ish.common.types.SystemEventType
import ish.common.types.TriggerType
import ish.oncourse.aql.AqlService
import ish.oncourse.server.api.dao.ScriptDao
import ish.oncourse.server.assistant.AssistantScriptGuard
import ish.oncourse.server.api.v1.function.export.ExportFunctions
import ish.oncourse.server.api.v1.model.*
import ish.oncourse.server.api.validation.EntityValidator
import ish.oncourse.server.cayenne.Audit
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.cayenne.glue.CayenneDataObject
import ish.oncourse.server.concurrent.ExecutorManager
import ish.oncourse.server.configs.AutomationModel
import ish.oncourse.server.configs.ScriptModel
import ish.oncourse.server.scripting.GroovyScriptService
import ish.oncourse.server.scripting.ScriptParameters
import ish.oncourse.server.scripting.validation.ScriptValidator
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.security.api.permission.LazyApiPermission
import ish.oncourse.server.users.SystemUserService
import ish.oncourse.types.AuditAction
import ish.scripting.CronExpressionType
import ish.scripting.ScriptResult
import ish.util.DateFormatter
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById
import org.apache.cayenne.query.SortOrder
import org.apache.cayenne.validation.ValidationException
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import javax.servlet.http.HttpServletResponse
import javax.ws.rs.HttpMethod
import javax.ws.rs.ServerErrorException
import javax.ws.rs.core.Context
import javax.ws.rs.core.Response
import java.nio.charset.StandardCharsets
import java.util.concurrent.Callable
import java.util.function.BiConsumer

import static ish.oncourse.server.api.v1.function.ScriptFunctions.validateQueries
import static ish.oncourse.server.api.v1.model.TriggerTypeDTO.*
import static ish.oncourse.server.upgrades.DataPopulationUtils.fillScriptWithCommonFields
import static ish.scripting.ScriptResult.ResultType.FAILURE
import static org.apache.commons.lang.StringUtils.isBlank
import static org.apache.commons.lang.StringUtils.trimToNull

class ScriptApiService extends AutomationApiService<ScriptDTO, Script, ScriptDao> {

    private static final int LAST_RUN_FETCH_LIMIT = 7
    private static final Logger logger = LogManager.logger

    @Inject
    private GroovyScriptService groovyScriptService

    @Inject
    private SystemUserService systemUserService

    @Inject
    private ExecutorManager executorManager

    @Inject
    private IPermissionService permissionService

    @Context
    private HttpServletResponse response

    @Inject
    private AqlService aql


    @Override
    Class<Script> getPersistentClass() {
        Script
    }

    @Override
    protected ScriptDTO createDto() {
        new ScriptDTO()
    }

    @Override
    protected BiConsumer<Script, Map<String, Object>> getFillPropertiesFunction() {
        return new BiConsumer<Script, Map<String, Object>>() {
            @Override
            void accept(Script script, Map<String, Object> stringObjectMap) {
                fillScriptWithCommonFields(script, stringObjectMap)
            }
        }
    }

    @Override
    protected AutomationModel getConfigsModelOf(Script entity) {
        return new ScriptModel(entity)
    }

    @Override
    ScriptDTO toRestModel(Script dbScript) {
        ScriptDTO scriptDTO = super.toRestModel(dbScript) as ScriptDTO
        scriptDTO.entity = dbScript.entity
        scriptDTO.outputType = OutputTypeDTO.values()[0].fromDbType(dbScript.outputType)
        scriptDTO.trigger = new ScriptTriggerDTO().with { st ->
            switch (dbScript.triggerType) {
                case TriggerType.CRON:
                    st.type = SCHEDULE
                    st.cron = new ScheduleDTO().with { schedule ->
                        switch (CronExpressionType.values().find { it.databaseValue == dbScript.cronSchedule }) {
                            case CronExpressionType.DAILY_EVENING:
                                schedule.scheduleType = ScheduleTypeDTO.DAILY_EVENING_ABOUT_8PM_
                                break
                            case CronExpressionType.DAILY_MORNING:
                                schedule.scheduleType = ScheduleTypeDTO.DAILY_MORNING_ABOUT_6AM_
                                break
                            case CronExpressionType.WEEKLY_MONDAY:
                                schedule.scheduleType = ScheduleTypeDTO.WEEKLY_MONDAY_ABOUT_7AM_
                                break
                            case CronExpressionType.HOURLY:
                                schedule.scheduleType = ScheduleTypeDTO.HOURLY
                                break
                            default:
                                schedule.scheduleType = ScheduleTypeDTO.CUSTOM
                                schedule.custom = dbScript.cronSchedule
                                break
                        }
                        schedule
                    }
                    break
                case TriggerType.ENTITY_EVENT:
                    st.entityName = dbScript.entityClass
                    st.entityAttribute = dbScript.entityAttribute
                    switch (dbScript.entityEventType) {
                        case EntityEvent.CREATE:
                            st.type = ON_CREATE
                            break
                        case EntityEvent.UPDATE:
                            st.type = ON_EDIT
                            break
                        case EntityEvent.CREATE_OR_UPDATE:
                            st.type = ON_CREATE_AND_EDIT
                            break
                        case EntityEvent.REMOVE:
                            st.type = ON_DELETE
                            break
                        default:
                            throw new ServerErrorException("Unexpected error: unknown entity event trigger type '$dbScript.entityEventType' in script '$dbScript.name'", Response.Status.INTERNAL_SERVER_ERROR)
                    }
                    break
                case TriggerType.ON_DEMAND:
                    st.type = ON_DEMAND
                    st.entityName = dbScript.entityClass
                    break
                case TriggerType.ONCOURSE_EVENT:
                    switch (dbScript.systemEventType) {
                        case SystemEventType.ENROLMENT_CANCELLED:
                            st.type = ENROLMENT_CANCELLED
                            break
                        case SystemEventType.ENROLMENT_SUCCESSFUL:
                            st.type = ENROLMENT_SUCCESSFUL
                            break
                        case SystemEventType.CLASS_CANCELLED:
                            st.type = CLASS_CANCELLED
                            break
                        case SystemEventType.CLASS_PUBLISHED:
                            st.type = CLASS_PUBLISHED_ON_WEB
                            break
                        case SystemEventType.PAYSLIP_APPROVED:
                            st.type = PAYSLIP_APPROVED
                            break
                        case SystemEventType.PAYSLIP_PAID:
                            st.type = PAYSLIP_PAID
                            break
                        case SystemEventType.CHECKLIST_TASK_CHECKED:
                            st.type = CHECKLIST_TASK_CHECKED
                            st.entityName = dbScript.entityClass
                            if(dbScript.entityAttribute)
                                st.parameterId = Long.parseLong(dbScript.entityAttribute)
                            break
                        case SystemEventType.CHECKLIST_COMPLETED:
                            st.type = CHECKLIST_COMPLETED
                            st.entityName = dbScript.entityClass
                            if(dbScript.entityAttribute)
                                st.parameterId = Long.parseLong(dbScript.entityAttribute)
                            break
                        case SystemEventType.TAG_ADDED:
                            st.type = TAG_ADDED
                            st.entityName = dbScript.entityClass
                            if(dbScript.entityAttribute)
                                st.parameterId = Long.parseLong(dbScript.entityAttribute)
                            break
                        case SystemEventType.TAG_REMOVED:
                            st.type = TAG_REMOVED
                            st.entityName = dbScript.entityClass
                            if(dbScript.entityAttribute)
                                st.parameterId = Long.parseLong(dbScript.entityAttribute)
                            break
                        default:
                            throw new ServerErrorException("Unexpected error: unknown system event trigger type '$dbScript.systemEventType' in script '$dbScript.name'", Response.Status.INTERNAL_SERVER_ERROR)
                    }
                    break
                default:
                    throw new ServerErrorException("Unexpected error: unknown trigger type '$dbScript.triggerType' in script '$dbScript.name'", Response.Status.INTERNAL_SERVER_ERROR)
            }
            st
        }

        scriptDTO.lastRun = lastRunsForScript(dbScript.id)
        scriptDTO
    }

    private ScriptStatisticDTO toRestStatistic(Script script) {
        def statisticDto = new ScriptStatisticDTO()
        statisticDto.setName(script.getName())
        statisticDto.setLastRuns(lastRunsForScript(script.getId()))
        statisticDto.setId(script.getId())
        return statisticDto
    }

    private List<LastRunDTO> lastRunsForScript(Long scriptId) {
        return ObjectSelect.columnQuery(Audit, Audit.CREATED, Audit.ACTION)
                .where(Audit.ENTITY_IDENTIFIER.eq(Script.class.simpleName))
                .and(Audit.ENTITY_ID.eq(scriptId))
                .and(Audit.ACTION.in(AuditAction.SCRIPT_EXECUTED, AuditAction.SCRIPT_FAILED))
                .orderBy(Audit.CREATED.desc())
                .limit(LAST_RUN_FETCH_LIMIT)
                .select(cayenneService.newContext)
                .collect { convertArray(it) }
    }

    private static LastRunDTO convertArray(Object[]arr){
        new LastRunDTO().with{ it ->
            it.date = DateFormatter.formatDateISO8601(arr[0] as Date)
            it.status = (arr[1] as AuditAction).displayName
            it
        }
    }

    @Override
    Script toCayenneModel(ScriptDTO scriptDTO, Script script) {
        super.toCayenneModel(scriptDTO, script)
        // the Automations screen renders the cards of an automation of the onCourse Assistant again when it saves them:
        // it is saved as the assistant renders it, its blocks unchanged (SST-264)
        script.script = AssistantScriptGuard.bodyToSave(script.keyCode, script.script)
        script.outputType = scriptDTO.outputType?.dbType
        updateTrigger(scriptDTO, script)
        script
    }

    Script updateTrigger(ScriptDTO scriptDTO, Script dbScript) {
        if (scriptDTO.trigger.type in [ON_CREATE, ON_EDIT, ON_CREATE_AND_EDIT, ON_DELETE] && scriptDTO.trigger.entityName == null) {
            validator.throwClientErrorException('trigger', "Entity name required")
        }
        
        switch (scriptDTO.trigger.type) {
            case ON_CREATE:
                dbScript.triggerType = TriggerType.ENTITY_EVENT
                dbScript.entityEventType = EntityEvent.CREATE
                dbScript.entityClass = scriptDTO.trigger.entityName
                dbScript.entityAttribute = scriptDTO.trigger.entityAttribute
                break
            case ON_EDIT:
                dbScript.triggerType = TriggerType.ENTITY_EVENT
                dbScript.entityEventType = EntityEvent.UPDATE
                dbScript.entityClass = scriptDTO.trigger.entityName
                dbScript.entityAttribute = scriptDTO.trigger.entityAttribute
                break
            case ON_CREATE_AND_EDIT:
                dbScript.triggerType = TriggerType.ENTITY_EVENT
                dbScript.entityEventType = EntityEvent.CREATE_OR_UPDATE
                dbScript.entityClass = scriptDTO.trigger.entityName
                dbScript.entityAttribute = scriptDTO.trigger.entityAttribute
                break
            case ON_DELETE:
                dbScript.triggerType = TriggerType.ENTITY_EVENT
                dbScript.entityEventType = EntityEvent.REMOVE
                dbScript.entityClass = scriptDTO.trigger.entityName
                dbScript.entityAttribute = scriptDTO.trigger.entityAttribute
                break
            case ENROLMENT_CANCELLED:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.ENROLMENT_CANCELLED
                break
            case ENROLMENT_SUCCESSFUL:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.ENROLMENT_SUCCESSFUL
                break
            case CLASS_CANCELLED:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.CLASS_CANCELLED
                break
            case CLASS_PUBLISHED_ON_WEB:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.CLASS_PUBLISHED
                break
            case PAYSLIP_APPROVED:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.PAYSLIP_APPROVED
                break
            case PAYSLIP_PAID:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.PAYSLIP_PAID
                break
            case SCHEDULE:
                dbScript.triggerType = TriggerType.CRON
                switch (scriptDTO.trigger.cron.scheduleType) {
                    case ScheduleTypeDTO.WEEKLY_MONDAY_ABOUT_7AM_:
                        dbScript.cronSchedule = CronExpressionType.WEEKLY_MONDAY.databaseValue
                        break
                    case ScheduleTypeDTO.DAILY_MORNING_ABOUT_6AM_:
                        dbScript.cronSchedule = CronExpressionType.DAILY_MORNING.databaseValue
                        break
                    case ScheduleTypeDTO.DAILY_EVENING_ABOUT_8PM_:
                        dbScript.cronSchedule = CronExpressionType.DAILY_EVENING.databaseValue
                        break
                    case ScheduleTypeDTO.HOURLY:
                        dbScript.cronSchedule = CronExpressionType.HOURLY.databaseValue
                        break
                    case ScheduleTypeDTO.CUSTOM:
                        dbScript.cronSchedule = scriptDTO.trigger.cron.custom
                        break
                }
                break
            case ON_DEMAND:
                dbScript.triggerType = TriggerType.ON_DEMAND
                break
            case CHECKLIST_TASK_CHECKED:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.CHECKLIST_TASK_CHECKED
                dbScript.entityClass = scriptDTO.trigger.entityName
                if(scriptDTO.trigger.parameterId)
                    dbScript.entityAttribute = String.valueOf(scriptDTO.trigger.parameterId)
                else
                    dbScript.entityAttribute = null
                break
            case CHECKLIST_COMPLETED:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.CHECKLIST_COMPLETED
                dbScript.entityClass = scriptDTO.trigger.entityName
                if(scriptDTO.trigger.parameterId)
                    dbScript.entityAttribute = String.valueOf(scriptDTO.trigger.parameterId)
                else
                    dbScript.entityAttribute = null
                break
            case TAG_ADDED:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.TAG_ADDED
                dbScript.entityClass = scriptDTO.trigger.entityName
                if(scriptDTO.trigger.parameterId)
                    dbScript.entityAttribute = String.valueOf(scriptDTO.trigger.parameterId)
                else
                    dbScript.entityAttribute = null
                break
            case TAG_REMOVED:
                dbScript.triggerType = TriggerType.ONCOURSE_EVENT
                dbScript.systemEventType = SystemEventType.TAG_REMOVED
                dbScript.entityClass = scriptDTO.trigger.entityName
                if(scriptDTO.trigger.parameterId)
                    dbScript.entityAttribute = String.valueOf(scriptDTO.trigger.parameterId)
                else
                    dbScript.entityAttribute = null
                break
        }

        dbScript
    }

    @Override
    void validateModelBeforeSave(ScriptDTO dto, ObjectContext context, Long id) {
        super.validateModelBeforeSave(dto, context, id, false, true)
        // an automation of the onCourse Assistant saves only as its approved blocks (SST-264); Script.validateForSave
        // checks it again for every other way of saving it
        String assistantProblem = AssistantScriptGuard.problem(dto.keyCode, dto.name,
                AssistantScriptGuard.bodyToSave(dto.keyCode, trimToNull(dto.content)),
                (dto.options?.size() ?: 0) + (dto.variables?.size() ?: 0))
        if (assistantProblem) {
            validator.throwClientErrorException(id, 'content', assistantProblem)
        }
        ScriptValidator scriptValidator = new ScriptValidator(dto.content)
        validateQueries(cayenneService.newReadonlyContext, aqlService, dto)

        if (!scriptValidator.scriptHasCorrectDefinition()) {
            validator.throwClientErrorException('content', "Script body has invalid structure")
        }
        if (isBlank(dto.entity) && dto.trigger.type in [ON_CREATE, ON_EDIT, ON_CREATE_AND_EDIT, ON_DELETE]) {
            validator.throwClientErrorException('entity', "Script entity is required")
        }

        if (dto.trigger.type == SCHEDULE) {
            if ((!dto.trigger.cron) || (!dto.trigger.cron.scheduleType)) {
                validator.throwClientErrorException('trigger.cron.scheduleType', "ScheduleType should be specified for this trigger")
            }
            if (dto.trigger.cron.scheduleType == ScheduleTypeDTO.CUSTOM && (!dto.trigger.cron.custom)) {
                validator.throwClientErrorException('trigger.cron.custom', "Cron should be specified")
            }
        }

        if ((!dto.trigger) || (!dto.trigger.type)) {
            validator.throwClientErrorException('trigger', "Script trigger should be specified")
        }

        if ((entityDao as ScriptDao).hasTheSameName(context,dto.name, id)) {
            validator.throwClientErrorException('trigger', "Script name must be unique")
        }

    }

    @Override
    void validateModelBeforeRemove(Script script) {
        super.validateModelBeforeRemove(script)
    }

    String execute(ExecuteScriptRequestDTO request) {

        ObjectContext context = cayenneService.newContext
        Script script = getEntityAndValidateExistence(context, request.scriptId)
        String refusal = executeRefusal(script)
        if (refusal) {
            EntityValidator.throwForbiddenErrorException(new ValidationErrorDTO(script.id?.toString(), null, refusal))
        }
        Map<String, Object> variables = getVariablesMap(request.variables, script)

        if (script.entity) {
            List<CayenneDataObject> records = ExportFunctions.getSelectedRecords(script.entity, request.searchQuery.search, request.searchQuery.filter,request.searchQuery.tagGroups, [], aql, context)
            return executeScript(script, variables, records)
        } else {
            return executeScript(script, variables)

        }
    }

    /**
     * An automation of the assistant is checked with what the upload would add: options and variables are saved after
     * the fields, so the guard at their save would refuse them only once the fields are saved (SST-264, F18).
     */
    @Override
    protected void validateConfigs(Script script, Map<String, Object> props) {
        int bindings = ((props?.get('options') as List)?.size() ?: 0) + ((props?.get('variables') as List)?.size() ?: 0)
        String problem = AssistantScriptGuard.problem(script.keyCode, script.name, script.script, bindings)
        if (problem) {
            throw new ValidationException(problem)
        }
    }

    static final String DISABLED_ASSISTANT_AUTOMATION = 'An automation of the onCourse Assistant runs only once a person ' +
            'enables it on the Automations screen.'
    static final String ASSISTANT_AUTOMATION_NOT_ON_DEMAND = 'An automation of the onCourse Assistant runs on demand only ' +
            'if its trigger is On demand.'
    static final String DISABLED_SCRIPT = 'This automation isn\'t enabled. Only someone allowed to edit automations can run it.'

    /**
     * Who may run a script on demand, before any record is selected (SST-264, F15). Saving disabled is what keeps an
     * automation from running until a person enables it, and every role may view automations, so viewing them isn't
     * enough to run one that isn't enabled:
     * <ul>
     *     <li>an automation of the onCourse Assistant runs only once enabled, and only if its trigger is On demand, for
     *     anyone, admins included;</li>
     *     <li>another script that isn't enabled runs only for someone allowed to edit it, as its author does from the
     *     Automations screen to try it before enabling it;</li>
     *     <li>the records a script runs on are selected only if the user's role allows viewing them, as their list
     *     needs. An entity without a view permission of its own (e.g. Student, part of a contact) isn't checked: its
     *     path has no permission configured, so the check would refuse everyone, admins included (SST-264, F15).</li>
     * </ul>
     *
     * @return why the user may not run the script, or null
     */
    String executeRefusal(Script script) {
        boolean assistant = AssistantScriptGuard.isAssistantScript(script.keyCode)
        if (script.automationStatus != AutomationStatus.ENABLED) {
            if (assistant) {
                return DISABLED_ASSISTANT_AUTOMATION
            }
            if (!permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/list/entity/script/' + script.id, HttpMethod.PUT).successful) {
                return DISABLED_SCRIPT
            }
        }
        if (assistant && script.triggerType != TriggerType.ON_DEMAND) {
            return ASSISTANT_AUTOMATION_NOT_ON_DEMAND
        }
        if (script.entity && LazyApiPermission.keyCodeOfEntity(script.entity) != null) {
            String path = PermissionServiceFactory.ROOT_API + '/v1/list/plain?entity=' + URLEncoder.encode(script.entity, StandardCharsets.UTF_8)
            if (!permissionService.hasAccess(path, HttpMethod.GET).successful) {
                return "Your role doesn't allow viewing ${script.entity} records, which this automation runs on.".toString()
            }
        }
        return null
    }

    ScriptResult getResult (String proccessId) {
        try {
            return executorManager.getResult(proccessId) as ScriptResult
        } catch (Exception e) {
            logger.catching(e)
            validator.throwClientErrorException("ScriptExecutionResultGetting", e.message)
        }
    }

    private String executeScript(Script script, Map<String, Object> variables, List<CayenneDataObject> records =[]) {
        logger.warn("Execute script id {}, user id: {}", script.id, systemUserService.currentUser?.id)

        ScriptParameters scriptParameters = ScriptParameters.empty()
        scriptParameters.add(GroovyScriptService.SYSTEM_USER, systemUserService.currentUser)
        variables.each { name, value ->
            scriptParameters.add(name, value)
        }

        return executorManager.submit(new Callable() {
            @Override
            ScriptResult call() throws Exception {
                ScriptResult result = null
                if (records.empty) {
                    result = groovyScriptService.runAndWait(script, scriptParameters)
                } else {
                    for (CayenneDataObject record : records) {
                        result = groovyScriptService.runAndWait(script, new ScriptParameters(scriptParameters).fillDefaultParameters(record))
                        if (result.type == FAILURE) {
                            return result
                        }
                    }
                }
                result.name = script.name
                result.resultOutputType = script.outputType
                return result
            }
        })
    }

    @Override
    Script updateInternal(ScriptDTO dto) {
        Script dbScript = super.updateInternal(dto) as Script
        updateTrigger(dto, dbScript)
        dbScript.getContext().commitChanges()
    }

    List<ScriptStatisticDTO> getLastRunsStatistic(){
        def context = cayenneService.getNewReadonlyContext();
        def lastScriptIds = ObjectSelect.columnQuery(Audit.class, Audit.ENTITY_ID)
                .where(Audit.ACTION.in(AuditAction.SCRIPT_EXECUTED, AuditAction.SCRIPT_FAILED))
                .orderBy(Audit.CREATED.desc())
                .distinct()
                .limit(10)
                .select(context)

        def scripts = ObjectSelect.query(Script)
                .where(Script.ID.in(lastScriptIds))
                .select(context)

        return scripts.collect {toRestStatistic(it)}
    }
}
