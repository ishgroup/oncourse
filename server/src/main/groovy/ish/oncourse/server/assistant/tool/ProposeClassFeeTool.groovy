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
import ish.common.types.AccountType
import ish.common.types.ClassCostFlowType
import ish.math.Money
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.api.dao.ClassCostDao
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.cayenne.ClassCost
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.CourseClassPaymentPlanLine
import ish.oncourse.server.cayenne.Enrolment
import ish.oncourse.server.cayenne.Script
import ish.oncourse.server.cayenne.Tax
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.util.MoneyUtil
import org.apache.cayenne.DataObject
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.Persistent
import org.apache.cayenne.access.DataContext
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SQLSelect
import org.apache.cayenne.validation.ValidationFailure
import org.apache.cayenne.validation.ValidationResult
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import javax.ws.rs.HttpMethod
import java.math.RoundingMode
import java.time.Clock

/**
 * Proposes a new fee for classes, on a review card for the user to confirm.
 * <p>
 * The fee of a class is the student fee of its budget: the class cost that is income, per enrolment and payable on
 * enrolment. onCourse works out the class's own fee ({@code CourseClass.feeExGst} and its tax adjustment) from it
 * whenever the class or the cost is saved, so the tool changes the cost's amount and tax adjustment, as the budget
 * tab of the class does through PUT /v1/list/entity/courseClass/budget/{id}. The fee is given including tax, as the
 * class shows it.
 * <p>
 * Courses have no fee of their own in onCourse: a course's fee is the fee of its classes.
 * <p>
 * Once applied, the user can undo it: the costs get their amount and tax adjustment back, and the classes their fee.
 */
@Singleton
@CompileStatic
class ProposeClassFeeTool implements AssistantUndoableTool, AssistantViewingTool, AssistantBatchedProposeTool {

    static final String NAME = 'propose_class_fee'
    static final String CLASSES = 'classes'
    static final String FEE = 'fee'

    static final String FIELD = 'Fee (inc tax)'

    /**
     * Records Confirm writes for each class: the class and the ClassCost of its fee
     */
    static final int RECORDS_PER_CLASS = 2

    /**
     * The most batches one proposal is split into (L-10), each a card of at most {@link #maxClasses} classes: within
     * the proposals a user may have waiting
     */
    static final int MAX_BATCHES = 10

    // the most classes that have the fee already the card lists one per line
    static final int MAX_UNCHANGED_LISTED = 5

    // the operation that views a class's budget, checked before the proposal; any class id matches it
    static final String VIEW_BUDGET_PATH = '/v1/list/entity/courseClass/budget/0'
    // the operation that changes a budget item, which the user must be allowed for Confirm
    static final String EDIT_BUDGET_PATH = '/v1/list/entity/courseClass/budget/'

    // the operation that views an automation: the card names the automations a change triggers only to users allowed it
    static final String VIEW_AUTOMATION_PATH = '/v1/list/entity/script/0'

    // the key of a change's target with what the card's side effects were worked out from, see sideEffectsHold
    static final String SIDE_EFFECT_INPUTS = 'sideEffectInputs'

    private static final Logger logger = LogManager.getLogger(ProposeClassFeeTool)

    // a fee changed by more than this share of the current fee gets a warning
    static final BigDecimal BIG_CHANGE = new BigDecimal('0.5')

    static final String NOT_ALLOWED = "Your role doesn't allow changing class fees: it can't edit class budgets."

    static final String NOT_UNDONE_ENROLMENTS = 'Undo gives the classes their old fee back, but enrolments made at the new ' +
            'fee before the undo keep the fee they were charged, and their invoices.'
    static final String NOT_UNDONE_WEBSITE = 'The website shows the new fee of the classes on it until the undo.'
    static final String NOT_UNDONE_AUTOMATIONS = 'Undo saves the classes and their fees again, so the automations listed ' +
            'run again, and may message the students again.'

    private final ICayenneService cayenneService
    private final IPermissionService permissionService
    private final AssistantConfig config
    private final Clock clock
    private final AssistantSideEffects sideEffects

    @Inject
    ProposeClassFeeTool(ICayenneService cayenneService, IPermissionService permissionService, AssistantConfig config) {
        this(cayenneService, permissionService, config, Clock.systemDefaultZone())
    }

    ProposeClassFeeTool(ICayenneService cayenneService, IPermissionService permissionService, AssistantConfig config, Clock clock) {
        this.cayenneService = cayenneService
        this.permissionService = permissionService
        this.config = config
        this.clock = clock
        this.sideEffects = new AssistantSideEffects(clock)
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return """\
Proposes a new fee for one or more classes, on a review card under your reply: the user reviews the fees before and \
after, what the change doesn't affect and any warnings, and confirms it themselves. Nothing changes until they do, \
and you can never confirm it. Use it when the user asks to change, raise or lower class or course fees; a course's \
fee is the fee of its classes, so list its classes, e.g. found with count_records. All the classes get the same new \
fee, at most ${maxClasses() * MAX_BATCHES} classes. More than ${maxClasses()} are split into batches of at most \
${maxClasses()}, a card each with its summary, which the user confirms one at a time, in order. After it, say in one \
sentence what the card proposes, or how many batches, mention its warnings and its side effects (what else happens \
on Confirm, e.g. an automation that messages students), never add side effects it doesn't list, and never say the \
fee has changed.""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (CLASSES): [type       : 'array',
                            description: 'Classes to change, each the course code and the class code joined by a dash, e.g. HLTAID011-3, ' +
                                    'or id: and the class id a page note gives, e.g. id:12',
                            items      : [type: 'string'] as Map<String, Object>] as Map<String, Object>,
                (FEE)    : [type: 'string', description: 'The new fee including tax, as the class shows it, e.g. "250.00"'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.PROPOSE
    }

    @Override
    String getApiPath() {
        return VIEW_BUDGET_PATH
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
    List<String> viewedEntities(Map<String, Object> input) {
        return ['CourseClass']
    }

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        Object classes = input.get(CLASSES)
        if (!(classes instanceof List) || (classes as List).empty) {
            return 'Give the classes: a list of class codes, each the course code and the class code joined by a dash.'
        }
        List list = classes as List
        // a cheap bound before any class is read: the batches of the job, within the proposals a user may have
        // waiting. The change set's own check counts the records of the classes whose fee changes, as some may
        // already have the fee
        if (list.size() > maxClasses() * MAX_BATCHES) {
            return tooManyClasses()
        }
        for (Object reference : list) {
            String invalid = AssistantLinks.invalidReference('CourseClass', AssistantLinks.reference(reference))
            if (invalid) {
                return invalid
            }
        }
        if ((list.collect { Object it -> AssistantLinks.reference(it) } as Set).size() != list.size()) {
            return 'Give each class once.'
        }
        if (fee(input) == null) {
            return 'Give the new fee as an amount including tax, with at most 2 decimals, e.g. "250.00".'
        }
        return null
    }

    /**
     * @return the most classes one card can change: each writes {@link #RECORDS_PER_CLASS} records
     */
    int maxClasses() {
        return Math.max(1, config.maxRecordsPerChangeSet.intdiv(RECORDS_PER_CLASS) as int)
    }

    String tooManyClasses() {
        return ("Give at most ${maxClasses() * MAX_BATCHES} classes: a proposal is split into at most ${MAX_BATCHES} " +
                "batches of ${maxClasses()} classes, as one card can change at most ${config.maxRecordsPerChangeSet} " +
                "records on this server, and each class changes ${RECORDS_PER_CLASS}, the class and its fee. Propose " +
                "the rest once these are confirmed.").toString()
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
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
        Money fee = fee(input)
        // a throwaway context: the changes are validated in it and never committed
        DataContext context = cayenneService.newContext
        try {
            return changeSet((input.get(CLASSES) as List).collect { Object it -> AssistantLinks.reference(it) }, fee, request,
                    context, null, null)
        } finally {
            context.rollbackChanges()
        }
    }

    /**
     * Splits the classes whose fee changes into batches of at most {@link #maxClasses} classes (L-10), one change set
     * each, worked out on its own: its records, warnings, side effects and what it doesn't affect. The classes that
     * already have the fee are noted on the first batch only.
     */
    @Override
    List<AssistantChangeSet> proposeInBatches(Map<String, Object> input, AssistantRequest request) throws AssistantToolException {
        Money fee = fee(input)
        List<String> references = (input.get(CLASSES) as List).collect { Object it -> AssistantLinks.reference(it) }
        ObjectContext readonly = cayenneService.newReadonlyContext
        List<String> changing = []
        List<String> same = []
        Set<Long> job = new LinkedHashSet<Long>()
        for (String reference : references) {
            CourseClass courseClass = AssistantLinks.find('CourseClass', reference, readonly) as CourseClass
            if (!job.add(courseClass.id)) {
                throw new AssistantToolException("${reference} is the same class as another one of the list. Give each class once.".toString())
            }
            (courseClass.feeIncGst == fee ? same : changing).add(reference)
        }
        if (changing.size() <= maxClasses()) {
            return [propose(input, request)]
        }
        List<List<String>> batches = changing.collate(maxClasses())
        List<AssistantChangeSet> changeSets = []
        int done = 0
        for (int i = 0; i < batches.size(); i++) {
            List<String> batch = batches[i]
            // a throwaway context for each batch: its changes are validated in it and never committed
            DataContext context = cayenneService.newContext
            try {
                AssistantChangeSet changeSet = changeSet(i == 0 ? batch + same : batch, fee, request, context, job,
                        "batch ${i + 1} of ${batches.size()}".toString())
                String summary = ("Batch ${i + 1} of ${batches.size()}: classes ${done + 1} to ${done + batch.size()} of the " +
                        "${changing.size()} whose fee changes to ${amount(fee)}. Confirm the batches one at a time, in order: " +
                        "each is checked again when confirmed, and undone on its own.").toString()
                changeSet.inBatch(i + 1, batches.size(), summary, changeSets.empty ? null : changeSets.last())
                changeSets.add(changeSet)
            } finally {
                context.rollbackChanges()
            }
            done += batch.size()
        }
        return changeSets
    }

    /**
     * @param job the ids of all the classes of the proposal when it is split into batches, none of which the card
     * lists as not affected; null when it isn't
     * @param batch the batch the change set is, e.g. "batch 2 of 3", for its title; null when it isn't one
     */
    private AssistantChangeSet changeSet(List<String> references, Money fee, AssistantRequest request, DataContext context,
                                         Collection<Long> job, String batch) throws AssistantToolException {
        List<CourseClass> classes = []
        for (String reference : references) {
            CourseClass courseClass = AssistantLinks.find('CourseClass', reference, context) as CourseClass
            if (classes.contains(courseClass)) {
                throw new AssistantToolException("${reference} is the same class as another one of the list. Give each class once.".toString())
            }
            classes.add(courseClass)
        }

        List<AssistantChangeSet.Change> changes = []
        List<CourseClass> changed = []
        List<String> unchanged = []
        List<String> warnings = []
        List<String> problems = []
        // the fields saving the changes writes, which decide the automations they trigger
        Set<String> classAttributes = new LinkedHashSet<>([CourseClass.MODIFIED_ON.name])
        Set<String> costAttributes = new LinkedHashSet<>([ClassCost.MODIFIED_ON.name])
        // the changes, made once the fields saving them writes are all known
        List<Map<String, Object>> pending = []
        for (CourseClass courseClass : classes) {
            ClassCost cost = studentFee(courseClass)
            String label = label(courseClass)
            Money before = courseClass.feeIncGst
            if (before == fee) {
                unchanged.add("${label}: it already has this fee".toString())
                continue
            }
            // everything the card's amounts and checks come from, as it is now, before the change: Confirm is refused
            // if any of it changes meanwhile
            Map<String, Map<String, Object>> proposed = inputs(context, courseClass, cost)

            // what Undo writes back
            BigDecimal beforeExTax = cost.perUnitAmountExTax?.toBigDecimal()
            BigDecimal beforeTaxAdjustment = cost.taxAdjustment?.toBigDecimal()
            BigDecimal rate = cost.tax?.rate
            Money exTax = Money.of(MoneyUtil.calculatePriceExFromPriceInc(fee, rate).toBigDecimal())
            Money taxAdjustment = MoneyUtil.calculateTaxAdjustment(fee, exTax, rate)
            Map<String, Object> costBefore = [(ClassCost.PER_UNIT_AMOUNT_EX_TAX.name): cost.perUnitAmountExTax,
                                              (ClassCost.TAX_ADJUSTMENT.name)        : cost.taxAdjustment] as Map<String, Object>
            Map<String, Object> classBefore = [(CourseClass.FEE_EX_GST.name)    : courseClass.feeExGst,
                                               (CourseClass.DEPOSIT.name)       : courseClass.deposit,
                                               (CourseClass.TAX_ADJUSTMENT.name): courseClass.taxAdjustment] as Map<String, Object>
            cost.perUnitAmountExTax = exTax
            cost.taxAdjustment = taxAdjustment
            // what saving the cost does to the class's own fee
            courseClass.updateClassFee()
            Money after = courseClass.feeIncGst
            costAttributes.addAll(changedFields(costBefore, cost))
            classAttributes.addAll(changedFields(classBefore, courseClass))

            problems.addAll(problemsOf(label, courseClass, cost, fee))
            warnings.addAll(warningsOf(label, courseClass, before, after))
            pending.add([courseClass: courseClass, label: label, before: amount(before), after: amount(after), proposed: proposed,
                         target: [classCostId: cost.id, perUnitAmountExTax: exTax.toBigDecimal(), taxAdjustment: taxAdjustment.toBigDecimal(),
                                  // what Confirm locks besides the class and its fee
                                  taxIds: [cost.tax?.id, courseClass.tax?.id].findAll { Long it -> it != null }.unique(),
                                  accountId: courseClass.incomeAccount?.id,
                                  beforePerUnitAmountExTax: beforeExTax, beforeTaxAdjustment: beforeTaxAdjustment] as Map<String, Object>
                        ] as Map<String, Object>)
            changed.add(courseClass)
        }
        if (pending.empty) {
            throw new AssistantToolException('All these classes already have this fee: there is nothing to change.')
        }
        // what the card's side effects are worked out from, which Confirm checks again: the automations the change
        // triggers (once every field it writes is known) and whether the website lists each class
        boolean named = permissionService.hasAccess(PermissionServiceFactory.ROOT_API + VIEW_AUTOMATION_PATH, HttpMethod.GET).successful
        List<Map<String, Object>> automations = automationInputs(context, classAttributes, costAttributes, named)
        for (Map<String, Object> change : pending) {
            CourseClass courseClass = change.courseClass as CourseClass
            Map<String, Object> target = new LinkedHashMap<String, Object>(change.target as Map<String, Object>)
            target.put(SIDE_EFFECT_INPUTS, [classAttributes: new ArrayList<String>(classAttributes),
                                            costAttributes : new ArrayList<String>(costAttributes),
                                            named          : named,
                                            automations    : automations,
                                            listed         : sideEffects.listed(courseClass)] as Map<String, Object>)
            // Confirm writes the class and the ClassCost of its fee
            changes.add(new AssistantChangeSet.Change('CourseClass', courseClass.id, change.label as String, FIELD,
                    change.before as String, change.after as String, target,
                    change.proposed as Map<String, Map<String, Object>>, null,
                    [key(courseClass), "ClassCost ${target.classCostId}".toString()]))
        }
        if (!mayEdit(changes)) {
            problems.add(0, NOT_ALLOWED)
        }

        String title = changes.size() == 1
                ? "Change the fee of ${changes[0].record} to ${amount(fee)}".toString()
                : "Change the fee of ${changes.size()} classes to ${amount(fee)}".toString()
        if (batch) {
            title += " (${batch})"
        }
        return AssistantChangeSet.withSideEffects(UUID.randomUUID().toString(), request, NAME, title, changes,
                notAffected(changed, unchanged, job), warnings, sideEffectsOf(context, changed, classAttributes, costAttributes, named),
                problems, notUndoable(changed, !automations.empty), clock.millis())
    }

    /**
     * @param before values of the record's fields before the change, by field
     * @return the fields of these whose value the change sets to another
     */
    private static List<String> changedFields(Map<String, Object> before, DataObject record) {
        return before.findAll { String field, Object value -> value != record.readProperty(field) }
                .collect { String field, Object value -> field }
    }

    /**
     * What else happens when the new fees are confirmed: the automations enabled now that saving the classes and
     * their fees triggers, the students they may message, and the website listings that show the new fee.
     *
     * @param classes the classes whose fee changes
     * @param classAttributes the fields of the classes saving them writes
     * @param costAttributes the fields of their fees saving them writes
     * @param named true if the user may view automations: only then are they named
     */
    private List<AssistantChangeSet.SideEffect> sideEffectsOf(ObjectContext context, List<CourseClass> classes,
                                                              Set<String> classAttributes, Set<String> costAttributes,
                                                              boolean named) {
        int students = AssistantSideEffects.students(context, classes)
        String when = classes.size() == 1 ? 'when the class is saved' : 'when each class is saved'
        List<AssistantChangeSet.SideEffect> effects = []
        effects.addAll(AssistantSideEffects.automationEffects(AssistantSideEffects.onUpdate(context, 'CourseClass', classAttributes),
                when, students, named))
        effects.addAll(AssistantSideEffects.automationEffects(AssistantSideEffects.onUpdate(context, 'ClassCost', costAttributes),
                classes.size() == 1 ? 'when the fee of the class is saved' : 'when the fee of each class is saved', students, named))
        AssistantChangeSet.SideEffect website = websiteEffect(classes.size(), sideEffects.onWebsite(classes).size())
        if (website != null) {
            effects.add(website)
        }
        return effects
    }

    /**
     * @param classes how many classes the fee changes of
     * @param listed how many of them the website lists now
     * @return the website listings that will show the new fee, or null when the website lists none of the classes
     */
    static AssistantChangeSet.SideEffect websiteEffect(int classes, int listed) {
        if (listed <= 0) {
            return null
        }
        String text
        if (classes == 1) {
            text = 'The website lists this class: it will show the new fee.'
        } else if (listed == classes) {
            text = "The website lists these ${listed} classes: they will show the new fee.".toString()
        } else {
            text = "The website lists ${listed} of these classes: ${listed == 1 ? 'it' : 'they'} will show the new fee.".toString()
        }
        return new AssistantChangeSet.SideEffect(text, AssistantChangeSet.SideEffectType.WEBSITE)
    }

    /**
     * @return the class's student fee, the one budget item the students are invoiced
     * @throws AssistantToolException if the class has no student fee, or more items the students are invoiced
     */
    private static ClassCost studentFee(CourseClass courseClass) throws AssistantToolException {
        List<ClassCost> invoiced = courseClass.costs.findAll { ClassCost it ->
            it.flowType == ClassCostFlowType.INCOME && Boolean.TRUE == it.invoiceToStudent
        }
        List<ClassCost> fees = invoiced.findAll { ClassCost it -> ClassCostDao.studentFee.call(it) }
        if (fees.size() != 1 || invoiced.size() != 1) {
            throw new AssistantToolException("${courseClass.uniqueCode} has ${fees.empty ? 'no student fee' : 'more than one fee item'} " +
                    "in its budget, so its fee can't be proposed. Leave it out, and tell the user to change it in the " +
                    "budget of the class.")
        }
        return fees[0]
    }

    /**
     * The checks of the budget tab and of saving the records, as the REST API does them in validate-only mode.
     *
     * @return why the change can't be saved, empty if it can
     */
    private static List<String> problemsOf(String label, CourseClass courseClass, ClassCost cost, Money fee) {
        List<String> problems = []
        if (cost.tax == null) {
            problems.add("${label}: its fee has no tax.".toString())
        }
        List<CourseClassPaymentPlanLine> plan = courseClass.paymentPlanLines
        if (!plan.empty && plan.inject(Money.ZERO) { Money sum, CourseClassPaymentPlanLine it -> sum.add(it.amount) } != fee) {
            problems.add("${label}: its payment plan doesn't add up to the new fee. Change the payment plan and the fee together in the budget of the class.".toString())
        }
        if (courseClass.incomeAccount == null || courseClass.incomeAccount.type != AccountType.INCOME) {
            problems.add("${label}: its fee has no income account.".toString())
        }
        ValidationResult result = new ValidationResult()
        cost.validateForUpdate(result)
        courseClass.validateForUpdate(result)
        for (ValidationFailure failure : result.failures) {
            problems.add("${label}: ${failure.description}".toString())
        }
        return problems
    }

    private List<String> warningsOf(String label, CourseClass courseClass, Money before, Money after) {
        List<String> warnings = []
        if (courseClass.isCancelled) {
            warnings.add("${label} is cancelled.".toString())
        } else if (courseClass.endDateTime != null && courseClass.endDateTime.time < clock.millis()) {
            warnings.add("${label} has already finished.".toString())
        }
        if (before.isGreaterThan(Money.ZERO)) {
            BigDecimal change = after.subtract(before).toBigDecimal().abs().divide(before.toBigDecimal(), 4, RoundingMode.HALF_UP)
            if (change > BIG_CHANGE) {
                warnings.add("${label}: the fee changes by more than half, from ${amount(before)} to ${amount(after)}.".toString())
            }
        }
        return warnings
    }

    /**
     * @param classes the classes whose fee changes
     * @param unchanged the classes left out as they have the fee already
     * @return what the change leaves as it is
     */
    private List<String> notAffected(List<CourseClass> classes, List<String> unchanged, Collection<Long> job) {
        List<String> notAffected = []
        ObjectContext readonly = cayenneService.newReadonlyContext
        long enrolments = ObjectSelect.query(Enrolment).where(Enrolment.COURSE_CLASS.in(classes)).selectCount(readonly)
        if (enrolments > 0) {
            notAffected.add("The ${enrolments} existing ${enrolments == 1 ? 'enrolment and its invoice keep' : 'enrolments and their invoices keep'} the fees the students were charged.".toString())
        }
        notAffected.add('Discounts and the other budget items of the classes.')
        long others = ObjectSelect.query(CourseClass)
                .where(CourseClass.COURSE.in(classes*.course.unique()))
                // the other batches of the job aren't other classes: their own cards change them
                .and(CourseClass.ID.nin(job ?: classes*.id))
                .selectCount(readonly)
        if (others > 0) {
            notAffected.add("The ${others} other ${others == 1 ? 'class' : 'classes'} of the same ${classes*.course.unique().size() == 1 ? 'course' : 'courses'}.".toString())
        }
        // a long list of classes that have the fee already, e.g. those of a 250-class proposal, as one line
        if (unchanged.size() > MAX_UNCHANGED_LISTED) {
            notAffected.add(("${unchanged.size()} classes that already have this fee, e.g. " +
                    "${unchanged.take(MAX_UNCHANGED_LISTED).collect { String it -> it.replace(': it already has this fee', '') }.join(', ')}.").toString())
        } else {
            notAffected.addAll(unchanged)
        }
        return notAffected
    }

    /**
     * @param classes the classes whose fee changes
     * @param automations true if the card lists automations the change triggers: Undo triggers them again
     * @return what undoing the change can't reverse
     */
    private List<String> notUndoable(List<CourseClass> classes, boolean automations) {
        List<String> notUndoable = [NOT_UNDONE_ENROLMENTS]
        // the classes the side effects say the website lists
        if (!sideEffects.onWebsite(classes).empty) {
            notUndoable.add(NOT_UNDONE_WEBSITE)
        }
        // Undo saves the same records again: the same automations run
        if (automations) {
            notUndoable.add(NOT_UNDONE_AUTOMATIONS)
        }
        return notUndoable
    }

    private boolean mayEdit(List<AssistantChangeSet.Change> changes) {
        return changes.every { AssistantChangeSet.Change it ->
            permissionService.hasAccess(PermissionServiceFactory.ROOT_API + EDIT_BUDGET_PATH + it.target.classCostId, HttpMethod.PUT).successful
        }
    }

    @Override
    String refusal(AssistantChangeSet changeSet) {
        if (!permissionService.hasAccess(PermissionServiceFactory.ROOT_API + VIEW_BUDGET_PATH, HttpMethod.GET).successful
                || !permissionService.hasAccess(PermissionServiceFactory.ROOT_API + '/v1/list/entity/courseClass/0', HttpMethod.GET).successful
                || !mayEdit(changeSet.changes)) {
            return NOT_ALLOWED
        }
        return null
    }

    /**
     * Undo writes the same records as Confirm, so it needs the same permissions.
     */
    @Override
    String undoRefusal(AssistantChangeSet changeSet) {
        return refusal(changeSet)
    }

    @Override
    boolean apply(AssistantChangeSet changeSet, ObjectContext context) {
        DataContext dataContext = context as DataContext
        // locks everything the change set was worked out from until the transaction ends, before any of it is read:
        // no one can change it between the check below and the commit, and a change saved before is read and refuses
        // the change set
        lock(changeSet, context)
        Map<AssistantChangeSet.Change, ClassCost> costs = [:]
        // every record is checked before any is changed
        for (AssistantChangeSet.Change change : changeSet.changes) {
            ClassCost cost = ObjectSelect.query(ClassCost).where(ClassCost.ID.eq(change.target.classCostId as Long)).selectOne(context)
            CourseClass courseClass = ObjectSelect.query(CourseClass).where(CourseClass.ID.eq(change.entityId)).selectOne(context)
            if (cost == null || courseClass == null || cost.courseClass != courseClass
                    || !sameRecords(inputs(dataContext, courseClass, cost), change.proposedRecords)
                    || !sideEffectsHold(change, courseClass, context)) {
                return false
            }
            costs.put(change, cost)
        }
        costs.each { AssistantChangeSet.Change change, ClassCost cost ->
            cost.perUnitAmountExTax = Money.of(change.target.perUnitAmountExTax as BigDecimal)
            cost.taxAdjustment = Money.of(change.target.taxAdjustment as BigDecimal)
            // the class is saved too, so that it works its fee out again from the cost, as the budget tab does
            cost.courseClass.modifiedOn = new Date()
        }
        return true
    }

    @Override
    List<Map<String, Map<String, Object>>> appliedRecords(AssistantChangeSet changeSet, ObjectContext context) {
        return changeSet.changes.collect { AssistantChangeSet.Change change ->
            ClassCost cost = ObjectSelect.query(ClassCost).where(ClassCost.ID.eq(change.target.classCostId as Long)).selectOne(context)
            CourseClass courseClass = ObjectSelect.query(CourseClass).where(CourseClass.ID.eq(change.entityId)).selectOne(context)
            inputs(context as DataContext, courseClass, cost)
        }
    }

    @Override
    boolean undo(AssistantChangeSet changeSet, ObjectContext context) {
        List<Map<String, Map<String, Object>>> applied = changeSet.appliedRecords
        if (applied == null || applied.size() != changeSet.changes.size()) {
            return false
        }
        // the locks of Confirm, in its order: no one can change the records between the check and the commit
        lock(changeSet, context)
        Map<AssistantChangeSet.Change, ClassCost> costs = [:]
        // every record is checked before any is changed
        changeSet.changes.eachWithIndex { AssistantChangeSet.Change change, int i ->
            ClassCost cost = ObjectSelect.query(ClassCost).where(ClassCost.ID.eq(change.target.classCostId as Long)).selectOne(context)
            CourseClass courseClass = ObjectSelect.query(CourseClass).where(CourseClass.ID.eq(change.entityId)).selectOne(context)
            if (cost != null && courseClass != null && cost.courseClass == courseClass
                    && sameRecords(inputs(context as DataContext, courseClass, cost), applied[i])) {
                costs.put(change, cost)
            }
        }
        if (costs.size() != changeSet.changes.size()) {
            return false
        }
        costs.each { AssistantChangeSet.Change change, ClassCost cost ->
            BigDecimal exTax = change.target.beforePerUnitAmountExTax as BigDecimal
            BigDecimal taxAdjustment = change.target.beforeTaxAdjustment as BigDecimal
            cost.perUnitAmountExTax = exTax == null ? (Money) null : Money.of(exTax)
            cost.taxAdjustment = taxAdjustment == null ? (Money) null : Money.of(taxAdjustment)
            // the class works its fee out again from the cost
            cost.courseClass.modifiedOn = new Date()
        }
        return true
    }

    /**
     * The tables whose rows Confirm locks, in the order it locks them. Every change set locks in this order, by
     * ascending id within each table, all for update, so that two Confirms never wait for each other in a circle
     */
    static final List<String> LOCK_ORDER = ['Tax', 'Account', 'CourseClass', 'ClassCost', 'CourseClassPaymentPlanLine'].asImmutable()

    /**
     * Locks every row the change set writes or was worked out from, for update: the tax rates and income accounts it
     * was proposed with, the classes, their fees and their payment plans (which also keeps lines from being added).
     * A tax rate or account a class switched to since the proposal isn't locked, but its class row then differs from the
     * proposal, so the change set is stale anyway. Locking reads read the rows as they are now, and come before any
     * other read of the transaction, so its reads see the rows as locked.
     */
    private static void lock(AssistantChangeSet changeSet, ObjectContext context) {
        Map<String, String> rows = [
                Tax                       : "id IN (${ids(changeSet.changes.collectMany { AssistantChangeSet.Change it -> it.target.taxIds as List<Long> })})",
                Account                   : "id IN (${ids(changeSet.changes.collect { AssistantChangeSet.Change it -> it.target.accountId as Long }.findAll { Long it -> it != null })})",
                CourseClass               : "id IN (${ids(changeSet.changes.collect { AssistantChangeSet.Change it -> it.entityId })})",
                ClassCost                 : "id IN (${ids(changeSet.changes.collect { AssistantChangeSet.Change it -> it.target.classCostId as Long })})",
                CourseClassPaymentPlanLine: "courseClassId IN (${ids(changeSet.changes.collect { AssistantChangeSet.Change it -> it.entityId })})",
        ].collectEntries { String table, Object where -> [(table): where.toString()] } as Map<String, String>
        for (String table : LOCK_ORDER) {
            String where = rows.get(table)
            // nothing to lock, e.g. classes without an income account
            if (where.endsWith('IN ()')) {
                continue
            }
            SQLSelect.scalarQuery("SELECT id FROM ${table} WHERE ${where} ORDER BY id FOR UPDATE".toString(), Long).select(context)
        }
    }

    /**
     * @param ids ids from the change set or the database, numbers
     * @return the ids for an IN list of SQL, in order
     */
    private static String ids(List<Long> ids) {
        return ids.collect { Long it -> it.longValue() }.unique().sort().collect { Long it -> String.valueOf(it) }.join(', ')
    }

    /**
     * Everything the card's amounts and checks come from: the class and its fee, the tax rates of both, the class's
     * income account and its payment plan, with the ids of the plan's lines so that a line added or removed counts.
     *
     * @return the records as stored, by record
     */
    static Map<String, Map<String, Object>> inputs(DataContext context, CourseClass courseClass, ClassCost cost) {
        Map<String, Map<String, Object>> records = new LinkedHashMap<>()
        records.put(key(courseClass), snapshot(context, courseClass))
        records.put(key(cost), snapshot(context, cost))
        for (Tax tax : [cost.tax, courseClass.tax]) {
            if (tax != null) {
                records.put(key(tax), snapshot(context, tax))
            }
        }
        if (courseClass.incomeAccount != null) {
            records.put(key(courseClass.incomeAccount), snapshot(context, courseClass.incomeAccount))
        }
        List<CourseClassPaymentPlanLine> plan = new ArrayList<CourseClassPaymentPlanLine>(courseClass.paymentPlanLines)
        plan.sort { CourseClassPaymentPlanLine a, CourseClassPaymentPlanLine b -> a.id <=> b.id }
        records.put("payment plan of ${key(courseClass)}".toString(), [lines: plan.collect { CourseClassPaymentPlanLine it -> it.id }] as Map<String, Object>)
        for (CourseClassPaymentPlanLine line : plan) {
            records.put(key(line), snapshot(context, line))
        }
        return records
    }

    /**
     * The automations the card lists, by the fields that decide whether and how they run and what the card says of
     * them: an unrelated change of an automation, e.g. its description or last run, doesn't change these.
     *
     * @param classAttributes the fields of the classes saving the change writes
     * @param costAttributes the fields of their fees saving the change writes
     * @param named true if the card names the automations
     */
    private static List<Map<String, Object>> automationInputs(ObjectContext context, Collection<String> classAttributes,
                                                              Collection<String> costAttributes, boolean named) {
        List<Script> scripts = []
        scripts.addAll(AssistantSideEffects.onUpdate(context, 'CourseClass', classAttributes))
        scripts.addAll(AssistantSideEffects.onUpdate(context, 'ClassCost', costAttributes))
        return scripts.collect { Script it ->
            [id           : it.id,
             status       : it.automationStatus?.name(),
             entity       : it.entityClass,
             event        : it.entityEventType?.name(),
             field        : it.entityAttribute,
             name         : named ? it.name : null,
             sendsMessages: AssistantSideEffects.sendsMessages(it)] as Map<String, Object>
        }
    }

    /**
     * Checks at Confirm that the card's side effects still hold for the change: the same automations would run, said the
     * same way, and the website still lists the class, or still doesn't. How many students are enrolled doesn't count:
     * the card says "up to". Undo never checks this, only the records the change wrote.
     *
     * @return false if the card's side effects no longer hold; true too for a change proposed without them recorded
     */
    private boolean sideEffectsHold(AssistantChangeSet.Change change, CourseClass courseClass, ObjectContext context) {
        Map<String, Object> recorded = change.target.get(SIDE_EFFECT_INPUTS) as Map<String, Object>
        if (recorded == null) {
            // e.g. proposed by a version before side effects were recorded: there is nothing to compare
            logger.debug('onCourse Assistant change of {} has no side effects recorded, not checked at Confirm', NAME)
            return true
        }
        return Boolean.valueOf(sideEffects.listed(courseClass)) == recorded.get('listed') &&
                automationInputs(context, recorded.get('classAttributes') as List<String>, recorded.get('costAttributes') as List<String>,
                        Boolean.TRUE == recorded.get('named')) == recorded.get('automations')
    }

    /**
     * Compares records as {@link #inputs} reads them, field by field: the same records, each with the same fields, and
     * every field with the same value by {@link #sameValue}.
     *
     * @return true if none of the records changed
     */
    static boolean sameRecords(Map<String, Map<String, Object>> now, Map<String, Map<String, Object>> before) {
        if (now == null || before == null || now.keySet() != before.keySet()) {
            return false
        }
        return now.every { String record, Map<String, Object> fields ->
            Map<String, Object> earlier = before.get(record)
            fields != null && earlier != null && fields.keySet() == earlier.keySet() &&
                    fields.every { String field, Object value -> sameValue(value, earlier.get(field)) }
        }
    }

    /**
     * Amounts and numbers by value, whatever their class or scale: 200.0 and 200.00, an Integer and a Long, Money and
     * BigDecimal. Dates and times by the instant: a {@link java.sql.Timestamp} and a {@link Date} of the same
     * millisecond match either way round, and so does a date and its milliseconds, as {@link #snapshot} keeps them.
     * Arrays by content. Anything else by equals, so that values of different kinds never match, e.g. a number and a
     * string.
     */
    static boolean sameValue(Object a, Object b) {
        if (a == null || b == null) {
            return a == null && b == null
        }
        // Timestamp.equals(Date) is false even for the same instant, and Date.equals(Timestamp) may be true
        if (a instanceof Date || b instanceof Date) {
            Long first = millis(a)
            Long second = millis(b)
            return first != null && second != null && first.longValue() == second.longValue()
        }
        BigDecimal first = decimal(a)
        BigDecimal second = decimal(b)
        if (first != null || second != null) {
            return first != null && second != null && first.compareTo(second) == 0
        }
        if (a.class.array && b.class.array) {
            return Objects.deepEquals(a, b)
        }
        return a.equals(b)
    }

    /**
     * @return the instant of a date or time, or a number of milliseconds as is; otherwise null
     */
    private static Long millis(Object value) {
        if (value instanceof Date) {
            return (value as Date).time
        }
        if (value instanceof Long || value instanceof Integer) {
            return (value as Number).longValue()
        }
        return null
    }

    /**
     * @return the value as a decimal if it is an amount or a number, otherwise null
     */
    private static BigDecimal decimal(Object value) {
        if (value instanceof Money) {
            return (value as Money).toBigDecimal()
        }
        if (value instanceof BigDecimal) {
            return value as BigDecimal
        }
        if (value instanceof BigInteger) {
            return new BigDecimal(value as BigInteger)
        }
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return BigDecimal.valueOf((value as Number).longValue())
        }
        if (value instanceof Double || value instanceof Float) {
            double number = (value as Number).doubleValue()
            return Double.isNaN(number) || Double.isInfinite(number) ? null : BigDecimal.valueOf(number)
        }
        return null
    }

    /**
     * @return the new fee of the input, or null if it isn't an amount of at most 2 decimals
     */
    private static Money fee(Map<String, Object> input) {
        Object value = input.get(FEE)
        String text = value instanceof String ? (value as String).trim().replaceFirst(/^\$/, '') : null
        if (!(text ==~ /\d{1,7}(\.\d{1,2})?/)) {
            return null
        }
        return Money.of(new BigDecimal(text))
    }

    private static String label(CourseClass courseClass) {
        return "${courseClass.uniqueCode} ${courseClass.course.name}".toString()
    }

    private static String amount(Money money) {
        return money.toBigDecimal().setScale(2, RoundingMode.HALF_UP).toPlainString()
    }

    private static String key(Persistent record) {
        return "${record.objectId.entityName} ${AssistantLinks.id(record)}".toString()
    }

    /**
     * @return the record's columns as stored, dates as milliseconds so that they compare whatever their class
     */
    static Map<String, Object> snapshot(DataContext context, Persistent record) {
        Map<String, Object> values = new TreeMap<>()
        context.currentSnapshot(record).each { Object column, Object value ->
            values.put(column as String, value instanceof Date ? (value as Date).time : value)
        }
        return values
    }
}
