/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.aql.model.attribute;

import ish.oncourse.aql.model.Entity;
import ish.oncourse.aql.model.EntityFactory;
import ish.oncourse.aql.model.SyntheticAttributeDescriptor;
import ish.oncourse.server.cayenne.AbstractInvoice;
import ish.oncourse.server.cayenne.CourseClass;
import ish.oncourse.server.cayenne.Enrolment;
import ish.oncourse.server.cayenne.InvoiceLine;
import ish.oncourse.server.cayenne.QuoteLine;
import org.apache.cayenne.Persistent;
import org.apache.cayenne.exp.parser.SimpleNode;

import java.util.Optional;

/**
 * Invoices and quotes of the class: those with a line linked to the class (manual lines)
 * and those with a line linked to an enrolment in the class.
 * All joins are outer, so a class reached by one of the paths isn't lost when it has nothing on the others.
 */
public class CourseClassAbstractInvoices implements SyntheticAttributeDescriptor {
    private EntityFactory factory;

    public CourseClassAbstractInvoices(EntityFactory factory) {
        this.factory = factory;
    }

    @Override
    public Class<? extends Persistent> getEntityType() {
        return CourseClass.class;
    }

    @Override
    public String getAttributeName() {
        return "abstractInvoices";
    }

    @Override
    public Optional<Entity> nextEntity() {
        return Optional.of(factory.createEntity(AbstractInvoice.class));
    }

    @Override
    public SimpleNode spawnNode() {
        return new SyntheticCompoundNodeTemplate(getAttributeName(),
                CourseClass.INVOICE_LINES.outer().dot(InvoiceLine.INVOICE).outer().getExpression(),
                CourseClass.QUOTE_LINES.outer().dot(QuoteLine.QUOTE).outer().getExpression(),
                CourseClass.ENROLMENTS.outer().dot(Enrolment.INVOICE_LINES).outer().dot(InvoiceLine.INVOICE).outer().getExpression(),
                CourseClass.ENROLMENTS.outer().dot(Enrolment.QUOTE_LINES).outer().dot(QuoteLine.QUOTE).outer().getExpression());
    }
}
