package ish.oncourse.aql.impl

import groovy.transform.CompileStatic
import ish.oncourse.aql.AqlService
import ish.oncourse.aql.CompilationResult
import ish.oncourse.server.cayenne.CourseClass
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.configuration.server.ServerRuntime
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import javax.sql.DataSource

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * "Find related classes" from invoices and quotes, compiled against the real Cayenne model
 */
@CompileStatic
class CourseClassAbstractInvoicesTest {

    private AqlService service = new AntlrAqlService()

    private static ObjectContext realModelContext() {
        def runtime = ServerRuntime.builder()
                .addConfig("cayenne/cayenne-Angel.xml")
                .dataSource(mock(DataSource))
                .build()
        def context = mock(ObjectContext)
        when(context.getEntityResolver()).thenReturn(runtime.getChannel().getEntityResolver())
        return context
    }

    @Test
    void testFindRelatedClassesOfInvoicesAndQuotes() {
        CompilationResult result = service.compile("abstractInvoices.id in (5, 7)", CourseClass, realModelContext())

        Assertions.assertTrue(result.getErrors().isEmpty(), result.getErrors().toString())
        Assertions.assertTrue(result.getCayenneExpression().isPresent())

        // every path is outer, so a class matched by one path isn't dropped by the inner join of another
        def expression = result.getCayenneExpression().get().toString()
        Assertions.assertEquals("(invoiceLines+.invoice+.id in (5, 7)) or (quoteLines+.quote+.id in (5, 7)) " +
                "or (enrolments+.invoiceLines+.invoice+.id in (5, 7)) or (enrolments+.quoteLines+.quote+.id in (5, 7))", expression)
    }

    @Test
    void testInvoiceLinesHaveNoAbstractInvoicePath() {
        // the path used by find related classes before, it never compiled
        CompilationResult result = service.compile("enrolments.abstractInvoiceLines.abstractInvoice.id in (5)", CourseClass, realModelContext())

        Assertions.assertFalse(result.getCayenneExpression().isPresent())
        Assertions.assertFalse(result.getErrors().isEmpty())
    }
}
