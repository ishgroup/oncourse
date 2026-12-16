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
import groovy.transform.CompileStatic
import ish.common.types.EnrolmentStatus
import ish.math.Money
import ish.oncourse.aql.AqlService
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.api.function.EntityFunctions
import ish.oncourse.server.api.v1.model.SearchCountDTO
import ish.oncourse.server.cayenne.CourseClass
import ish.oncourse.server.cayenne.Invoice
import ish.oncourse.server.cayenne.InvoiceLine
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.exp.Expression
import org.apache.cayenne.exp.Property
import org.apache.cayenne.query.ColumnSelect
import org.apache.cayenne.query.ObjectSelect
import org.apache.commons.lang3.StringUtils
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

import javax.ws.rs.HttpMethod
import java.math.RoundingMode
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Figures of a period for reporting questions, e.g. "How many enrolments did we take in November vs last year?":
 * enrolments, classes, the places filled in classes, and invoiced revenue, with a comparison period, the source of the
 * figures, the time they are as of, and whether the period is over. The AI model only phrases them.
 * <p>
 * The figures follow the existing onCourse figures:
 * <ul>
 *     <li>enrolments: enrolments created in the period with a status of {@link EnrolmentStatus#STATUSES_LEGIT}, as the
 *     Enrolments figure of the Enrolments Summary report (the "Print enrolment summary report" script) and the
 *     enrolments of the dashboard;</li>
 *     <li>revenue: the totals of the invoices created in the period, including GST, credit notes subtracted and quotes
 *     left out, as the Income figure of the Enrolments Summary report. The total excluding GST is given too. The
 *     revenue of the dashboard is close but not the same: it adds up invoice lines by the date of the line;</li>
 *     <li>classes: classes that start in the period, not cancelled, and those cancelled. No existing report counts
 *     classes by period this way;</li>
 *     <li>capacity: in the classes that start in the period and aren't cancelled, enrolments of the same statuses out
 *     of their maximum places. The Course capacity of the Enrolments Summary report differs: it takes the classes with
 *     enrolments created in the period, and counts cancelled enrolments.</li>
 * </ul>
 * Counts are AQL searches built on the server, counted like GET /list/count ({@link EntityFunctions#validateAndCount}),
 * so the user can run the same search in onCourse. The model writes no AQL. A figure needs the permission to view the
 * records of every entity it reads ({@link #READS}): revenue needs the permission to view invoices, as the revenue of
 * the dashboard does, and capacity the permissions to view classes and enrolments.
 * Times are in the college's time zone: a period is incomplete when it ends after now.
 */
@CompileStatic
class ReportFiguresTool implements AssistantViewingTool {

    private static final Logger logger = LogManager.logger

    static final String NAME = 'report_figures'
    static final String METRIC = 'metric'
    static final String PERIOD = 'period'
    static final String COMPARE = 'compare'

    static final String ENROLMENTS = 'enrolments'
    static final String CLASSES = 'classes'
    static final String CAPACITY = 'capacity'
    static final String REVENUE = 'revenue'

    /**
     * The entity of the API operation of each metric, by metric. The executor also checks the view permission of
     * every entity in {@link #READS}
     */
    static final Map<String, String> ENTITIES = [
            (ENROLMENTS): 'Enrolment',
            (CLASSES)   : 'CourseClass',
            (CAPACITY)  : 'CourseClass',
            (REVENUE)   : 'Invoice',
    ].asImmutable()

    /**
     * The entities each metric reads, by metric: the user's role must allow viewing all of them
     */
    static final Map<String, List<String>> READS = [
            (ENROLMENTS): ['Enrolment'],
            (CLASSES)   : ['CourseClass'],
            (CAPACITY)  : ['CourseClass', 'Enrolment'],
            (REVENUE)   : ['Invoice', 'InvoiceLine'],
    ].asImmutable()

    static final List<String> METRICS = [ENROLMENTS, CLASSES, CAPACITY, REVENUE].asImmutable()

    // the statuses of enrolments that count, the same as the dashboard and the Enrolments Summary report
    static final String COUNTED_STATUSES = "status in ${EnrolmentStatus.STATUSES_LEGIT*.name().join(', ')}".toString()

    private static final DateTimeFormatter AQL_TIME = DateTimeFormatter.ofPattern('uuuu-MM-dd HH:mm')
    private static final DateTimeFormatter TO_DATE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm")
    private static final int PAGE = 5000

    private final ICayenneService cayenneService
    private final AqlService aqlService
    private final PreferenceController preferenceController

    @Inject
    ReportFiguresTool(ICayenneService cayenneService, AqlService aqlService, PreferenceController preferenceController) {
        this.cayenneService = cayenneService
        this.aqlService = aqlService
        this.preferenceController = preferenceController
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        return '''\
Figures of a period for reporting questions, as the current user. Read-only. Use it for questions such as "How many \
enrolments did we take in November vs last year?", "How much did we invoice last month?" or "How full are this \
month's classes?". Enrolments and revenue follow the existing onCourse Enrolments Summary report:
- enrolments: enrolments created in the period that aren't cancelled, credited or failed (statuses Active, Awaiting \
confirmation, Not processed, In transaction), as the Enrolments Summary report and the dashboard count them.
- classes: classes that start in the period and aren't cancelled; cancelledClasses counts the cancelled ones. Classes \
scheduled later in the period are included.
- capacity: in the classes that start in the period and aren't cancelled, enrolments (same statuses) out of the \
classes' maximum places, as filledPercent.
- revenue: the total of the invoices created in the period, including GST (revenueIncGst) and excluding GST \
(revenueExGst), credit notes subtracted and quotes left out, as the Income of the Enrolments Summary report. It goes by the date the invoice was created, not by payments. Amounts are in the \
college's currency. Only roles that can view invoices get revenue.
Give period as one of today, yesterday, this_week, last_week, this_month, last_month, this_quarter, last_quarter, \
this_year, last_year, this_financial_year, last_financial_year (1 July to 30 June); a month name alone, e.g. \
november, meaning the latest November that has started; a year (2026), a month (2026-11), a day (2026-11-03) or \
days (2026-11-01..2026-11-30, both included). You don't know today's date: use a named period or a month name \
unless the user gave the year. For "vs last year" use compare same_period_last_year; for "vs the \
month before" previous_period; otherwise none.
In your answer give the figures, the comparison with its change, the source and the asOf time. If the period's \
incomplete is true, say the period isn't over and the figures are only up to asOf; for enrolments and revenue, \
comparisonToDate compares with the same point of the comparison period, which is the fair comparison. Don't add \
figures up yourself across metrics or periods the tool didn't return.'''
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (METRIC) : [type: 'string', enum: METRICS, description: 'What to report: enrolments, classes, capacity or revenue'] as Map<String, Object>,
                (PERIOD) : [type: 'string', description: 'The period, e.g. last_month, november, 2026-11 or 2026-11-01..2026-11-15'] as Map<String, Object>,
                (COMPARE): [type: 'string', enum: ReportPeriod.COMPARISONS, description: 'Period to compare with: previous_period, same_period_last_year or none (also if not given)'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.READ
    }

    @Override
    String getApiPath() {
        return '/v1/list/count'
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.GET
    }

    /**
     * The figures are totals with no personal data. Counting enrolments or invoices still reads student data, which
     * {@link #dataAccess} reports.
     */
    @Override
    boolean isReturnsStudentData() {
        return false
    }

    @Override
    boolean isPilotAllowed() {
        return true
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        return invalid(metric(input), compare(input), period(input, now().toLocalDate()))
    }

    /**
     * @return what is wrong with the input, for the model, or null if it is valid
     */
    private static String invalid(String metric, String compare, ReportPeriod period) {
        if (!METRICS.contains(metric)) {
            return "Give the metric, one of ${METRICS.join(', ')}.".toString()
        }
        if (!ReportPeriod.COMPARISONS.contains(compare)) {
            return "Give compare, one of ${ReportPeriod.COMPARISONS.join(', ')}.".toString()
        }
        // the period isn't quoted: it comes from the model, which may have read it in untrusted data
        if (period == null) {
            return "Unknown period. Give one of ${ReportPeriod.NAMED.join(', ')}; a month name such as november; " +
                    'a year such as 2026; a month such as 2026-11; a day such as 2026-11-03; or days such as ' +
                    '2026-11-01..2026-11-30.'
        }
        if (!period.reasonable || (compare != ReportPeriod.NO_COMPARISON && !period.comparedWith(compare).reasonable)) {
            return "The period is too long: a figure covers at most ${ReportPeriod.MAX_YEARS} years.".toString()
        }
        return null
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [(AssistantDenyList.ENTITY_PARAM): ENTITIES.get(metric(input))]
    }

    /**
     * Every entity the metric reads: e.g. capacity counts enrolments, so it needs the permission to view them as well
     * as classes.
     */
    @Override
    List<String> viewedEntities(Map<String, Object> input) {
        return READS.get(metric(input)) ?: Collections.<String>emptyList()
    }

    /**
     * The records the metric reads: enrolments and invoices are student data, even though only totals are returned,
     * the same as counting them with count_records.
     */
    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        SortedSet<String> studentData = new TreeSet<>()
        for (String entity : READS.get(metric(input))) {
            String denied = AssistantDenyList.ENTITIES.get(entity.toLowerCase())
            if (denied) {
                return new ToolDataAccess(denied, entity, null, studentData)
            }
            if (AqlDataAccess.STUDENT_DATA.contains(entity)) {
                studentData.add(entity)
            }
        }
        return new ToolDataAccess(null, null, null, studentData)
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        String metric = metric(input)
        String compare = compare(input)
        ZonedDateTime now = now()
        LocalDateTime localNow = now.toLocalDateTime()
        // resolved again for the same now as the figures; checked again, as a run may come without invalidInput
        ReportPeriod period = period(input, localNow.toLocalDate())
        String invalid = invalid(metric, compare, period)
        if (invalid) {
            throw new AssistantToolException(invalid)
        }
        ZoneId zone = now.zone
        ObjectContext context = cayenneService.newReadonlyContext
        String status = period.status(localNow)

        // every range the answer needs, resolved first so revenue is totalled in one pass over the invoice lines
        Range currentRange = new Range(period.startTime, period.endTime)
        ReportPeriod comparison = compare == ReportPeriod.NO_COMPARISON ? null : period.comparedWith(compare)
        Range comparisonRange = comparison == null ? null : new Range(comparison.startTime, comparison.endTime)
        Range toDateRange = null
        // enrolments and revenue of a period that isn't over grow until it ends: compare them with the same point of
        // the comparison period too. Classes are scheduled in advance, their whole periods compare
        if (comparison != null && status == ReportPeriod.IN_PROGRESS && metric in [ENROLMENTS, REVENUE]) {
            Duration elapsed = Duration.between(period.startTime, localNow.truncatedTo(ChronoUnit.MINUTES))
            LocalDateTime toDate = comparison.startTime.plus(elapsed)
            toDateRange = new Range(comparison.startTime, toDate.isAfter(comparison.endTime) ? comparison.endTime : toDate)
        }
        if (metric == REVENUE) {
            invoiced([currentRange, comparisonRange, toDateRange].findAll { Range it -> it != null }, zone, context)
        }

        Map<String, Object> current = figures(metric, currentRange, zone, context)
        Map<String, Object> result = [
                metric    : metric,
                definition: definition(metric),
                source    : source(metric),
                asOf      : now.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                timeZone  : zone.id,
                period    : describe(period, localNow) + current,
        ] as Map<String, Object>

        if (status == ReportPeriod.IN_PROGRESS) {
            result.note = (metric in [ENROLMENTS, REVENUE]
                    ? "${period.label} isn't over: the figures are only up to ${result.asOf}."
                    : "${period.label} isn't over: classes later in it are counted as scheduled at ${result.asOf}, and may still change.").toString()
        } else if (status == ReportPeriod.NOT_STARTED) {
            result.note = "${period.label} hasn't started yet.".toString()
        }

        if (comparison != null) {
            Map<String, Object> compared = figures(metric, comparisonRange, zone, context)
            result.comparison = describe(comparison, localNow) + compared
            result.change = change(metric, current, compared)

            if (toDateRange != null) {
                Map<String, Object> comparedToDate = figures(metric, toDateRange, zone, context)
                Map<String, Object> samepoint = [from: comparison.start.toString(), to: toDateRange.to.format(TO_DATE_TIME)] as Map<String, Object>
                samepoint.putAll(comparedToDate)
                samepoint.change = change(metric, current, comparedToDate)
                result.comparisonToDate = samepoint
            }
        }
        return result
    }

    /**
     * @return the college's time zone, from its preferences; the server's when it isn't set or isn't valid
     */
    protected ZoneId zone() {
        String timezone = preferenceController?.oncourseServerDefaultTimezone
        if (timezone) {
            try {
                return ZoneId.of(timezone)
            } catch (Exception ignored) {
                logger.warn("onCourse Assistant can't use the college's time zone {}, the server's is used", timezone)
            }
        }
        return ZoneId.systemDefault()
    }

    /**
     * @return now in the college's time zone
     */
    protected ZonedDateTime now() {
        return ZonedDateTime.now(zone())
    }

    /**
     * @return how many invoice lines one query of revenue reads at most
     */
    protected int pageSize() {
        return PAGE
    }

    /**
     * A range of a figure, from one time to another of the college's time zone, with the invoiced totals of revenue
     */
    private static class Range {
        final LocalDateTime from
        final LocalDateTime to
        Money incGst = Money.ZERO
        Money exGst = Money.ZERO

        Range(LocalDateTime from, LocalDateTime to) {
            this.from = from
            this.to = to
        }
    }

    /**
     * The figures of a metric in a range. Revenue reads the totals {@link #invoiced} added to the range.
     */
    private Map<String, Object> figures(String metric, Range range, ZoneId zone, ObjectContext context) {
        LocalDateTime from = range.from
        LocalDateTime to = range.to
        switch (metric) {
            case ENROLMENTS:
                String search = "createdOn >= ${aqlTime(from, zone)} and createdOn < ${aqlTime(to, zone)} and ${COUNTED_STATUSES}".toString()
                return [enrolments: count('Enrolment', search, context), search: search] as Map<String, Object>
            case CLASSES:
                String search = "isCancelled is false and ${startsIn(from, to, zone, '')}".toString()
                String cancelled = "isCancelled is true and ${startsIn(from, to, zone, '')}".toString()
                return [classes         : count('CourseClass', search, context),
                        cancelledClasses: count('CourseClass', cancelled, context),
                        search          : search] as Map<String, Object>
            case CAPACITY:
                String search = "isCancelled is false and ${startsIn(from, to, zone, '')}".toString()
                String enrolled = "courseClass.isCancelled is false and ${startsIn(from, to, zone, 'courseClass.')} and ${COUNTED_STATUSES}".toString()
                long places = places(from, to, zone, context)
                long enrolments = count('Enrolment', enrolled, context)
                return [classes          : count('CourseClass', search, context),
                        places           : places,
                        enrolments       : enrolments,
                        filledPercent    : places > 0 ? percent(BigDecimal.valueOf(enrolments), BigDecimal.valueOf(places)) : null,
                        search           : search,
                        enrolmentsSearch : enrolled] as Map<String, Object>
            case REVENUE:
                String search = "createdOn >= ${aqlTime(from, zone)} and createdOn < ${aqlTime(to, zone)}".toString()
                return [revenueIncGst: range.incGst.toBigDecimal(),
                        revenueExGst : range.exGst.toBigDecimal(),
                        gst          : range.incGst.subtract(range.exGst).toBigDecimal(),
                        invoices     : count('Invoice', search, context),
                        search       : search] as Map<String, Object>
            default:
                throw new AssistantToolException('Give the metric')
        }
    }

    private static String startsIn(LocalDateTime from, LocalDateTime to, ZoneId zone, String path) {
        return "${path}startDateTime >= ${aqlTime(from, zone)} and ${path}startDateTime < ${aqlTime(to, zone)}".toString()
    }

    /**
     * Counts the records of the search, like GET /list/count. The search is built here, so an invalid one is a bug.
     */
    private long count(String entity, String search, ObjectContext context) {
        SearchCountDTO count = EntityFunctions.validateAndCount(entity, search, context, aqlService)
        if (!count.valid) {
            throw new IllegalStateException("onCourse Assistant built an invalid search of ${entity}: ${count.errors*.message}".toString())
        }
        return (count.count as Number).longValue()
    }

    /**
     * @return the maximum places of the classes that start in the period and aren't cancelled
     */
    private static long places(LocalDateTime from, LocalDateTime to, ZoneId zone, ObjectContext context) {
        List<Integer> places = ObjectSelect.columnQuery(CourseClass, CourseClass.MAXIMUM_PLACES)
                .where(CourseClass.IS_CANCELLED.isFalse())
                .and(CourseClass.START_DATE_TIME.gte(date(from, zone)))
                .and(CourseClass.START_DATE_TIME.lt(date(to, zone)))
                .select(context)
        long sum = 0L
        for (Integer it : places) {
            sum += it ?: 0
        }
        return sum
    }

    /**
     * Adds to each range the totals of the invoices created in it, as {@link Invoice#getTotalIncTax()} and
     * {@link Invoice#getTotal()} add them up: the sums of their lines. Credit notes are invoices with negative totals;
     * quotes aren't invoices. One pass reads the lines of all the ranges, a page of {@link #pageSize} lines at a time,
     * only the columns the totals need and without registering objects, so memory stays bounded whatever the period.
     * The database doesn't add them up, as it would round the lines differently from {@link Money}.
     */
    private void invoiced(List<Range> ranges, ZoneId zone, ObjectContext context) {
        Property<Date> created = InvoiceLine.INVOICE.dot(Invoice.CREATED_ON)
        Expression inRanges = null
        List<Date[]> bounds = []
        for (Range range : ranges) {
            Date from = date(range.from, zone)
            Date to = date(range.to, zone)
            bounds.add([from, to] as Date[])
            Expression inRange = created.gte(from).andExp(created.lt(to))
            inRanges = inRanges == null ? inRange : inRanges.orExp(inRange)
        }

        int page = pageSize()
        Long last = null
        while (true) {
            ColumnSelect<Object[]> query = ObjectSelect.columnQuery(InvoiceLine, InvoiceLine.ID, created,
                    InvoiceLine.PRICE_EACH_EX_TAX, InvoiceLine.DISCOUNT_EACH_EX_TAX, InvoiceLine.TAX_EACH_PRECISED,
                    InvoiceLine.QUANTITY)
                    .where(inRanges)
            if (last != null) {
                query = query.and(InvoiceLine.ID.gt(last))
            }
            List<Object[]> rows = query.orderBy(InvoiceLine.ID.asc()).limit(page).select(context)
            for (Object[] row : rows) {
                Date createdOn = row[1] as Date
                Money[] totals = lineTotals(row[2] as Money, row[3] as Money, row[4] as BigDecimal, row[5] as BigDecimal)
                for (int i = 0; i < ranges.size(); i++) {
                    // a line of the comparison period may be in its range to date too
                    if (!createdOn.before(bounds[i][0]) && createdOn.before(bounds[i][1])) {
                        ranges[i].incGst = ranges[i].incGst.add(totals[0])
                        ranges[i].exGst = ranges[i].exGst.add(totals[1])
                    }
                }
            }
            if (rows.size() < page) {
                return
            }
            last = rows[rows.size() - 1][0] as Long
        }
    }

    /**
     * The totals of an invoice line from its columns, the same as its getFinalPriceToPayIncTax() and
     * getFinalPriceToPayExTax() of {@link ish.common.payable.InvoicePayableLineWrapper}, with the same rounding. A
     * missing discount or tax, e.g. on an imported line, counts as none.
     *
     * @return the total including GST and the total excluding GST
     */
    static Money[] lineTotals(Money priceEachExTax, Money discountEachExTax, BigDecimal taxEach, BigDecimal quantity) {
        // getDiscountedPriceEachIncTax(), rounded, times the quantity
        Money incGst = priceEachExTax == null || quantity == null
                ? Money.ZERO
                : Money.of(priceEachExTax.subtract(discountEachExTax ?: Money.ZERO).add(Money.of(taxEach ?: BigDecimal.ZERO)).toBigDecimal()).multiply(quantity)
        // getPriceTotalExTax() - getDiscountTotalExTax()
        Money priceTotal = quantity == null || priceEachExTax == null ? Money.ZERO : Money.of(quantity).multiply(priceEachExTax)
        Money discountTotal = quantity == null || discountEachExTax == null ? Money.ZERO : Money.of(quantity).multiply(discountEachExTax)
        return [incGst, priceTotal.subtract(discountTotal)] as Money[]
    }

    /**
     * The difference of the main figure of the metric from the comparison, and as a percentage of it
     */
    private static Map<String, Object> change(String metric, Map<String, Object> current, Map<String, Object> compared) {
        if (metric == CAPACITY) {
            BigDecimal now = current.filledPercent as BigDecimal
            BigDecimal then = compared.filledPercent as BigDecimal
            return [percentagePoints: now == null || then == null ? null : now.subtract(then)] as Map<String, Object>
        }
        String figure = metric == REVENUE ? 'revenueIncGst' : metric
        BigDecimal now = new BigDecimal(String.valueOf(current.get(figure)))
        BigDecimal then = new BigDecimal(String.valueOf(compared.get(figure)))
        BigDecimal difference = now.subtract(then)
        return [difference: difference,
                percent   : then.signum() == 0 ? null : percent(difference, then.abs())] as Map<String, Object>
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        return part.multiply(BigDecimal.valueOf(100)).divide(whole, 1, RoundingMode.HALF_UP)
    }

    private static Map<String, Object> describe(ReportPeriod period, LocalDateTime now) {
        String status = period.status(now)
        return [label     : period.label,
                from      : period.start.toString(),
                to        : period.lastDay.toString(),
                status    : status,
                incomplete: status != ReportPeriod.COMPLETE] as Map<String, Object>
    }

    private static String definition(String metric) {
        switch (metric) {
            case ENROLMENTS:
                return 'Enrolments created in the period with the status Active, Awaiting confirmation, Not processed ' +
                        'or In transaction; cancelled, credited and failed enrolments are left out.'
            case CLASSES:
                return 'Classes that start in the period and are not cancelled, including those scheduled later in ' +
                        'the period; cancelledClasses are the cancelled classes that were to start in it. Classes ' +
                        'without sessions have no start and are not counted.'
            case CAPACITY:
                return 'In the classes that start in the period and are not cancelled: their enrolments (status Active, ' +
                        'Awaiting confirmation, Not processed or In transaction) out of their maximum places. Classes ' +
                        'without sessions have no start and are not counted.'
            default:
                return 'Invoiced revenue: the totals of the invoices created in the period, including GST ' +
                        '(revenueIncGst) and excluding GST (revenueExGst), credit notes subtracted, quotes left out. ' +
                        'By the date the invoice was created, not payments. In the college\'s currency.'
        }
    }

    private static String source(String metric) {
        switch (metric) {
            case ENROLMENTS:
                return 'onCourse enrolment records, counted with the AQL search shown, which the user can run in the ' +
                        'Enrolments list. The same rule as the Enrolments Summary report and the dashboard.'
            case CLASSES:
                return 'onCourse class records, counted with the AQL search shown, which the user can run in the ' +
                        'Classes list.'
            case CAPACITY:
                return 'onCourse class records (maximum places) and their enrolments; the classes are those of the AQL ' +
                        'search shown, which the user can run in the Classes list, and the enrolments those of ' +
                        'enrolmentsSearch, which the user can run in the Enrolments list.'
            default:
                return 'onCourse invoices, totalled from their lines; the invoices are those of the AQL search shown, ' +
                        'which the user can run in the Invoices list. The same rule as the Income of the Enrolments ' +
                        'Summary report.'
        }
    }

    /**
     * A time of the college's time zone as an AQL date and time: AQL reads it in the server's time zone
     */
    private static String aqlTime(LocalDateTime time, ZoneId zone) {
        return time.atZone(zone).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime().format(AQL_TIME)
    }

    private static Date date(LocalDateTime time, ZoneId zone) {
        return Date.from(time.atZone(zone).toInstant())
    }

    private static ReportPeriod period(Map<String, Object> input, LocalDate today) {
        Object period = input.get(PERIOD)
        return period instanceof String ? ReportPeriod.parse(period as String, today) : null
    }

    private static String metric(Map<String, Object> input) {
        Object metric = input.get(METRIC)
        return metric instanceof String ? StringUtils.trimToEmpty(metric as String).toLowerCase() : null
    }

    /**
     * @return the comparison, none if it isn't given or is blank
     */
    private static String compare(Map<String, Object> input) {
        Object compare = input.get(COMPARE)
        if (compare == null || (compare instanceof String && StringUtils.isBlank(compare as String))) {
            return ReportPeriod.NO_COMPARISON
        }
        return compare instanceof String ? StringUtils.trimToEmpty(compare as String).toLowerCase() : null
    }
}
