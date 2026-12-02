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

package ish.oncourse.server.lifecycle;

import com.google.inject.Provider;
import ish.common.types.EnrolmentStatus;
import ish.common.types.PaymentSource;
import ish.common.types.SystemEventType;
import ish.oncourse.common.SystemEvent;
import ish.oncourse.server.ICayenneService;
import ish.oncourse.server.cayenne.Enrolment;
import ish.oncourse.server.integration.EventService;
import org.apache.cayenne.ObjectId;
import org.apache.cayenne.commitlog.model.AttributeChange;
import org.apache.cayenne.query.SelectById;

/**
 * Posts ENROLMENT_SUCCESSFUL when an existing web enrolment becomes successful.
 * <p>
 * A web enrolment normally reaches onCourse already successful, and {@link EnrolmentLifecycleListener#postPersist}
 * posts the event. But one that was replicated while its payment was in progress arrives as IN_TRANSACTION
 * and is later updated to SUCCESS. Without this listener such enrolments got no confirmation
 * (or integration scripts) until the daily "Check critical emails sent" script.
 * <p>
 * Inserts are skipped by {@link AbstractPropertyChangeListener}, so the event is not posted twice.
 */
public class EnrolmentSuccessfulListener extends AbstractPropertyChangeListener<Enrolment, EnrolmentStatus> {

    // a provider: the Cayenne runtime, which ICayenneService wraps, is built with this commit log listener
    private final Provider<ICayenneService> cayenneService;
    private final EventService eventService;

    public EnrolmentSuccessfulListener(Provider<ICayenneService> cayenneService, EventService eventService) {
        this.cayenneService = cayenneService;
        this.eventService = eventService;
        this.entityClass = Enrolment.class;
        this.property = Enrolment.STATUS;
    }

    @Override
    protected boolean changed(AttributeChange attributeChange) {
        return EnrolmentStatus.SUCCESS.equals(attributeChange.getNewValue())
                && attributeChange.getOldValue() != null
                && !EnrolmentStatus.SUCCESS.equals(attributeChange.getOldValue());
    }

    @Override
    protected void run(ObjectId id) {
        var enrolment = SelectById.query(Enrolment.class, id).selectOne(cayenneService.get().getNewContext());
        if (enrolment != null
                && PaymentSource.SOURCE_WEB.equals(enrolment.getSource())
                && EnrolmentStatus.SUCCESS.equals(enrolment.getStatus())) {
            eventService.postEvent(SystemEvent.valueOf(SystemEventType.ENROLMENT_SUCCESSFUL, enrolment));
        }
    }
}
