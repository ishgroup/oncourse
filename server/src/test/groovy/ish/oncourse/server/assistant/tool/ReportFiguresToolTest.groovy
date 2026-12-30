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
import ish.math.Money
import ish.oncourse.server.cayenne.InvoiceLine
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import org.apache.cayenne.query.ObjectSelect
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import java.time.LocalDateTime
import java.time.ZonedDateTime

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * Figures of report_figures for reporting questions, on the records of assistantReportDataSet.xml, which lists the
 * figures each period should have. Now is 2026-12-15 10:00 in the college's time zone, so November 2026 is complete
 * and December 2026 is in progress.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantReportDataSet.xml')
class ReportFiguresToolTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long TINA_ID = 2L
    private static final Long CARL_ID = 3L
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 15, 10, 0)

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences

    @BeforeEach
    void createPermissionService() {
        users = mock(ISystemUserService)
        preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantStudentDataAllowed(true)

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
    }

    private ReportFiguresTool tool(int page = 5000) {
        return new ReportFiguresTool(injector.getInstance(ICayenneService), injector.getInstance(AqlService), preferences) {
            @Override
            protected ZonedDateTime now() {
                return NOW.atZone(zone())
            }

            @Override
            protected int pageSize() {
                return page
            }
        }
    }

    private ModelToolResult figures(String metric, String period, String compare) {
        return figures([metric: metric, period: period, compare: compare] as Map<String, Object>)
    }

    private ModelToolResult figures(Map<String, Object> input, int page = 5000) {
        AssistantToolExecutor executor = new AssistantToolExecutor(permissionService, preferences,
                injector.getInstance(ICayenneService), new AssistantToolRegistry([tool(page) as AssistantTool]))
        return executor.execute(new ModelToolCall('call-1', ReportFiguresTool.NAME, input), false)
    }

    @Test
    void enrolmentsInNovemberComparedWithLastYear() {
        loginAs(ADMIN_ID)

        Map data = data(figures('enrolments', 'november', 'same_period_last_year'))

        Map period = data.period as Map
        Assertions.assertEquals('November 2026', period.label)
        Assertions.assertEquals('2026-11-01', period.from)
        Assertions.assertEquals('2026-11-30', period.to)
        Assertions.assertEquals('complete', period.status)
        Assertions.assertEquals(false, period.incomplete)
        // created on 1 November 00:00 and 30 November 23:59 count; 31 October 23:59, cancelled and failed don't
        Assertions.assertEquals(3, period.enrolments)
        Assertions.assertTrue((period.search as String).contains('status in NEW, QUEUED, IN_TRANSACTION, SUCCESS'), period.search as String)

        Map comparison = data.comparison as Map
        Assertions.assertEquals('November 2025', comparison.label)
        // a credited enrolment doesn't count
        Assertions.assertEquals(1, comparison.enrolments)
        Map change = data.change as Map
        Assertions.assertEquals(2, change.difference)
        assertAmount('200.0', change.percent)

        Assertions.assertTrue((data.asOf as String).startsWith('2026-12-15T10:00:00'), data.asOf as String)
        Assertions.assertNotNull(data.timeZone)
        Assertions.assertTrue((data.source as String).contains('Enrolments Summary report'), data.source as String)
        Assertions.assertNotNull(data.definition)
        Assertions.assertNull(data.note)
        Assertions.assertNull(data.comparisonToDate)
    }

    /**
     * December 2026 isn't over: it is flagged, and compared with the same point of December 2025 as well as all of it.
     */
    @Test
    void incompletePeriodIsFlaggedAndComparedToDate() {
        loginAs(ADMIN_ID)

        Map data = data(figures('enrolments', 'this_month', 'same_period_last_year'))

        Map period = data.period as Map
        Assertions.assertEquals('December 2026', period.label)
        Assertions.assertEquals('in progress', period.status)
        Assertions.assertEquals(true, period.incomplete)
        Assertions.assertEquals(2, period.enrolments)
        Assertions.assertTrue((data.note as String).contains("December 2026 isn't over"), data.note as String)

        Map comparison = data.comparison as Map
        Assertions.assertEquals('December 2025', comparison.label)
        Assertions.assertEquals('complete', comparison.status)
        Assertions.assertEquals(2, comparison.enrolments)
        Assertions.assertEquals(0, (data.change as Map).difference)

        Map toDate = data.comparisonToDate as Map
        Assertions.assertEquals('2025-12-01', toDate.from)
        Assertions.assertEquals('2025-12-15T10:00', toDate.to)
        Assertions.assertEquals(1, toDate.enrolments)
        Assertions.assertEquals(1, (toDate.change as Map).difference)
        assertAmount('100.0', (toDate.change as Map).percent)
    }

    @Test
    void classesCountedAndCompared() {
        loginAs(ADMIN_ID)

        Map november = data(figures('classes', '2026-11', 'same_period_last_year'))

        Map period = november.period as Map
        Assertions.assertEquals(2, period.classes)
        Assertions.assertEquals(1, period.cancelledClasses)
        Assertions.assertEquals(1, (november.comparison as Map).classes)
        Assertions.assertEquals(1, (november.change as Map).difference)
        assertAmount('100.0', (november.change as Map).percent)

        Map previous = data(figures('classes', 'november', 'previous_period'))
        Assertions.assertEquals('October 2026', (previous.comparison as Map).label)
        // the class at 31 October 23:30 starts in October
        Assertions.assertEquals(1, (previous.comparison as Map).classes)

        // classes scheduled later in a month that isn't over count, and aren't compared to date
        Map december = data(figures('classes', 'this_month', 'same_period_last_year'))
        Assertions.assertEquals(2, (december.period as Map).classes)
        Assertions.assertEquals(true, (december.period as Map).incomplete)
        Assertions.assertNull(december.comparisonToDate)
    }

    @Test
    void capacityOfTheClassesOfThePeriod() {
        loginAs(ADMIN_ID)

        Map data = data(figures('capacity', 'november', 'same_period_last_year'))

        Map period = data.period as Map
        Assertions.assertEquals(2, period.classes)
        Assertions.assertEquals(30, period.places)
        Assertions.assertEquals(4, period.enrolments)
        assertAmount('13.3', period.filledPercent)
        Map comparison = data.comparison as Map
        Assertions.assertEquals(10, comparison.places)
        Assertions.assertEquals(3, comparison.enrolments)
        assertAmount('30.0', comparison.filledPercent)
        assertAmount('-16.7', (data.change as Map).percentagePoints)
        Assertions.assertTrue((period.enrolmentsSearch as String).startsWith('courseClass.isCancelled is false'), period.enrolmentsSearch as String)
    }

    /**
     * Revenue is the invoices created in the period, including and excluding GST: a credit note is subtracted, a quote
     * and an invoice created on 31 October with an invoice date of 1 November are left out, an invoice created on
     * 30 November with an invoice date of 1 December counts.
     */
    @Test
    void revenueIsTheTotalOfTheInvoicesCreatedInThePeriod() {
        loginAs(ADMIN_ID)

        Map data = data(figures('revenue', 'november', 'same_period_last_year'))

        Map period = data.period as Map
        assertAmount('451.00', period.revenueIncGst)
        assertAmount('410.00', period.revenueExGst)
        assertAmount('41.00', period.gst)
        Assertions.assertEquals(3, period.invoices)
        Map comparison = data.comparison as Map
        assertAmount('550.00', comparison.revenueIncGst)
        assertAmount('500.00', comparison.revenueExGst)
        Assertions.assertEquals(1, comparison.invoices)
        assertAmount('-99.00', (data.change as Map).difference)
        assertAmount('-18.0', (data.change as Map).percent)
        Assertions.assertTrue((data.source as String).contains('Income of the Enrolments Summary report'), data.source as String)
    }

    /**
     * Revenue reads the invoice lines of all its ranges in one pass, a page at a time: with pages of two lines, the
     * four lines of November 2026 and November 2025 take three queries, and the totals are the same.
     */
    @Test
    void revenueReadsTheLinesInPages() {
        loginAs(ADMIN_ID)

        for (int page : [1, 2, 3, 4, 5000]) {
            Map data = data(figures([metric: 'revenue', period: 'november', compare: 'same_period_last_year'] as Map<String, Object>, page))
            assertAmount('451.00', (data.period as Map).revenueIncGst)
            assertAmount('410.00', (data.period as Map).revenueExGst)
            assertAmount('550.00', (data.comparison as Map).revenueIncGst)
            assertAmount('500.00', (data.comparison as Map).revenueExGst)
        }

        // December 2026 so far, against December 2025 and its first 15 days: 30.00 + 3.00 against nothing
        Map december = data(figures([metric: 'revenue', period: 'this_month', compare: 'same_period_last_year'] as Map<String, Object>, 1))
        assertAmount('33.00', (december.period as Map).revenueIncGst)
        assertAmount('0', (december.comparison as Map).revenueIncGst)
        assertAmount('0', (december.comparisonToDate as Map).revenueIncGst)
        Assertions.assertNull((december.change as Map).percent)
    }

    /**
     * The totals revenue adds up from the columns of the lines are those of the lines' own getters, rounding included,
     * e.g. 0.05 x 0.5 ex GST.
     */
    @Test
    void lineTotalsAreThoseOfTheLines() {
        loginAs(ADMIN_ID)

        Money incGst = Money.ZERO
        Money exGst = Money.ZERO
        for (InvoiceLine line : ObjectSelect.query(InvoiceLine).select(cayenneContext)) {
            Money[] totals = ReportFiguresTool.lineTotals(line.priceEachExTax, line.discountEachExTax, line.taxEachPrecised, line.quantity)
            assertAmount(line.finalPriceToPayIncTax.toBigDecimal().toPlainString(), totals[0].toBigDecimal())
            assertAmount(line.finalPriceToPayExTax.toBigDecimal().toPlainString(), totals[1].toBigDecimal())
            if (line.invoice.id == 28L) {
                incGst = incGst.add(line.finalPriceToPayIncTax)
                exGst = exGst.add(line.finalPriceToPayExTax)
            }
        }

        Map march = data(figures([metric: 'revenue', period: '2024-03', compare: 'none'] as Map<String, Object>, 2))
        assertAmount(incGst.toBigDecimal().toPlainString(), (march.period as Map).revenueIncGst)
        assertAmount(exGst.toBigDecimal().toPlainString(), (march.period as Map).revenueExGst)
        Assertions.assertEquals(1, (march.period as Map).invoices)
    }

    @Test
    void noComparison() {
        loginAs(ADMIN_ID)

        Map data = data(figures('revenue', '2026-11-01..2026-11-30', 'none'))

        assertAmount('451.00', (data.period as Map).revenueIncGst)
        Assertions.assertNull(data.comparison)
        Assertions.assertNull(data.change)
    }

    /**
     * A call without compare, or with a blank one, compares with nothing.
     */
    @Test
    void missingCompareIsNone() {
        loginAs(ADMIN_ID)

        for (Map<String, Object> input : [[metric: 'enrolments', period: 'november'],
                                          [metric: 'enrolments', period: 'november', compare: ' ']] as List<Map<String, Object>>) {
            Map data = data(figures(input))
            Assertions.assertEquals(3, (data.period as Map).enrolments)
            Assertions.assertNull(data.comparison)
            Assertions.assertNull(data.change)
        }
    }

    /**
     * Capacity counts enrolments: Carl's role can view classes but not enrolments, so he gets class figures, and
     * capacity is refused naming the role that can view enrolments.
     */
    @Test
    void capacityNeedsThePermissionToViewEnrolmentsToo() {
        loginAs(CARL_ID)

        ModelToolResult refused = figures('capacity', 'november', 'none')

        Assertions.assertTrue(refused.error)
        Assertions.assertTrue(refused.content.contains("doesn't allow viewing Enrolment records"), refused.content)
        Assertions.assertTrue(refused.content.contains('Roles that allow it: Enrolment officer.'), refused.content)
        Assertions.assertFalse(refused.content.contains('filledPercent'), refused.content)

        ModelToolResult enrolments = figures('enrolments', 'november', 'none')
        Assertions.assertTrue(enrolments.error)

        ModelToolResult classes = figures('classes', 'november', 'none')
        Assertions.assertFalse(classes.error, classes.content)
        Assertions.assertEquals(2, (data(classes).period as Map).classes)
    }

    /**
     * Tina's role can view enrolments but not invoices: she gets enrolment figures, and revenue is refused naming the
     * role that can view invoices.
     */
    @Test
    void revenueIsRefusedWithoutThePermissionToViewInvoices() {
        loginAs(TINA_ID)

        ModelToolResult refused = figures('revenue', 'november', 'none')

        Assertions.assertTrue(refused.error)
        Assertions.assertTrue(refused.content.contains("the user's role doesn't allow this"), refused.content)
        Assertions.assertTrue(refused.content.contains('Roles that allow it: Accounts.'), refused.content)
        Assertions.assertFalse(refused.content.contains('451'), refused.content)

        ModelToolResult enrolments = figures('enrolments', 'november', 'none')
        Assertions.assertFalse(enrolments.error, enrolments.content)
        Assertions.assertEquals(3, (data(enrolments).period as Map).enrolments)
    }

    /**
     * Counting enrolments and invoices reads student data, the same as count_records: refused when the college doesn't
     * allow it. Classes aren't student data.
     */
    @Test
    void studentDataNotAllowedRefusesEnrolmentsAndRevenue() {
        loginAs(ADMIN_ID)
        preferences.setAssistantStudentDataAllowed(false)

        for (String metric : ['enrolments', 'revenue', 'capacity']) {
            ModelToolResult refused = figures(metric, 'november', 'none')
            Assertions.assertTrue(refused.error, metric)
            Assertions.assertTrue(refused.content.startsWith(AssistantToolExecutor.STUDENT_DATA_REFUSED), refused.content)
        }
        ModelToolResult classes = figures('classes', 'november', 'none')
        Assertions.assertFalse(classes.error, classes.content)
        Assertions.assertEquals(2, (data(classes).period as Map).classes)
    }

    @Test
    void invalidInputIsExplainedWithoutQuotingIt() {
        loginAs(ADMIN_ID)

        ModelToolResult period = figures('enrolments', 'next blue moon', 'none')
        Assertions.assertTrue(period.error)
        Assertions.assertTrue(period.content.startsWith('Unknown period.'), period.content)
        Assertions.assertFalse(period.content.contains('blue moon'), period.content)

        ModelToolResult metric = figures('profit', 'november', 'none')
        Assertions.assertTrue(metric.error)
        Assertions.assertTrue(metric.content.contains('enrolments, classes, capacity, revenue'), metric.content)

        ModelToolResult compare = figures('enrolments', 'november', 'last decade')
        Assertions.assertTrue(compare.error)
        Assertions.assertFalse(compare.content.contains('decade'), compare.content)

        ModelToolResult tooLong = figures('revenue', '2000-01-01..2026-11-30', 'none')
        Assertions.assertTrue(tooLong.error)
        Assertions.assertTrue(tooLong.content.contains('too long'), tooLong.content)
    }

    @Test
    void readsTheEntitiesOfTheMetric() {
        ReportFiguresTool tool = tool()

        Assertions.assertEquals([entity: 'Invoice'], tool.apiQuery([metric: 'revenue'] as Map<String, Object>))
        Assertions.assertEquals([entity: 'Enrolment'], tool.apiQuery([metric: ' Enrolments '] as Map<String, Object>))
        Assertions.assertEquals([entity: 'CourseClass'], tool.apiQuery([metric: 'capacity'] as Map<String, Object>))
        Assertions.assertEquals(['Invoice', 'InvoiceLine'], tool.dataAccess([metric: 'revenue'] as Map<String, Object>).studentDataEntities.toList())
        Assertions.assertEquals(['Enrolment'], tool.dataAccess([metric: 'capacity'] as Map<String, Object>).studentDataEntities.toList())
        Assertions.assertFalse(tool.dataAccess([metric: 'classes'] as Map<String, Object>).studentData)
        Assertions.assertEquals(['metric', 'period', 'compare'], AssistantToolRegistry.definition(tool).required)
        Assertions.assertEquals(['CourseClass', 'Enrolment'], tool.viewedEntities([metric: 'capacity'] as Map<String, Object>))
        Assertions.assertEquals(['Invoice', 'InvoiceLine'], tool.viewedEntities([metric: 'revenue'] as Map<String, Object>))
        Assertions.assertEquals([], tool.viewedEntities([metric: 'profit'] as Map<String, Object>))
    }

    private static void assertAmount(String expected, Object actual) {
        Assertions.assertNotNull(actual)
        Assertions.assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(String.valueOf(actual))),
                "expected ${expected} but was ${actual}".toString())
    }

    private void loginAs(Long id) {
        SystemUser user = getRecordWithId(cayenneContext, SystemUser, id)
        when(users.getCurrentUser()).thenReturn(user)
    }

    private static Map data(ModelToolResult result) {
        Assertions.assertFalse(result.error, result.content)
        return new JsonSlurper().parseText(between(result.content)) as Map
    }

    private static String between(String content) {
        int start = content.indexOf(AssistantToolExecutor.DATA_START) + AssistantToolExecutor.DATA_START.length()
        return content.substring(start, content.lastIndexOf(AssistantToolExecutor.DATA_END)).trim()
    }
}
