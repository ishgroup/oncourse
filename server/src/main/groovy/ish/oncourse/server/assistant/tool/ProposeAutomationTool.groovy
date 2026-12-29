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

import com.google.inject.Inject
import com.google.inject.Singleton
import groovy.transform.CompileStatic
import ish.common.types.AutomationStatus
import ish.common.types.EntityEvent
import ish.common.types.MessageType
import ish.common.types.SystemEventType
import ish.common.types.TriggerType
import ish.persistence.Preferences
import ish.oncourse.aql.AqlService
import ish.oncourse.aql.CompilationError
import ish.oncourse.aql.CompilationResult
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.function.EntityFunctions
import ish.oncourse.server.api.v1.model.SearchCountDTO
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.cayenne.EmailTemplate
import ish.oncourse.server.cayenne.Preference
import ish.oncourse.server.cayenne.Report
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.security.api.permission.LazyApiPermission
import ish.scripting.CronExpressionType
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.access.DataContext
import org.apache.cayenne.map.ObjEntity
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SQLSelect
import org.apache.cayenne.validation.SimpleValidationFailure
import org.apache.cayenne.validation.ValidationException
import org.apache.cayenne.validation.ValidationFailure
import org.apache.cayenne.validation.ValidationResult
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import java.util.regex.Pattern
import java.time.Clock

/**
 * Proposes a new automation, on a review card for the user to confirm: built only from the approved blocks of the
 * Automations screen's script editor (a trigger, then query, message and report blocks; see {@link AutomationBlocks}),
 * never from free-form Groovy. Confirm saves it disabled ("Installed but disabled"); enabling it stays a human action on
 * the Automations screen. The assistant never runs a script, and no tool of it does: running one is deny-listed
 * ({@link AssistantDenyList#SCRIPT_EXECUTION}).
 * <p>
 * Only for users whose role may create automations (Scripts, as the permission service checks POST
 * /v1/list/entity/script, including that operation's scripting licence check): the executor refuses the call for anyone else, naming the roles that can, and Confirm checks it
 * again. The blocks are checked at the proposal and again at Confirm, on what the change set holds: a script body that
 * isn't exactly approved blocks is never saved. Its audit entry holds the automation as it was saved.
 * <p>
 * Automations that send messages, change many records or touch money still need a second admin's approval under the
 * Q13 recommendation; that is not part of this tool (SST-263 follows the rest of Q13, not yet approved by the PO).
 * <p>
 * Once saved, the user can undo it (A-21): Undo deletes the automation, as the Automations screen's Delete does through
 * DELETE /v1/list/entity/script/{id}, only while it is exactly as it was saved: still disabled, not edited and without
 * options or variables. Otherwise Undo is refused and says why; the user deletes it themselves.
 */
@Singleton
@CompileStatic
class ProposeAutomationTool implements AssistantUndoableTool, AssistantViewingTool {

    static final String NAME = 'propose_automation'
    static final String AUTOMATION_NAME = 'name'
    static final String DESCRIPTION = 'description'
    static final String TRIGGER = 'trigger'
    static final String BLOCKS = 'blocks'

    static final String TRIGGER_TYPE = 'type'
    static final String TRIGGER_ENTITY = 'entity'
    static final String TRIGGER_SCHEDULE = 'schedule'

    static final Set<String> INPUTS = ([AUTOMATION_NAME, DESCRIPTION, TRIGGER, BLOCKS] as LinkedHashSet<String>).asImmutable()

    // the operation of the Automations screen's Save of a new automation: the executor checks it before the proposal
    static final String SCRIPT_PATH = '/v1/list/entity/script'

    // as the Automations screen checks a name: at most 100 characters, no quotation marks
    static final String NAME_PATTERN = /[A-Za-z0-9 _()&,.:+-]{1,100}/
    static final int MAX_DESCRIPTION_CHARS = 500
    static final String KEY_CODE_PREFIX = 'assistant.'
    static final int MAX_KEY_CODE_CHARS = 80

    static final String SAVED_STATUS = 'Installed but disabled'
    // the field of the card's row that shows the whole text of a plain email
    static final String EMAIL_BODY = 'Email body'

    static final String NOT_ALLOWED = "Your role doesn't allow creating automations (Scripts)."
    static final String NOT_BLOCKS = 'The automation is no longer made of approved blocks only, so it is never saved.'
    static final String SAVED_DISABLED = 'Nothing runs now: the automation is saved disabled. Someone whose role allows ' +
            'editing automations enables it on the Automations screen.'
    static final String NOT_UNDOABLE = 'Undo deletes the automation only while it is as it was saved, disabled and not ' +
            'edited: once someone enables or edits it, delete it yourself on the Automations screen.'
    static final String NOT_ALLOWED_TO_DELETE = "Your role doesn't allow deleting automations (Scripts), so it can't be undone."
    static final String UNDO_GONE = 'Nothing was undone: the automation was deleted since it was saved.'
    static final String UNDO_ENABLED = 'Nothing was undone: the automation was enabled since it was saved, so it may have ' +
            'run. Disable or delete it yourself on the Automations screen.'
    static final String UNDO_EDITED = 'Nothing was undone: the automation was edited since it was saved. Delete it ' +
            'yourself on the Automations screen if you no longer want it.'
    // at most AssistantChangeSetService.MAX_FAILURE_LENGTH characters, so Confirm shows it whole
    static final String TO_OUTSIDE = "A plain email of an automation may only go to an active onCourse user's email " +
            "address, never outside the college. Send it to such a user, e.g. the user who asked."
    static final String FROM_NOT_COLLEGE = "An email of an automation is sent only from the college's email from address. " +
            "Leave from empty: the email is then sent from that address."
    static final String NO_COLLEGE_FROM = "The college's email from address isn't set, or isn't one plain email address, so " +
            "an automation can't send email. Ask an admin to set it on the Preferences screen first."
    static final String NOT_EMAIL_TEMPLATE = "That template is an SMS or a post template. An automation of the onCourse " +
            "Assistant sends only email templates: choose an email template, or ask the user."
    static final String REPORT_TO_TEMPLATE = "An email template after a report block would attach the report's PDF of all the " +
            "records to every recipient. Send the report as a plain email to an onCourse user instead."

    /**
     * The triggers of the Automations screen the assistant may set, by the name the screen shows. Triggers on a tag or
     * a checklist need the id of the tag or checklist, and custom cron schedules are left to the screen.
     */
    static final Map<String, Trigger> TRIGGERS = [
            'On demand'             : new Trigger(TriggerType.ON_DEMAND, null, null, false, true),
            'Schedule'              : new Trigger(TriggerType.CRON, null, null, false, false),
            'On create'             : new Trigger(TriggerType.ENTITY_EVENT, EntityEvent.CREATE, null, true, false),
            'On edit'               : new Trigger(TriggerType.ENTITY_EVENT, EntityEvent.UPDATE, null, true, false),
            'On create and edit'    : new Trigger(TriggerType.ENTITY_EVENT, EntityEvent.CREATE_OR_UPDATE, null, true, false),
            'On delete'             : new Trigger(TriggerType.ENTITY_EVENT, EntityEvent.REMOVE, null, true, false),
            // the record each event carries, as it is posted: EnrolmentSuccessfulListener, CancelEnrolmentService,
            // CancelClassHelper and ClassPublishListener. The Payslip events aren't offered: the assistant doesn't work
            // with payslips (SST-264, F16)
            'Enrolment successful'  : new Trigger(TriggerType.ONCOURSE_EVENT, SystemEventType.ENROLMENT_SUCCESSFUL, 'Enrolment'),
            'Enrolment cancelled'   : new Trigger(TriggerType.ONCOURSE_EVENT, SystemEventType.ENROLMENT_CANCELLED, 'Enrolment'),
            'Class cancelled'       : new Trigger(TriggerType.ONCOURSE_EVENT, SystemEventType.CLASS_CANCELLED, 'CourseClass'),
            'Class published on web': new Trigger(TriggerType.ONCOURSE_EVENT, SystemEventType.CLASS_PUBLISHED, 'CourseClass'),
    ].asImmutable() as Map<String, Trigger>

    /**
     * The schedules of the Schedule trigger, by the name the Automations screen shows
     */
    static final Map<String, CronExpressionType> SCHEDULES = [
            'Daily morning (about 6am)': CronExpressionType.DAILY_MORNING,
            'Daily evening (about 8pm)': CronExpressionType.DAILY_EVENING,
            'Weekly (Monday about 7am)': CronExpressionType.WEEKLY_MONDAY,
            'Hourly'                   : CronExpressionType.HOURLY,
    ].asImmutable() as Map<String, CronExpressionType>

    /**
     * Entities an automation may be triggered by or query: those of the lists the assistant filters
     */
    static final List<String> ENTITIES = FilterListTool.ENTITIES

    /**
     * A trigger of the Automations screen, as ScriptApiService.updateTrigger saves it.
     */
    static final class Trigger {
        final TriggerType type
        final EntityEvent entityEvent
        final SystemEventType systemEvent
        final boolean entityRequired
        final boolean entityAllowed
        /**
         * The entity of the record an onCourse event carries, which the automation gets as its records, or null
         */
        final String eventEntity

        Trigger(TriggerType type, EntityEvent entityEvent, SystemEventType systemEvent, boolean entityRequired,
                boolean entityOptional) {
            this.type = type
            this.entityEvent = entityEvent
            this.systemEvent = systemEvent
            this.entityRequired = entityRequired
            this.entityAllowed = entityRequired || entityOptional
            this.eventEntity = null
        }

        Trigger(TriggerType type, SystemEventType systemEvent, String eventEntity) {
            this.type = type
            this.entityEvent = null
            this.systemEvent = systemEvent
            this.entityRequired = false
            this.entityAllowed = false
            this.eventEntity = eventEntity
        }
    }

    private final ICayenneService cayenneService
    private final AqlService aqlService
    private final IPermissionService permissionService
    private final CountRecordsTool countRecords
    private final AssistantConfig config
    private final Clock clock
    // whether the college allows the assistant student data, for the counts of the card's warnings; none without it
    private PreferenceController preferenceController

    @Inject
    ProposeAutomationTool(ICayenneService cayenneService, AqlService aqlService, IPermissionService permissionService,
                          CountRecordsTool countRecords, AssistantConfig config) {
        this(cayenneService, aqlService, permissionService, countRecords, config, Clock.systemDefaultZone())
    }

    ProposeAutomationTool(ICayenneService cayenneService, AqlService aqlService, IPermissionService permissionService,
                          CountRecordsTool countRecords, AssistantConfig config, Clock clock) {
        this.cayenneService = cayenneService
        this.aqlService = aqlService
        this.permissionService = permissionService
        this.countRecords = countRecords
        this.config = config
        this.clock = clock
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return """\
Proposes a new automation, on a review card under your reply: the user reviews it and confirms it themselves, and it \
is saved disabled. Nothing is saved until they do, you can never confirm it, and you can never enable or run an \
automation: enabling it stays the user's action on the Automations screen. Use it when the user asks for an \
automation, e.g. "Every Monday email me the enrolments of the past week". Build it only from the approved blocks: \
a trigger, then query blocks (records = the entity's records an AQL search finds), message blocks (an email \
template sent to the records, or a plain email to one active onCourse user's address, e.g. the user's own; both are \
sent from the college's email from address, so leave from empty) and report blocks (a PDF report of the records, \
which every later message attaches, so only a plain email may follow it, never an email template). Never write Groovy: there is no input for it, and anything that isn't these blocks \
is refused. When the user asks for custom Groovy, code, imports, or passwords, tokens or keys in an automation, \
don't call this tool: say the assistant only builds automations from the approved blocks and never holds \
credentials, and that a developer can write custom scripts on the Automations screen. Values are plain text \
without \$, quotes, backslashes or braces; AQL may use double quotes. After it, say in one sentence what the card \
proposes and that it is saved disabled, and never say the automation was saved or enabled.""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        Map<String, Object> blockFields = [
                type          : [type: 'string', enum: AutomationBlocks.TYPES, description: 'The block: query, message or report'] as Map<String, Object>,
                entity        : [type: 'string', description: "query: entity of the records, one of ${ENTITIES.join(', ')}".toString()] as Map<String, Object>,
                query         : [type: 'string', description: 'query: AQL search of the records, e.g. createdOn last week'] as Map<String, Object>,
                template      : [type: 'string', description: 'message: key code of the email template sent to the records'] as Map<String, Object>,
                from          : [type: 'string', description: "message: leave empty; only the college's email from address is allowed"] as Map<String, Object>,
                to            : [type: 'string', description: "message without a template: the one active onCourse user's email address it is sent to"] as Map<String, Object>,
                subject       : [type: 'string', description: 'message without a template: the subject'] as Map<String, Object>,
                content       : [type: 'string', description: 'message without a template: the plain text body'] as Map<String, Object>,
                keycode       : [type: 'string', description: 'report: key code of the PDF report of the records'] as Map<String, Object>,
                fileName      : [type: 'string', description: 'report: optional file name of the PDF'] as Map<String, Object>,
        ] as Map<String, Object>
        return [
                (AUTOMATION_NAME): [type: 'string', description: 'Name of the automation, unique, e.g. "Weekly enrolments email"'] as Map<String, Object>,
                (DESCRIPTION)    : [type: 'string', description: 'What it does, in one or two sentences; may be empty'] as Map<String, Object>,
                (TRIGGER)        : [type       : 'object',
                                    description: 'When it runs',
                                    properties : [
                                            (TRIGGER_TYPE)    : [type: 'string', enum: new ArrayList<String>(TRIGGERS.keySet()), description: 'The trigger, as the Automations screen names it'] as Map<String, Object>,
                                            (TRIGGER_ENTITY)  : [type: 'string', description: "On create, On edit, On create and edit, On delete: the entity whose records trigger it, one of ${ENTITIES.join(', ')}; On demand: optional entity of the records it runs on; otherwise empty".toString()] as Map<String, Object>,
                                            (TRIGGER_SCHEDULE): [type: 'string', description: "Schedule: one of ${SCHEDULES.keySet().join(', ')}; otherwise empty".toString()] as Map<String, Object>,
                                    ] as Map<String, Object>,
                                    required   : [TRIGGER_TYPE, TRIGGER_ENTITY, TRIGGER_SCHEDULE],
                                    additionalProperties: false] as Map<String, Object>,
                (BLOCKS)         : [type       : 'array',
                                    description: "The blocks, in the order they run, at most ${AutomationBlocks.MAX_BLOCKS}: each with its type and the fields of that type; give the fields it doesn't use empty".toString(),
                                    items      : [type: 'object', properties: blockFields, required: new ArrayList<String>(blockFields.keySet()),
                                                  additionalProperties: false] as Map<String, Object>] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.PROPOSE
    }

    /**
     * Saving a new automation, as the Automations screen does: the executor refuses the call, naming the roles that
     * can, unless the permission service allows the operation: the user's role may create automations, and the
     * operation's licence check (license.scripting in its x-permission) passes.
     */
    @Override
    String getApiPath() {
        return SCRIPT_PATH
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.POST
    }

    @Override
    boolean isReturnsStudentData() {
        return false
    }

    /**
     * Only when the server allows data changes: the pilot stays read-only.
     */
    @Override
    boolean isPilotAllowed() {
        return config.dataChanges
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        try {
            draft(input)
            return null
        } catch (AssistantToolException e) {
            return e.message
        }
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return Collections.<String, String>emptyMap()
    }

    /**
     * The records the automation reads when it runs: the trigger's entity, or the record of its onCourse event, those
     * its queries find, and those their searches read through relations, e.g. the enrolments of
     * {@code student.enrolments.status == SUCCESS} on Contact (SST-264, F17). The user's role must allow viewing them.
     * Only entities with a view permission of their own are listed: a part of another record, e.g. Student of Contact,
     * or a tag relation has none, so its list can't be checked. A search the deny-list refuses lists only its entity, so
     * the deny-list's refusal is the one given.
     */
    @Override
    List<String> viewedEntities(Map<String, Object> input) {
        Draft draft = draft(input)
        List<String> entities = []
        String triggering = triggeringEntity(draft)
        if (triggering) {
            entities.add(triggering)
        }
        draft.blocks.findAll { AutomationBlocks.Block it -> it.type == AutomationBlocks.QUERY }.each { AutomationBlocks.Block it ->
            entities.add(it.get(AutomationBlocks.ENTITY))
            entities.addAll(readThroughRelations(it))
        }
        return entities.unique()
    }

    /**
     * @return the entities with a view permission of their own the search of the query block reads through its
     * relations; none if it can't be read, as the deny-list then refuses it
     */
    private List<String> readThroughRelations(AutomationBlocks.Block query) {
        ToolDataAccess access
        try {
            access = countRecords.dataAccess([(CountRecordsTool.ENTITY): query.get(AutomationBlocks.ENTITY),
                                              (CountRecordsTool.AQL)   : query.get(AutomationBlocks.AQL)] as Map<String, Object>)
        } catch (RuntimeException ignored) {
            // dataAccess refuses what can't be read
            return Collections.<String>emptyList()
        }
        if (access.denied || access.unsupported) {
            return Collections.<String>emptyList()
        }
        return access.entities.findAll { String it -> LazyApiPermission.keyCodeOfEntity(it) != null }.toList()
    }

    /**
     * What the queries read, checked as count_records checks a search: deny-listed data and data it can't check are
     * refused. The proposal reads no records itself, so student data isn't refused here: the automation reads it only
     * once a person enables it. The counts of its warnings (G-07) are left out instead while the college doesn't allow
     * the assistant student data.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        Draft draft = draft(input)
        String event = TRIGGERS.get(draft.triggerName).eventEntity
        if (event) {
            ToolDataAccess access = countRecords.dataAccess([(CountRecordsTool.ENTITY): event] as Map<String, Object>)
            if (access.denied || access.unsupported) {
                return new ToolDataAccess(access.denied, access.deniedEntity, access.unsupported, new TreeSet<String>())
            }
        }
        for (AutomationBlocks.Block block : draft.blocks.findAll { AutomationBlocks.Block it -> it.type == AutomationBlocks.QUERY }) {
            ToolDataAccess access = countRecords.dataAccess([(CountRecordsTool.ENTITY): block.get(AutomationBlocks.ENTITY),
                                                             (CountRecordsTool.AQL)   : block.get(AutomationBlocks.AQL)] as Map<String, Object>)
            if (access.denied || access.unsupported) {
                return new ToolDataAccess(access.denied, access.deniedEntity, access.unsupported, new TreeSet<String>())
            }
        }
        return ToolDataAccess.NONE
    }

    /**
     * Never called: the executor asks for a proposal instead. No tool of the assistant runs a script.
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        throw new UnsupportedOperationException('A propose tool only proposes')
    }

    @Override
    AssistantChangeSet propose(Map<String, Object> input, AssistantRequest request) throws AssistantToolException {
        Draft draft = draft(input)
        ObjectContext context = cayenneService.newReadonlyContext
        // a message without a from is sent from the college's email from address (SST-264): the draft names it, so the
        // card, the saved script and Confirm's check all hold the sender that sends it
        draft.blocks = withCollegeFrom(draft.blocks, collegeFrom(context))
        String problem = recordsProblem(draft, context)
        if (problem) {
            throw new AssistantToolException(problem)
        }
        if (existingByName(draft.name, context) != null) {
            throw new AssistantToolException("There is an automation called \"${draft.name}\" already. Choose another name.".toString())
        }
        String keyCode = keyCode(draft.name, context)
        String body = AutomationBlocks.render(draft.blocks)
        // the structural checks on the body itself, as text and as Groovy reads it: exactly the approved blocks,
        // nothing else
        if (AutomationBlocks.parse(body) != draft.blocks || !AutomationBlocks.compiledShapeAllowed(body)) {
            throw new AssistantToolException('The automation is made of approved blocks only, and these blocks are not.')
        }

        List<String> problems = problemsOf(draft, keyCode, body)
        if (!mayCreate()) {
            problems.add(0, NOT_ALLOWED)
        }
        List<String> warnings = []
        if (draft.blocks.any { AutomationBlocks.Block it -> it.type == AutomationBlocks.MESSAGE }) {
            warnings.add('Once enabled, it sends emails every time it runs: check who receives them before enabling it.')
        }
        if (draft.schedule) {
            warnings.add("Once enabled, it runs ${draft.schedule.toLowerCase()}.".toString())
        }
        warnings.addAll(attachmentWarnings(draft))
        warnings.addAll(noRecordsWarnings(draft))
        warnings.addAll(recipientsNowWarnings(draft, context))
        List<String> notAffected = [SAVED_DISABLED,
                                    'No records change: it only saves the automation.',
                                    'Your other automations.']

        Map<String, Object> target = [name       : draft.name, description: draft.description, keyCode: keyCode,
                                      trigger    : draft.triggerName, entity: draft.entity, schedule: draft.schedule,
                                      blocks     : draft.blocks.collect { AutomationBlocks.Block it -> it.toMap() },
                                      body       : body] as Map<String, Object>
        String record = "Automation \"${draft.name}\"".toString()
        List<AssistantChangeSet.Change> changes = []
        changes.add(row(record, 'Name', draft.name, target))
        if (draft.description) {
            changes.add(row(record, 'Description', draft.description))
        }
        changes.add(row(record, 'Trigger', triggerLabel(draft)))
        draft.blocks.eachWithIndex { AutomationBlocks.Block block, int index ->
            changes.add(row(record, "Block ${index + 1}: ${block.type.capitalize()}".toString(),
                    blockLabel(block, attachesReport(draft.blocks, index))))
            // the whole text a plain email sends, so the user reviews every word of it, not only its subject (SST-264)
            if (block.type == AutomationBlocks.MESSAGE && !block.templateMessage) {
                changes.add(row(record, "Block ${index + 1}: ${EMAIL_BODY}".toString(), block.get(AutomationBlocks.CONTENT)))
            }
        }
        changes.add(row(record, 'Status', SAVED_STATUS))
        String title = "Save the automation \"${draft.name}\", disabled".toString()
        return new AssistantChangeSet(UUID.randomUUID().toString(), request, NAME, title, changes, notAffected, warnings,
                problems, [NOT_UNDOABLE], clock.millis())
    }

    private static AssistantChangeSet.Change row(String record, String field, String after) {
        return row(record, field, after, Collections.<String, Object>emptyMap())
    }

    private static AssistantChangeSet.Change row(String record, String field, String after, Map<String, Object> target) {
        // every row is of the new automation, which Undo deletes: no record before it, the one Confirm saves after it
        Map<String, Map<String, Object>> proposed = new LinkedHashMap<String, Map<String, Object>>()
        proposed.put(AssistantChangeSet.Change.writtenRecord('Script', null, record), Collections.<String, Object>emptyMap())
        return new AssistantChangeSet.Change('Script', null, record, field, null, after, target, proposed)
    }

    /**
     * The one check of whether the current user may create automations, for the proposal's Confirm and Confirm itself:
     * the permission of the Automations screen's Save of a new automation, POST /v1/list/entity/script. The permission
     * service checks that operation as the REST API does, so the result includes its scripting licence check: the
     * operation's x-permission names license.scripting, which the permission service adds to the operation's checks
     * (ChainPermissionBuilder, LicensePermission). This tool makes no separate licence check.
     */
    boolean mayCreate() {
        return permissionService.hasAccess(PermissionServiceFactory.ROOT_API + SCRIPT_PATH, HttpMethod.POST).successful
    }

    /**
     * Confirm checks again what the proposal checked of the user and of what the automation reads: the user's role
     * still allows creating automations, and viewing every entity the automation reads, and its queries read no
     * deny-listed data (SST-264). The role may have changed since the proposal.
     */
    @Override
    String refusal(AssistantChangeSet changeSet) {
        if (!mayCreate()) {
            return NOT_ALLOWED
        }
        Map<String, Object> input = inputOf(changeSet)
        try {
            draft(input)
        } catch (AssistantToolException ignored) {
            // apply refuses it, saving nothing
            return null
        }
        return AssistantToolExecutor.confirmRefusal(permissionService, this, input)
    }

    /**
     * @return the tool's input the change set was proposed from, as its target holds it
     */
    private static Map<String, Object> inputOf(AssistantChangeSet changeSet) {
        Map<String, Object> target = changeSet.changes[0].target
        return [(AUTOMATION_NAME): target.name, (DESCRIPTION): target.description,
                (TRIGGER)        : [(TRIGGER_TYPE): target.trigger, (TRIGGER_ENTITY): target.entity ?: '',
                                    (TRIGGER_SCHEDULE): target.schedule ?: ''],
                (BLOCKS)         : target.blocks] as Map<String, Object>
    }

    /**
     * Checks the automation again, from what the change set holds, and saves it disabled. A body that isn't exactly
     * the approved blocks, or blocks that no longer check out, are refused and nothing is saved.
     *
     * An automation of the same name or key code saved meanwhile, e.g. by another change set confirmed at the same
     * time, is never saved twice: the database schema has a unique index on Script.name (index name, in
     * 01.initial.schema.yml) and on Script.keyCode (unique_keyCode_constraint, in 143.upgrade.yml), so of two Confirms
     * that both pass the check below only one commits, and the other fails and saves nothing. The test database is
     * built from the Cayenne model without these indexes, so no test covers this.
     *
     * @return false, saving nothing, if an automation of that name or key code was saved meanwhile
     */
    @Override
    boolean apply(AssistantChangeSet changeSet, ObjectContext context) {
        Map<String, Object> target = changeSet.changes[0].target
        Draft draft
        try {
            draft = ProposeAutomationTool.draft(inputOf(changeSet))
        } catch (AssistantToolException ignored) {
            throw invalid(NOT_BLOCKS)
        }
        String body = target.body as String
        if (body != AutomationBlocks.render(draft.blocks) || AutomationBlocks.parse(body) != draft.blocks ||
                !AutomationBlocks.compiledShapeAllowed(body)) {
            throw invalid(NOT_BLOCKS)
        }
        String problem = recordsProblem(draft, context)
        if (problem) {
            throw invalid(problem)
        }
        String keyCode = target.keyCode as String
        if (!(keyCode ==~ AutomationBlocks.KEY_CODE) || !keyCode.startsWith(KEY_CODE_PREFIX)) {
            throw invalid(NOT_BLOCKS)
        }
        if (existingByName(draft.name, context) != null || existingByKeyCode(keyCode, context) != null) {
            return false
        }

        newScript(context, draft, keyCode, body)
        return true
    }

    /**
     * The automation Confirm saved, as stored right after its commit, with its id, for every row of the card: Undo
     * deletes it only while it is so.
     *
     * @return the automation by the key the rows were proposed with, or no records if it can't be found
     */
    @Override
    List<Map<String, Map<String, Object>>> appliedRecords(AssistantChangeSet changeSet, ObjectContext context) {
        Script script = existingByKeyCode(changeSet.changes[0].target.keyCode as String, context)
        if (script == null) {
            return changeSet.changes.collect { AssistantChangeSet.Change it -> Collections.<String, Map<String, Object>>emptyMap() }
        }
        Map<String, Object> stored = stored(context, script)
        return changeSet.changes.collect { AssistantChangeSet.Change change ->
            [(change.proposedRecords.keySet().first()): stored] as Map<String, Map<String, Object>>
        }
    }

    /**
     * Deleting the automation, as the Automations screen's Delete does through DELETE /v1/list/entity/script/{id}.
     */
    @Override
    String undoRefusal(AssistantChangeSet changeSet) {
        Long id = savedId(changeSet)
        return permissionService.hasAccess(PermissionServiceFactory.ROOT_API + SCRIPT_PATH + '/' + (id ?: 0L), HttpMethod.DELETE).successful
                ? null : NOT_ALLOWED_TO_DELETE
    }

    /**
     * Deletes the automation Confirm saved, if it is still exactly as saved: disabled, not edited, without options or
     * variables. An automation that was enabled may have run, and one that was edited is someone's work now, so neither is
     * deleted.
     *
     * @throws AssistantUndoRefusedException if it was deleted, enabled or edited since
     */
    @Override
    boolean undo(AssistantChangeSet changeSet, ObjectContext context) {
        List<Map<String, Map<String, Object>>> applied = changeSet.appliedRecords
        Long id = savedId(changeSet)
        if (applied == null || id == null) {
            return false
        }
        // locked until the transaction ends, so no one enables or edits it between the check and the commit
        SQLSelect.scalarQuery("SELECT id FROM Script WHERE id = ${id} FOR UPDATE".toString(), Long).select(context)
        Script script = ObjectSelect.query(Script).where(Script.ID.eq(id)).selectOne(context)
        if (script == null) {
            throw new AssistantUndoRefusedException(UNDO_GONE)
        }
        if (script.automationStatus != AutomationStatus.INSTALLED_DISABLED) {
            throw new AssistantUndoRefusedException(UNDO_ENABLED)
        }
        if (!script.automationBindings.empty || !ProposeClassFeeTool.sameRecords([saved: stored(context, script)] as Map<String, Map<String, Object>>,
                [saved: applied[0].values().first()] as Map<String, Map<String, Object>>)) {
            throw new AssistantUndoRefusedException(UNDO_EDITED)
        }
        context.deleteObject(script)
        return true
    }

    // the key of the record's id in the records read after Confirm's commit
    private static final String ID = '@id'

    private static Map<String, Object> stored(ObjectContext context, Script script) {
        Map<String, Object> stored = new TreeMap<String, Object>(ProposeClassFeeTool.snapshot(context as DataContext, script))
        stored.put(ID, AssistantLinks.id(script))
        return stored
    }

    /**
     * @return the id of the automation Confirm saved, or null before it is applied
     */
    private static Long savedId(AssistantChangeSet changeSet) {
        Map<String, Object> saved = changeSet.appliedRecords?.getAt(0)?.values()?.find() as Map<String, Object>
        return saved?.get(ID) as Long
    }

    /**
     * The checks of saving the automation, on one built in a throwaway context and never committed.
     *
     * @return why it can't be saved, empty if it can
     */
    private List<String> problemsOf(Draft draft, String keyCode, String body) {
        ObjectContext context = cayenneService.newContext
        try {
            ValidationResult result = new ValidationResult()
            newScript(context, draft, keyCode, body).validateForInsert(result)
            return result.failures.collect { ValidationFailure it -> String.valueOf(it.description) }
        } finally {
            context.rollbackChanges()
        }
    }

    /**
     * @return the automation, as the Automations screen's Save of a new one makes it, disabled, not committed
     */
    private static Script newScript(ObjectContext context, Draft draft, String keyCode, String body) {
        Script script = context.newObject(Script)
        script.name = draft.name
        script.keyCode = keyCode
        script.description = draft.description
        script.script = body
        // never from the input: an automation of the assistant is always saved disabled
        script.automationStatus = AutomationStatus.INSTALLED_DISABLED
        Trigger trigger = TRIGGERS.get(draft.triggerName)
        script.triggerType = trigger.type
        script.entityEventType = trigger.entityEvent
        script.systemEventType = trigger.systemEvent
        // as the Automations screen's Save does for every trigger: the form sets the automation's entity to the trigger's
        // entity, and AutomationApiService.toCayenneModel saves it as entityClass, On demand included (updateTrigger
        // doesn't set it, as toCayenneModel has). ScriptApiService.toRestModel reads it back as the On demand entity
        script.entityClass = draft.entity
        if (trigger.type == TriggerType.CRON) {
            script.cronSchedule = SCHEDULES.get(draft.schedule).databaseValue
        }
        return script
    }

    private static ValidationException invalid(String message) {
        ValidationResult result = new ValidationResult()
        result.addFailure(new SimpleValidationFailure(null, message))
        return new ValidationException(result)
    }

    /**
     * The automation as the assistant asked for it, checked: only the inputs of the tool, a valid name, a trigger of
     * the Automations screen and approved blocks.
     */
    static final class Draft {
        String name
        String description
        String triggerName
        String entity
        String schedule
        List<AutomationBlocks.Block> blocks
    }

    /**
     * @throws AssistantToolException what is wrong with the input, for the model; it never quotes the input
     */
    static Draft draft(Map<String, Object> input) throws AssistantToolException {
        Collection<String> unknown = input.keySet().findAll { String it -> !INPUTS.contains(it) }
        if (!unknown.empty) {
            throw new AssistantToolException("Give only ${INPUTS.join(', ')}. An automation is built only from approved blocks: there is no input for Groovy, imports, options or variables.".toString())
        }
        Draft draft = new Draft()
        draft.name = text(input.get(AUTOMATION_NAME))
        if (!draft.name || !(draft.name ==~ NAME_PATTERN)) {
            throw new AssistantToolException("Give a name of at most 100 letters, numbers, spaces and ( ) & , . : + - _".toString())
        }
        if (AutomationBlocks.holdsSecret(draft.name)) {
            throw new AssistantToolException(AutomationBlocks.SECRET_REFUSED)
        }
        Object description = input.get(DESCRIPTION)
        if (description != null && !(description instanceof String)) {
            throw new AssistantToolException('Give the description as text, or empty.')
        }
        draft.description = text(description)
        if (draft.description) {
            if (draft.description.length() > MAX_DESCRIPTION_CHARS || AutomationBlocks.invisible(draft.description)) {
                throw new AssistantToolException("Give a description of at most ${MAX_DESCRIPTION_CHARS} characters of plain text.".toString())
            }
            if (AutomationBlocks.holdsSecret(draft.description)) {
                throw new AssistantToolException(AutomationBlocks.SECRET_REFUSED)
            }
        }
        readTrigger(input.get(TRIGGER), draft)
        draft.blocks = AutomationBlocks.read(input.get(BLOCKS))
        for (AutomationBlocks.Block block : draft.blocks) {
            if (block.type == AutomationBlocks.QUERY) {
                String entity = entity(block.get(AutomationBlocks.ENTITY))
                if (entity == null) {
                    throw new AssistantToolException("A query block's entity must be one of ${ENTITIES.join(', ')}.".toString())
                }
            }
        }
        // the entity as onCourse names it, e.g. enrolment is Enrolment
        draft.blocks = draft.blocks.collect { AutomationBlocks.Block it ->
            if (it.type != AutomationBlocks.QUERY) {
                return it
            }
            Map<String, String> fields = new LinkedHashMap<>(it.fields)
            fields.put(AutomationBlocks.ENTITY, entity(it.get(AutomationBlocks.ENTITY)))
            return new AutomationBlocks.Block(it.type, fields)
        }
        return draft
    }

    private static void readTrigger(Object value, Draft draft) throws AssistantToolException {
        if (!(value instanceof Map)) {
            throw new AssistantToolException("Give the trigger: its type, one of ${TRIGGERS.keySet().join(', ')}, its entity and its schedule.".toString())
        }
        Map<String, Object> trigger = value as Map<String, Object>
        if (trigger.keySet().any { String it -> !(it in [TRIGGER_TYPE, TRIGGER_ENTITY, TRIGGER_SCHEDULE]) }) {
            throw new AssistantToolException('Give the trigger with only its type, entity and schedule.')
        }
        String type = text(trigger.get(TRIGGER_TYPE))
        String name = type ? TRIGGERS.keySet().find { String it -> it.equalsIgnoreCase(type) } : null
        if (name == null) {
            throw new AssistantToolException("The trigger's type must be one of ${TRIGGERS.keySet().join(', ')}.".toString())
        }
        Trigger spec = TRIGGERS.get(name)
        draft.triggerName = name
        String entityName = text(trigger.get(TRIGGER_ENTITY))
        if (entityName) {
            if (!spec.entityAllowed) {
                throw new AssistantToolException("The ${name} trigger has no entity: leave it empty.".toString())
            }
            draft.entity = entity(entityName)
            if (draft.entity == null) {
                throw new AssistantToolException("The trigger's entity must be one of ${ENTITIES.join(', ')}.".toString())
            }
        } else if (spec.entityRequired) {
            throw new AssistantToolException("The ${name} trigger needs the entity whose records trigger it, one of ${ENTITIES.join(', ')}.".toString())
        }
        String schedule = text(trigger.get(TRIGGER_SCHEDULE))
        if (spec.type == TriggerType.CRON) {
            draft.schedule = schedule ? SCHEDULES.keySet().find { String it -> it.equalsIgnoreCase(schedule) } : null
            if (draft.schedule == null) {
                throw new AssistantToolException("The Schedule trigger needs a schedule, one of ${SCHEDULES.keySet().join(', ')}.".toString())
            }
        } else if (schedule) {
            throw new AssistantToolException("Only the Schedule trigger has a schedule: leave it empty.")
        }
    }

    /**
     * What the blocks name that onCourse doesn't have: an AQL search that doesn't compile, an email template or a PDF
     * report that doesn't exist.
     *
     * @return why the automation can't be saved, or null
     */
    private String recordsProblem(Draft draft, ObjectContext context) {
        String attachment = reportToTemplateProblem(draft.blocks)
        if (attachment) {
            return attachment
        }
        for (int index = 0; index < draft.blocks.size(); index++) {
            AutomationBlocks.Block block = draft.blocks[index]
            switch (block.type) {
                case AutomationBlocks.QUERY:
                    String entity = block.get(AutomationBlocks.ENTITY)
                    Class<?> entityClass = context.entityResolver.getObjEntity(entity).javaClass
                    CompilationResult compiled = aqlService.compile(block.get(AutomationBlocks.AQL), entityClass, context)
                    List<CompilationError> errors = new ArrayList<CompilationError>(compiled.lexerErrors ?: Collections.<CompilationError>emptyList())
                    errors.addAll(compiled.errors ?: Collections.<CompilationError>emptyList())
                    if (!errors.empty || !compiled.cayenneExpression.present) {
                        return "The AQL search of the ${entity} query isn't valid: ${errors.collect { CompilationError it -> it.message }.join('; ')}".toString()
                    }
                    break
                case AutomationBlocks.MESSAGE:
                    String template = block.get(AutomationBlocks.TEMPLATE)
                    if (template) {
                        EmailTemplate emailTemplate = ObjectSelect.query(EmailTemplate).where(EmailTemplate.KEY_CODE.eq(template)).selectFirst(context)
                        if (emailTemplate == null) {
                            return 'There is no email template with that key code. Find its key code on the Message templates screen, or ask the user.'
                        }
                        if (emailTemplate.type != MessageType.EMAIL) {
                            // the card, the sender rule and the records' contacts are those of an email (SST-264, F20)
                            return NOT_EMAIL_TEMPLATE
                        }
                        String problem = recordsMismatch('email template', 'message', emailTemplate.entity, recordsEntity(draft, index)) ?:
                                recordsAccessProblem('email template', emailTemplate.entity, context)
                        if (problem) {
                            return problem
                        }
                    }
                    break
                case AutomationBlocks.REPORT:
                    Report report = ObjectSelect.query(Report).where(Report.KEY_CODE.eq(block.get(AutomationBlocks.KEYCODE))).selectFirst(context)
                    if (report == null) {
                        return 'There is no PDF report with that key code. Find its key code on the PDF reports screen, or ask the user.'
                    }
                    String problem = recordsMismatch('PDF report', 'report block', report.entity, recordsEntity(draft, index)) ?:
                            recordsAccessProblem('PDF report', report.entity, context)
                    if (problem) {
                        return problem
                    }
                    break
            }
        }
        return addressProblem(draft, context)
    }

    /**
     * The records a block gets when the automation runs: those of the last query block before it, or else the
     * triggering records, of the trigger's entity or the record of its onCourse event. Null when there are none, on a
     * schedule or On demand without an entity.
     *
     * @return the entity of the records the block at the index gets, or null
     */
    static String recordsEntity(Draft draft, int index) {
        for (int i = index - 1; i >= 0; i--) {
            if (draft.blocks[i].type == AutomationBlocks.QUERY) {
                return draft.blocks[i].get(AutomationBlocks.ENTITY)
            }
        }
        return triggeringEntity(draft)
    }

    /**
     * @return the entity of the triggering records: the trigger's entity, or the record of its onCourse event, or null
     */
    static String triggeringEntity(Draft draft) {
        Trigger trigger = TRIGGERS.get(draft.triggerName)
        if (trigger.type == TriggerType.ONCOURSE_EVENT) {
            return trigger.eventEntity
        }
        return trigger.type == TriggerType.ENTITY_EVENT || trigger.type == TriggerType.ON_DEMAND ? draft.entity : null
    }

    /**
     * The records an email template or a PDF report is for are read when the automation runs, whatever records the
     * block gets: as for a query, they must be data the assistant works with and the user's role must allow viewing
     * them (SST-264, F16). Checked at the proposal and again at Confirm.
     *
     * @return why the template or the report can't be used, or null
     */
    private String recordsAccessProblem(String what, String entity, ObjectContext context) {
        String name = entity?.trim()
        ObjEntity objEntity = name ==~ /[A-Za-z]+/ ? context.entityResolver.getObjEntity(name) : null
        if (objEntity == null) {
            return "That ${what} is for records the onCourse Assistant can't work with. Choose another, or ask the user.".toString()
        }
        ToolDataAccess access = AqlDataAccess.of(objEntity, null, context.entityResolver)
        if (access.denied) {
            return "That ${what} is for ${objEntity.name} records, which hold ${access.denied}: the onCourse Assistant never works with them, for any user, admins included.".toString()
        }
        if (access.unsupported) {
            return "That ${what} is for ${objEntity.name} records, which the onCourse Assistant can't work with. Choose another, or ask the user.".toString()
        }
        String path = PermissionServiceFactory.ROOT_API + AssistantToolExecutor.LIST_COUNT_PATH + '?' +
                AssistantDenyList.ENTITY_PARAM + '=' + objEntity.name
        if (!permissionService.hasAccess(path, HttpMethod.GET).successful) {
            return "Refused: your role doesn't allow viewing ${objEntity.name} records, which that ${what} is for.".toString()
        }
        return null
    }

    /**
     * An email template or a PDF report is written for one entity's records, e.g. an enrolment confirmation for
     * enrolments: given other records it sends or prints the wrong data, or fails.
     *
     * @return true only if both entities are known and the template's or the report's is the records'
     */
    static boolean fitsRecords(String entity, String recordsEntity) {
        return entity?.trim() && recordsEntity?.trim() && entity.trim().equalsIgnoreCase(recordsEntity.trim())
    }

    /**
     * When there are no records a block gets, on a
     * schedule with no query before it, nothing is compared: the proposal warns of a block with no records instead
     * (SST-263, {@link #noRecordsWarnings}). A template or a report without an entity is refused whatever it gets.
     *
     * @param what 'email template' or 'PDF report'
     * @param block the block that uses it, 'message' or 'report block'
     * @return why the template or the report doesn't fit the records the block gets, or null if it does
     */
    static String recordsMismatch(String what, String block, String entity, String recordsEntity) {
        if (!entity?.trim()) {
            return "That ${what} isn't for any type of records. Choose one for ${recordsEntity ?: 'the'} records, or ask the user.".toString()
        }
        if (!recordsEntity?.trim() || fitsRecords(entity, recordsEntity)) {
            return null
        }
        return "That ${what} is for ${entity} records, but the ${block} gets ${recordsEntity} records. Choose one for ${recordsEntity} records, or ask the user.".toString()
    }

    /**
     * A template message after a report block attaches the report's PDF, of all the records, to the email sent to each
     * record's contacts, e.g. every enrolled student: an automation of the assistant never does that.
     *
     * @return why the automation can't be saved, or null
     */
    static String reportToTemplateProblem(List<AutomationBlocks.Block> blocks) {
        for (int index = 0; index < blocks.size(); index++) {
            if (blocks[index].templateMessage && attachesReport(blocks, index)) {
                return REPORT_TO_TEMPLATE
            }
        }
        return null
    }

    /**
     * Who sends an automation's email and who gets it (SST-264, decision B3). Every message is sent from the college's
     * email from address, the email.from preference, and from no other address, not even an active user's: the
     * proposal names it in every message without a from (see {@link #withCollegeFrom}). A plain email goes to the one
     * address the draft names, which must be the email address of an active onCourse user, never an outside address,
     * with or without a report block before it: an automation of the assistant never emails out of the college. A
     * template message goes to the records, and after a report it is refused altogether (see
     * {@link #reportToTemplateProblem}).
     *
     * Checked at the proposal and again at Confirm, in Confirm's own context: the user may have been deactivated, or
     * the preference changed, meanwhile. A saved automation isn't checked again when it runs.
     *
     * @return why the automation can't be saved, or null
     */
    private static String addressProblem(Draft draft, ObjectContext context) {
        List<AutomationBlocks.Block> messages = draft.blocks.findAll { AutomationBlocks.Block it -> it.type == AutomationBlocks.MESSAGE }
        if (messages.empty) {
            return null
        }
        String college = collegeFrom(context)
        if (!college) {
            return NO_COLLEGE_FROM
        }
        // the recipient first: an outside address is the refusal to name, whatever the sender
        List<String> recipients = messages.findAll { AutomationBlocks.Block it -> !it.templateMessage }
                .collect { AutomationBlocks.Block it -> it.get(AutomationBlocks.TO) }
        if (!recipients.empty) {
            List<String> users = ObjectSelect.columnQuery(SystemUser, SystemUser.EMAIL)
                    .where(SystemUser.IS_ACTIVE.isTrue())
                    .select(context)
            if (!recipients.every { String to -> users.any { String it -> sameAddress(it, to) } }) {
                return TO_OUTSIDE
            }
        }
        return messages.every { AutomationBlocks.Block it -> sameAddress(it.get(AutomationBlocks.FROM), college) } ? null : FROM_NOT_COLLEGE
    }

    /**
     * The same mailbox: only plain ASCII addresses compare, ignoring ASCII case. String.equalsIgnoreCase folds other
     * letters too, so a stored {@code vera@ev\u0131l.example} (dotless i) or a Kelvin sign would match another domain
     * (SST-264, F21; pen test P7).
     */
    private static boolean sameAddress(String one, String other) {
        String a = one?.trim()
        String b = other?.trim()
        return a && b && ASCII_ADDRESS.matcher(a).matches() && ASCII_ADDRESS.matcher(b).matches() &&
                a.toLowerCase(Locale.ROOT) == b.toLowerCase(Locale.ROOT)
    }

    private static final Pattern ASCII_ADDRESS = ~/[\x21-\x7E]+/

    /**
     * The college's email from address, as the email.from preference holds it: the sender of a template message without
     * a from (MessageService). A plain email without a from would be sent from noreply at its domain
     * (MailDeliveryService), which is why the proposal names the address itself. Read as PreferenceController reads it,
     * by name, in the given context. An address a message block can't hold (AutomationBlocks.EMAIL), e.g. one with a
     * name, counts as not set: the proposal names it in the blocks, which Confirm reads back as approved blocks.
     *
     * @return the address, or null if it isn't set or isn't one plain email address
     */
    static String collegeFrom(ObjectContext context) {
        Preference preference = ObjectSelect.query(Preference).where(Preference.NAME.eq(Preferences.EMAIL_FROM_ADDRESS)).selectFirst(context)
        String address = preference?.valueString?.trim()
        return address ==~ AutomationBlocks.EMAIL ? address : null
    }

    /**
     * @return the blocks, every message without a from sent from the college's address; as they are if it isn't set
     */
    static List<AutomationBlocks.Block> withCollegeFrom(List<AutomationBlocks.Block> blocks, String college) {
        if (!college) {
            return blocks
        }
        return blocks.collect { AutomationBlocks.Block block ->
            if (block.type != AutomationBlocks.MESSAGE || block.get(AutomationBlocks.FROM)) {
                return block
            }
            Map<String, String> fields = new LinkedHashMap<String, String>(block.fields)
            fields.put(AutomationBlocks.FROM, college)
            return new AutomationBlocks.Block(block.type, fields)
        }
    }

    /**
     * @return true if the block at the index is a message after a report block: it attaches the report's PDF
     */
    static boolean attachesReport(List<AutomationBlocks.Block> blocks, int index) {
        return blocks[index].type == AutomationBlocks.MESSAGE &&
                blocks.subList(0, index).any { AutomationBlocks.Block it -> it.type == AutomationBlocks.REPORT }
    }

    /**
     * @return a warning for every message that attaches a report's PDF, naming who gets it
     */
    private static List<String> attachmentWarnings(Draft draft) {
        List<String> warnings = []
        draft.blocks.eachWithIndex { AutomationBlocks.Block block, int index ->
            if (attachesReport(draft.blocks, index)) {
                // only a plain email: a template message after a report is refused
                warnings.add("Block ${index + 1} emails the PDF report of the records to ${block.get(AutomationBlocks.TO)} as an attachment.".toString())
            }
        }
        return warnings
    }

    /**
     * onCourse binds the records to the triggering record before the script runs for an entity or onCourse event, and
     * for an On demand automation with an entity; on a schedule, or On demand without an entity, there are none. Then a
     * template message or a report block with no query block before it has no records when it runs.
     *
     * @return a warning for every such block
     */
    private static List<String> noRecordsWarnings(Draft draft) {
        Trigger trigger = TRIGGERS.get(draft.triggerName)
        if (trigger.type == TriggerType.ENTITY_EVENT || trigger.type == TriggerType.ONCOURSE_EVENT ||
                (trigger.type == TriggerType.ON_DEMAND && draft.entity)) {
            return Collections.<String>emptyList()
        }
        String when = trigger.type == TriggerType.CRON ? 'on its schedule' : 'on demand without an entity'
        List<String> warnings = []
        boolean queried = false
        draft.blocks.eachWithIndex { AutomationBlocks.Block block, int index ->
            if (block.type == AutomationBlocks.QUERY) {
                queried = true
            } else if (!queried && (block.templateMessage || block.type == AutomationBlocks.REPORT)) {
                warnings.add("Block ${index + 1} has no query block before it, so it has no records when the automation runs ${when}: add a query block before it.".toString())
            }
        }
        return warnings
    }

    /**
     * Who a template message would go to, counted from the records as they are now (G-07): a template message after a
     * query block is sent for each record the query finds. The query is checked against the records the user may view
     * before the proposal; a query that can't be counted gets no warning here, as its block's own check refuses it.
     * A count is student data as count_records gives it: a query that reads student data is counted only while the
     * college allows the assistant student data.
     *
     * @return a warning for every template message block after a query block
     */
    private List<String> recipientsNowWarnings(Draft draft, ObjectContext context) {
        List<String> warnings = []
        AutomationBlocks.Block query = null
        draft.blocks.eachWithIndex { AutomationBlocks.Block block, int index ->
            if (block.type == AutomationBlocks.QUERY) {
                query = block
            } else if (block.templateMessage && query != null) {
                Long found = countNow(query, context)
                if (found != null) {
                    warnings.add(("Once enabled, block ${index + 1} sends the template \"${block.get(AutomationBlocks.TEMPLATE)}\" " +
                            "for each record its query finds: run now, that is ${found} ${query.get(AutomationBlocks.ENTITY)} " +
                            "record${found == 1L ? '' : 's'}.").toString())
                }
            }
        }
        return warnings
    }

    private Long countNow(AutomationBlocks.Block query, ObjectContext context) {
        try {
            ToolDataAccess access = countRecords.dataAccess([(CountRecordsTool.ENTITY): query.get(AutomationBlocks.ENTITY),
                                                             (CountRecordsTool.AQL)   : query.get(AutomationBlocks.AQL)] as Map<String, Object>)
            if (access.denied || access.unsupported ||
                    (access.studentData && !(preferenceController?.assistantStudentDataAllowed))) {
                return null
            }
            SearchCountDTO count = EntityFunctions.validateAndCount(query.get(AutomationBlocks.ENTITY), query.get(AutomationBlocks.AQL),
                    context, aqlService)
            return count.valid ? count.count : null
        } catch (RuntimeException ignored) {
            return null
        }
    }

    /**
     * For the counts of the card's warnings: without it, only queries that read no student data are counted.
     */
    @Inject(optional = true)
    void setPreferenceController(PreferenceController preferenceController) {
        this.preferenceController = preferenceController
    }

    private static Script existingByName(String name, ObjectContext context) {
        return ObjectSelect.query(Script).where(Script.NAME.eq(name)).selectFirst(context)
    }

    private static Script existingByKeyCode(String keyCode, ObjectContext context) {
        return ObjectSelect.query(Script).where(Script.KEY_CODE.eq(keyCode)).selectFirst(context)
    }

    /**
     * @return a key code for the automation, which the Automations screen requires: assistant. and the name, unique
     */
    static String keyCode(String name, ObjectContext context) {
        String slug = name.toLowerCase().replaceAll(/[^a-z0-9]+/, '-').replaceAll(/^-+|-+$/, '') ?: 'automation'
        String base = (KEY_CODE_PREFIX + slug).take(MAX_KEY_CODE_CHARS - 4)
        String keyCode = base
        for (int i = 2; existingByKeyCode(keyCode, context) != null; i++) {
            keyCode = "${base}-${i}".toString()
        }
        return keyCode
    }

    private static String triggerLabel(Draft draft) {
        Trigger trigger = TRIGGERS.get(draft.triggerName)
        if (trigger.type == TriggerType.CRON) {
            return "Schedule: ${draft.schedule}".toString()
        }
        if (trigger.type == TriggerType.ENTITY_EVENT) {
            return "${draft.triggerName} of ${draft.entity}".toString()
        }
        if (trigger.type == TriggerType.ON_DEMAND && draft.entity) {
            return "On demand, for ${draft.entity} records".toString()
        }
        return draft.triggerName
    }

    /**
     * @return what the block does, for the card
     */
    static String blockLabel(AutomationBlocks.Block block, boolean attachesReport) {
        String label = whatBlockDoes(block)
        return attachesReport ? "${label}, with the PDF report attached".toString() : label
    }

    private static String whatBlockDoes(AutomationBlocks.Block block) {
        switch (block.type) {
            case AutomationBlocks.QUERY:
                return "${block.get(AutomationBlocks.ENTITY)} records where ${block.get(AutomationBlocks.AQL)}".toString()
            case AutomationBlocks.MESSAGE:
                String from = block.get(AutomationBlocks.FROM) ? ", from ${block.get(AutomationBlocks.FROM)}".toString() : ''
                return block.templateMessage
                        ? "Email template ${block.get(AutomationBlocks.TEMPLATE)} to the records${from}".toString()
                        : "Email to ${block.get(AutomationBlocks.TO)}${from}: ${block.get(AutomationBlocks.SUBJECT)}".toString()
            case AutomationBlocks.REPORT:
                String file = block.get(AutomationBlocks.FILE_NAME) ? " as ${block.get(AutomationBlocks.FILE_NAME)}".toString() : ''
                return "PDF report ${block.get(AutomationBlocks.KEYCODE)} of the records${file}".toString()
            default:
                return block.type
        }
    }

    /**
     * @return the entity as onCourse names it, if an automation may use it, else null
     */
    static String entity(String value) {
        return value ? ENTITIES.find { String it -> it.equalsIgnoreCase(value.trim()) } : null
    }

    private static String text(Object value) {
        return value instanceof String ? StringUtils.trimToNull(value as String) : null
    }
}
