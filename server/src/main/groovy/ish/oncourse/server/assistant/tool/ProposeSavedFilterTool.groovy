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
import ish.common.types.KeyCode
import ish.common.types.Mask
import ish.oncourse.aql.AqlService
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.api.function.EntityFunctions
import ish.oncourse.server.api.v1.model.SearchCountDTO
import ish.oncourse.server.api.v1.model.SearchErrorDTO
import ish.oncourse.server.api.v1.model.ValidationErrorDTO
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.cayenne.SavedFind
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.access.DataContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SQLSelect
import org.apache.cayenne.query.SelectById
import org.apache.cayenne.validation.SimpleValidationFailure
import org.apache.cayenne.validation.ValidationException
import org.apache.cayenne.validation.ValidationFailure
import org.apache.cayenne.validation.ValidationResult
import org.apache.commons.lang3.StringUtils

import javax.ws.rs.HttpMethod
import javax.ws.rs.WebApplicationException
import java.time.Clock

/**
 * Proposes saving an AQL search as a filter of a list, on a review card for the user to confirm: the saved filters
 * of the list's sidebar, as its "Save filter" does through POST /v1/filter.
 * <p>
 * The search is validated and counted with the same code as /list/count, as the current user, before any card is
 * shown: an invalid search goes back to the model with the compiler errors and is never proposed. Confirm validates it
 * again before saving it, so a search that became invalid meanwhile is never saved either.
 * <p>
 * The filter is the user's own unless they ask to share it with every user, as the list's "Save filter" offers.
 * <p>
 * Once saved, the user can undo it: Undo deletes the filter, as the list's sidebar does through DELETE /v1/filter/{id},
 * while it is as it was saved. The proposal never replaces a filter (a name the list has already is refused), so there
 * is never an earlier filter to restore.
 */
@Singleton
@CompileStatic
class ProposeSavedFilterTool implements AssistantUndoableTool, AssistantViewingTool {

    static final String NAME = 'propose_saved_filter'
    static final String ENTITY = 'entity'
    static final String AQL = 'aql'
    static final String FILTER_NAME = 'name'
    static final String SHARED = 'shared'

    static final String FIELD = 'Search'

    // the operation that lists a list's saved filters, checked before the proposal
    static final String FILTER_PATH = '/v1/filter'

    // as FilterFunctions checks the name of a filter the list saves
    static final String NAME_PATTERN = /[\w_ -]+/
    static final int MAX_NAME_CHARS = 100

    static final String NOT_ALLOWED = "Your role doesn't allow saving filters of this list."
    static final String NO_RECORDS = 'The search matches no records now.'
    static final String NO_OWNER = "Your user couldn't be found, so a filter shown only to you can't be saved."
    static final String NOT_ALLOWED_TO_DELETE = "Your role doesn't allow deleting filters of this list, so the filter can't be undone."
    static final String UNDO_GONE = 'Nothing was undone: the filter was deleted since it was saved.'
    static final String UNDO_CHANGED = 'Nothing was undone: the filter was changed since it was saved. Delete it yourself ' +
            "in the list's sidebar if you no longer want it."
    static final String UNDO_OTHERS = "Nothing was undone: the filter is shown only to another user now."

    private final ICayenneService cayenneService
    private final AqlService aqlService
    private final IPermissionService permissionService
    private final CountRecordsTool countRecords
    private final AssistantConfig config
    private final Clock clock

    @Inject
    ProposeSavedFilterTool(ICayenneService cayenneService, AqlService aqlService, IPermissionService permissionService,
                           CountRecordsTool countRecords, AssistantConfig config) {
        this(cayenneService, aqlService, permissionService, countRecords, config, Clock.systemDefaultZone())
    }

    ProposeSavedFilterTool(ICayenneService cayenneService, AqlService aqlService, IPermissionService permissionService,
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
Proposes saving an AQL search as a saved filter of a list, on a review card under your reply: the user reviews the \
filter's name and search and confirms it themselves. Nothing is saved until they do, and you can never confirm it. \
Use it when the user asks to save a search as a filter, e.g. "Save this as a filter", or presses Save as filter on \
a filter card, which sends the list and the search in their message: use that search exactly as written. When you \
don't have the search, find it with ${FilterListTool.NAME} first, or ask the user. onCourse validates the search \
before the card is shown; when it is invalid there is no card, and the error gives the AQL compiler errors. Choose a \
short name of what the search finds, of letters, numbers, spaces, '-' and '_', unless the user gives one. The filter \
is shown only to the user unless they ask to share it with all users. After it, say in one sentence what the card \
proposes, and never say the filter was saved.""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (ENTITY)     : [type: 'string', description: "Entity of the list, one of ${FilterListTool.ENTITIES.join(', ')}".toString()] as Map<String, Object>,
                (AQL)        : [type: 'string', description: 'AQL search the filter saves'] as Map<String, Object>,
                (FILTER_NAME): [type: 'string', description: "Name of the filter in the list's sidebar, e.g. \"Sydney next month\"".toString()] as Map<String, Object>,
                (SHARED)     : [type: 'boolean', description: 'true only when the user asks to share the filter with all users; false shows it only to them'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.PROPOSE
    }

    @Override
    String getApiPath() {
        return FILTER_PATH
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.GET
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
        if (!text(input.get(ENTITY))) {
            return 'Give the entity of the list, e.g. CourseClass.'
        }
        if (FilterListTool.entity(input) == null) {
            // the entity isn't quoted: it comes from the model, which may have read it in untrusted data
            return "Unknown entity. Save a filter of the list of one of ${FilterListTool.ENTITIES.join(', ')}.".toString()
        }
        String aql = text(input.get(AQL))
        if (!aql) {
            return 'Give the AQL search the filter saves.'
        }
        if (aql.length() > FilterListTool.MAX_AQL_CHARS) {
            return "The AQL search is too long, at most ${FilterListTool.MAX_AQL_CHARS} characters.".toString()
        }
        String filterName = text(input.get(FILTER_NAME))
        if (!filterName) {
            return 'Give the name of the filter.'
        }
        if (filterName.length() > MAX_NAME_CHARS || !(filterName ==~ NAME_PATTERN)) {
            return "Give a name of at most ${MAX_NAME_CHARS} letters, numbers, spaces, '-' and '_'.".toString()
        }
        if (shared(input) == null) {
            return 'Give shared: true to share the filter with all users, false to show it only to the user.'
        }
        return null
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(ENTITY): FilterListTool.entity(input)]
    }

    /**
     * The list's records: a search counts them.
     */
    @Override
    List<String> viewedEntities(Map<String, Object> input) {
        return [FilterListTool.entity(input)]
    }

    /**
     * What the search reads, checked as count_records checks it: deny-listed data, data it can't check, student data.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return countRecords.dataAccess([(CountRecordsTool.ENTITY): FilterListTool.entity(input),
                                        (CountRecordsTool.AQL)   : text(input.get(AQL))] as Map<String, Object>)
    }

    /**
     * Never called: the executor asks for a proposal instead.
     */
    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        throw new UnsupportedOperationException('A propose tool only proposes')
    }

    @Override
    AssistantChangeSet propose(Map<String, Object> input, AssistantRequest request) throws AssistantToolException {
        String entity = FilterListTool.entity(input)
        String aql = text(input.get(AQL))
        String filterName = text(input.get(FILTER_NAME))
        boolean shared = shared(input)

        // never proposed when invalid: the model gets the compiler errors to correct the search
        SearchCountDTO count = validate(entity, aql, cayenneService.newReadonlyContext)
        if (!count.valid) {
            throw new AssistantToolException(invalidAql(count))
        }
        if (existing(entity, filterName, cayenneService.newReadonlyContext) != null) {
            throw new AssistantToolException("The ${list(entity)} list has a filter called \"${filterName}\" already. Choose another name.".toString())
        }

        List<String> problems = problemsOf(entity, aql, filterName, shared, request.userId)
        if (!maySave(entity)) {
            problems.add(0, NOT_ALLOWED)
        }
        List<String> warnings = []
        if (shared) {
            warnings.add(sharedWarning(entity, request.userId))
        }
        if (count.count == 0L) {
            warnings.add(NO_RECORDS)
        }
        List<String> notAffected = ['No records change: the filter saves only the search.',
                                    "The other saved filters of the ${list(entity)} list.".toString()]
        if (!shared) {
            notAffected.add('Other users: the filter is shown only to you.')
        }

        String record = "Filter \"${filterName}\" of the ${list(entity)} list".toString()
        // the new filter, which Undo deletes: no record before it, the one Confirm saves after it
        Map<String, Map<String, Object>> proposed = new LinkedHashMap<String, Map<String, Object>>()
        proposed.put(AssistantChangeSet.Change.writtenRecord('SavedFind', null, record), Collections.<String, Object>emptyMap())
        AssistantChangeSet.Change change = new AssistantChangeSet.Change('SavedFind', null, record, FIELD, null, aql,
                [entity: entity, aql: aql, name: filterName, shared: shared] as Map<String, Object>, proposed)
        String title = "Save the filter \"${filterName}\" of the ${list(entity)} list".toString()
        return new AssistantChangeSet(UUID.randomUUID().toString(), request, NAME, title, [change], notAffected, warnings,
                problems, clock.millis())
    }

    /**
     * Who else sees a shared filter, counted from the users as they are now (G-07): the other active users, of whom
     * those who may view the list see it.
     */
    private String sharedWarning(String entity, Long userId) {
        ObjectSelect<SystemUser> users = ObjectSelect.query(SystemUser).where(SystemUser.IS_ACTIVE.isTrue())
        if (userId != null) {
            users = users.and(SystemUser.ID.ne(userId))
        }
        long others = users.selectCount(cayenneService.newReadonlyContext)
        return "All users who can view ${list(entity)} will see this filter: onCourse has ${others} other active ".toString() +
                "user${others == 1L ? '' : 's'} now.".toString()
    }

    /**
     * The checks of saving the filter, on a filter built in a throwaway context and never committed.
     *
     * @return why it can't be saved, empty if it can
     */
    private List<String> problemsOf(String entity, String aql, String filterName, boolean shared, Long userId) {
        DataContext context = cayenneService.newContext
        try {
            SavedFind find = newFilter(context, entity, aql, filterName, shared, userId)
            ValidationResult result = new ValidationResult()
            find.validateForInsert(result)
            List<String> problems = result.failures.collect { ValidationFailure it -> String.valueOf(it.description) }
            if (ownerMissing(find, shared)) {
                problems.add(NO_OWNER)
            }
            return problems
        } finally {
            context.rollbackChanges()
        }
    }

    /**
     * The one check of whether the current user may save filters of the entity's list, for the filter card's Save as
     * filter, the proposal's Confirm and Confirm itself: listing the list's filters, viewing its records (the search
     * counts them) and saving a filter, as GET and POST /v1/filter and /list/count check them. The user's role must
     * also have Edit on the onCourse Assistant, as saving is a proposal of the assistant.
     */
    boolean maySave(String entity) {
        return permissionService.currentUserCan(KeyCode.ASSISTANT, Mask.EDIT) &&
                permissionService.hasAccess(filterPath(entity), HttpMethod.GET).successful &&
                permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/list/count?entity=' + URLEncoder.encode(entity, 'UTF-8'), HttpMethod.GET).successful &&
                permissionService.hasAccess(filterPath(entity), HttpMethod.POST).successful
    }

    @Override
    String refusal(AssistantChangeSet changeSet) {
        return maySave(changeSet.changes[0].target.entity as String) ? null : NOT_ALLOWED
    }

    /**
     * @return true if the filter should be shown only to its user, but has none: saved so, every user would see it
     */
    private static boolean ownerMissing(SavedFind find, boolean shared) {
        return !shared && find.systemUser == null
    }

    /**
     * Validates the search again, so a search that became invalid since the proposal, e.g. as a custom field it reads
     * was removed, is never saved: the service refuses it with the compiler errors and nothing is saved.
     *
     * @return false, saving nothing, if the list has a filter of that name now
     */
    @Override
    boolean apply(AssistantChangeSet changeSet, ObjectContext context) {
        Map<String, Object> target = changeSet.changes[0].target
        String entity = target.entity as String
        String aql = target.aql as String
        String filterName = target.name as String

        SearchCountDTO count = validate(entity, aql, context)
        if (!count.valid) {
            ValidationResult result = new ValidationResult()
            result.addFailure(new SimpleValidationFailure(null, invalidSearch(count)))
            throw new ValidationException(result)
        }
        if (existing(entity, filterName, context) != null) {
            return false
        }
        boolean shared = Boolean.TRUE == target.shared
        SavedFind find = newFilter(context, entity, aql, filterName, shared, changeSet.userId)
        // fails closed: a filter for the user only is never saved without them, which would show it to every user
        if (ownerMissing(find, shared)) {
            ValidationResult result = new ValidationResult()
            result.addFailure(new SimpleValidationFailure(null, NO_OWNER))
            throw new ValidationException(result)
        }
        return true
    }

    /**
     * The filter Confirm saved, as stored right after its commit, with its id: Undo deletes it only while it is so.
     *
     * @return the filter by the key the change was proposed with, or no records if it can't be found
     */
    @Override
    List<Map<String, Map<String, Object>>> appliedRecords(AssistantChangeSet changeSet, ObjectContext context) {
        AssistantChangeSet.Change change = changeSet.changes[0]
        SavedFind find = existing(change.target.entity as String, change.target.name as String, context)
        if (find == null || find.aqlExpressionString != change.target.aql) {
            return [Collections.<String, Map<String, Object>>emptyMap()]
        }
        Map<String, Object> stored = new TreeMap<String, Object>(ProposeClassFeeTool.snapshot(context as DataContext, find))
        stored.put(ID, AssistantLinks.id(find))
        return [[(change.proposedRecords.keySet().first()): stored] as Map<String, Map<String, Object>>]
    }

    /**
     * Deleting the filter, as the list's sidebar does through DELETE /v1/filter/{id}: the same permission as listing
     * the list's filters.
     */
    @Override
    String undoRefusal(AssistantChangeSet changeSet) {
        String entity = changeSet.changes[0].target.entity as String
        Long id = savedId(changeSet)
        String path = PermissionServiceFactory.ROOT_API + FILTER_PATH + '/' + (id ?: 0L) + '?entity=' + URLEncoder.encode(entity, 'UTF-8')
        return permissionService.hasAccess(path, HttpMethod.DELETE).successful ? null : NOT_ALLOWED_TO_DELETE
    }

    /**
     * Deletes the filter Confirm saved, if it is still as it was saved and shown to the user or to every user, as
     * DELETE /v1/filter/{id} deletes only those.
     *
     * @throws AssistantUndoRefusedException if it was deleted or changed since, or is another user's now
     */
    @Override
    boolean undo(AssistantChangeSet changeSet, ObjectContext context) {
        List<Map<String, Map<String, Object>>> applied = changeSet.appliedRecords
        Long id = savedId(changeSet)
        if (applied == null || id == null) {
            return false
        }
        // locked until the transaction ends, so no one changes it between the check and the commit
        SQLSelect.scalarQuery("SELECT id FROM SavedFind WHERE id = ${id} FOR UPDATE".toString(), Long).select(context)
        SavedFind find = ObjectSelect.query(SavedFind).where(SavedFind.ID.eq(id)).selectOne(context)
        if (find == null) {
            throw new AssistantUndoRefusedException(UNDO_GONE)
        }
        // the more specific reason first: a filter now shown to another user has changed too
        if (find.systemUser != null && find.systemUser.id != changeSet.userId) {
            throw new AssistantUndoRefusedException(UNDO_OTHERS)
        }
        Map<String, Object> stored = new TreeMap<String, Object>(ProposeClassFeeTool.snapshot(context as DataContext, find))
        stored.put(ID, AssistantLinks.id(find))
        if (!ProposeClassFeeTool.sameRecords([saved: stored] as Map<String, Map<String, Object>>,
                [saved: applied[0].values().first()] as Map<String, Map<String, Object>>)) {
            throw new AssistantUndoRefusedException(UNDO_CHANGED)
        }
        context.deleteObject(find)
        return true
    }

    /**
     * @return the id of the filter Confirm saved, or null before it is applied
     */
    private static Long savedId(AssistantChangeSet changeSet) {
        Map<String, Object> saved = changeSet.appliedRecords?.getAt(0)?.values()?.find() as Map<String, Object>
        return saved?.get(ID) as Long
    }

    // the key of the record's id in the records read after Confirm's commit
    private static final String ID = '@id'

    /**
     * @return the filter, as the list's "Save filter" makes it, not committed
     */
    private static SavedFind newFilter(ObjectContext context, String entity, String aql, String filterName, boolean shared,
                                       Long userId) {
        SavedFind find = context.newObject(SavedFind)
        find.name = filterName
        find.aqlExpressionString = aql
        find.tableName = entity
        if (!shared) {
            find.systemUser = userId == null ? (SystemUser) null : SelectById.query(SystemUser, userId).selectOne(context)
        }
        return find
    }

    /**
     * The rule of POST /v1/filter (FilterApiImpl.save): a list's filter names are unique among the filters of every
     * user, the shared ones and those shown only to their user, as it looks a name up without regard to the user.
     *
     * @return the filter of the list with the name, whoever it is shown to
     */
    private static SavedFind existing(String entity, String filterName, ObjectContext context) {
        return ObjectSelect.query(SavedFind)
                .where(SavedFind.TABLE_NAME.eq(entity))
                .and(SavedFind.NAME.eq(filterName))
                .and(SavedFind.AQL_EXPRESSION_STRING.isNotNull())
                .selectFirst(context)
    }

    private SearchCountDTO validate(String entity, String aql, ObjectContext context) throws AssistantToolException {
        try {
            return EntityFunctions.validateAndCount(entity, aql, context, aqlService)
        } catch (WebApplicationException e) {
            ValidationErrorDTO error = e.response?.entity instanceof ValidationErrorDTO ? e.response.entity as ValidationErrorDTO : null
            throw new AssistantToolException(error?.errorMessage ?: "Can't search these records")
        }
    }

    private static String invalidAql(SearchCountDTO count) {
        return FilterListTool.invalidAql(count.errors).replace(FilterListTool.NAME, NAME)
                .replace('so no card was shown', 'so nothing was proposed')
    }

    /**
     * @return why the search can't be saved, for the user
     */
    private static String invalidSearch(SearchCountDTO count) {
        List<SearchErrorDTO> known = count.errors ?: Collections.<SearchErrorDTO>emptyList()
        String errors = known.collect { SearchErrorDTO it -> it.message }.findAll { String it -> it }.join('; ')
        return "The search is no longer valid${errors ? ': ' + errors : ''}".toString()
    }

    private static String filterPath(String entity) {
        return PermissionServiceFactory.ROOT_API + FILTER_PATH + '?entity=' + URLEncoder.encode(entity, 'UTF-8')
    }

    /**
     * @return the name of the entity's list, e.g. Classes
     */
    private static String list(String entity) {
        return FilterListTool.listName(entity)
    }

    /**
     * @return the shared input as a boolean, or null if it isn't one
     */
    private static Boolean shared(Map<String, Object> input) {
        Object value = input.get(SHARED)
        if (value instanceof Boolean) {
            return value as Boolean
        }
        String text = text(value)
        return text?.equalsIgnoreCase('true') ? Boolean.TRUE : text?.equalsIgnoreCase('false') ? Boolean.FALSE : null
    }

    private static String text(Object value) {
        return value instanceof String ? StringUtils.trimToNull(value as String) : null
    }
}
