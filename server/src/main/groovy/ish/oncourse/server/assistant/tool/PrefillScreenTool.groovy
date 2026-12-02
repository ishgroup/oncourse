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
import ish.math.Money
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.Invoice
import org.apache.cayenne.Persistent

import javax.ws.rs.HttpMethod
import java.nio.charset.StandardCharsets

/**
 * Opens an onCourse screen for a new record, prefilled from a record, as a card under the reply: e.g. the refund
 * (payment out) screen for a credit note. The assistant never saves it: the user reviews the screen, completes what is
 * left, e.g. the payment type, and saves it themselves. The screens are in {@link #SCREENS}; a link is offered only
 * when the user may create the screen's record and view the record it is prefilled from.
 */
@CompileStatic
class PrefillScreenTool implements AssistantLinkTool {

    static final String NAME = 'prefill_screen'
    static final String SCREEN = 'screen'

    /**
     * A screen the tool opens, and how it is prefilled from each entity it takes.
     */
    @CompileStatic
    static class Screen {
        final String name
        // for the model: what the screen is for
        final String purpose
        // the screen's operation: creating its record
        final LinkOperation create
        // the record a link from each entity prefills: query parameter of its route, and the fields it prefills
        final Map<String, String> params
        final Map<String, List<String>> fields
        // the route without the query, e.g. /paymentOut/new
        final String path

        Screen(String name, String purpose, String path, String createPath, Map<String, String> params,
               Map<String, List<String>> fields) {
            this.name = name
            this.purpose = purpose
            this.path = path
            this.create = new LinkOperation(createPath, HttpMethod.POST)
            this.params = params
            this.fields = fields
        }
    }

    static final String REFUND = 'refund'
    static final String CHECKOUT = 'checkout'
    static final String NEW_CLASS = 'new_class'
    static final String NEW_LEAD = 'new_lead'
    static final String NEW_PRIOR_LEARNING = 'new_prior_learning'
    static final String NEW_INVOICE = 'new_invoice'

    /**
     * The screens and what they are prefilled from. See docs/assistant-supported-screens.md.
     */
    static final Map<String, Screen> SCREENS = [
            new Screen(REFUND, 'the refund (Payment out) screen for a credit note, prefilled with its contact, the credit note and the amount; the user picks the payment type',
                    '/paymentOut/new', '/v1/list/entity/paymentOut',
                    [Invoice: 'invoiceId'], [Invoice: ['payeeName', 'invoices', 'amount']]),
            new Screen(CHECKOUT, 'checkout for a contact, a class, or an invoice to pay',
                    '/checkout', '/v1/checkout/submitPayment',
                    [Contact: 'contactId', CourseClass: 'courseClassId', Invoice: 'invoiceId'],
                    [Contact: ['contact'], CourseClass: ['class'], Invoice: ['contact', 'invoice']]),
            new Screen(NEW_CLASS, 'a new class of a course, prefilled with the course and the next class code',
                    '/class/new', '/v1/list/entity/courseClass',
                    [Course: 'courseId'], [Course: ['courseId', 'code']]),
            new Screen(NEW_LEAD, 'a new lead for a contact',
                    '/lead/new', '/v1/list/entity/lead',
                    [Contact: 'contactId'], [Contact: ['contactId']]),
            new Screen(NEW_PRIOR_LEARNING, 'new prior learning (RPL) of a contact',
                    '/priorLearning/new', '/v1/list/entity/priorLearning',
                    [Contact: 'contactId'], [Contact: ['contactId']]),
            new Screen(NEW_INVOICE, 'a new invoice to a contact, prefilled with the contact and their billing address',
                    '/invoice/new', '/v1/list/entity/invoice',
                    [Contact: 'contactId'], [Contact: ['contactId']]),
    ].collectEntries { Screen it -> [(it.name): it] } as Map<String, Screen>

    private final ICayenneService cayenneService

    @Inject
    PrefillScreenTool(ICayenneService cayenneService) {
        this.cayenneService = cayenneService
    }

    @Override
    String getName() {
        return NAME
    }

    @Override
    String getDescription() {
        String screens = SCREENS.values().collect { Screen it ->
            "${it.name}: ${it.purpose}; from ${it.params.keySet().join(' or ')}".toString()
        }.join('\n')
        return """\
Opens an onCourse screen for a new record, prefilled from a record, as a card under your reply that the user clicks. \
Use it when the user asks you to do something you can't do yourself, such as a refund, an enrolment or a new class: \
say so, and prefill the screen for them to review, complete and save. It never saves anything. onCourse builds the \
link: never write URLs yourself. It is refused when the user's role can't create the record.
Screens, and the entities they are prefilled from:
${screens}
References: ${AssistantLinks.REFERENCES}""".toString()
    }

    @Override
    Map<String, Object> getInputProperties() {
        return [
                (SCREEN)                  : [type: 'string', enum: new ArrayList<String>(SCREENS.keySet()),
                                             description: 'The screen to open'] as Map<String, Object>,
                (AssistantLinks.ENTITY)   : [type: 'string', enum: AssistantLinks.ENTITIES,
                                             description: 'Entity of the record the screen is prefilled from'] as Map<String, Object>,
                (AssistantLinks.REFERENCE): [type: 'string', description: 'Reference of that record, see the references'] as Map<String, Object>,
        ] as Map<String, Object>
    }

    @Override
    AssistantToolKind getKind() {
        return AssistantToolKind.LINK
    }

    /**
     * Not used: see {@link #operations}
     */
    @Override
    String getApiPath() {
        return '/v1/list/entity'
    }

    @Override
    String getHttpMethod() {
        return HttpMethod.POST
    }

    @Override
    boolean isReturnsStudentData() {
        // the model is told the screen and the prefilled fields, the card naming the contact goes to the user
        return false
    }

    @Override
    boolean isPilotAllowed() {
        return true
    }

    @Override
    String invalidInput(Map<String, Object> input) {
        Screen screen = screen(input)
        if (screen == null) {
            return "Unknown screen. The screens are ${SCREENS.keySet().join(', ')}.".toString()
        }
        String entity = AssistantLinks.entity(input.get(AssistantLinks.ENTITY))
        if (!entity || !screen.params.containsKey(entity)) {
            return "The ${screen.name} screen is prefilled from ${screen.params.keySet().join(' or ')} records.".toString()
        }
        return AssistantLinks.invalidReference(entity, AssistantLinks.reference(input.get(AssistantLinks.REFERENCE)))
    }

    @Override
    Map<String, String> apiQuery(Map<String, Object> input) {
        return [:]
    }

    @Override
    ToolDataAccess dataAccess(Map<String, Object> input) {
        return ToolDataAccess.NONE
    }

    @Override
    List<LinkOperation> operations(Map<String, Object> input) {
        String entity = AssistantLinks.entity(input.get(AssistantLinks.ENTITY))
        return [screen(input).create,
                AssistantLinks.viewBeforeLookup(entity, AssistantLinks.reference(input.get(AssistantLinks.REFERENCE)))]
    }

    @Override
    AssistantLink link(Map<String, Object> input) throws AssistantToolException {
        Screen screen = screen(input)
        String entity = AssistantLinks.entity(input.get(AssistantLinks.ENTITY))
        String reference = AssistantLinks.reference(input.get(AssistantLinks.REFERENCE))
        Persistent record = AssistantLinks.find(entity, reference, cayenneService.newReadonlyContext)
        checkPrefillable(screen, record)

        Long id = AssistantLinks.id(record)
        String route = "${screen.path}?${screen.params[entity]}=${id}".toString()
        if (screen.name == NEW_LEAD) {
            // the lead screen shows the contact's name without looking it up
            route += '&contactName=' + URLEncoder.encode((record as Contact).fullName ?: '', StandardCharsets.UTF_8.name())
        }
        List<String> fields = screen.fields[entity]
        AssistantCard card = new AssistantCard(title(screen, record), route, screen.name, entity, id, fields)
        return new AssistantLink(card, [
                screen         : screen.name,
                prefilledFrom  : entity,
                reference      : reference,
                prefilledFields: fields,
                shown          : 'The prefilled screen is shown to the user as a card under your reply. Nothing is ' +
                        'saved until the user reviews and saves it. Mention it briefly; never write its URL.',
        ] as Map<String, Object>)
    }

    @Override
    Object run(Map<String, Object> input) throws AssistantToolException {
        return link(input).result
    }

    /**
     * Payment out refunds credit notes only, and checkout pays invoices with an amount owing.
     */
    private static void checkPrefillable(Screen screen, Persistent record) throws AssistantToolException {
        if (!(record instanceof Invoice)) {
            return
        }
        Invoice invoice = record as Invoice
        int owing = (invoice.amountOwing ?: Money.ZERO).signum()
        if (screen.name == REFUND && owing >= 0) {
            throw new AssistantToolException("Invoice ${invoice.invoiceNumber} has no credit to refund. Payment out " +
                    'refunds a credit note, an invoice with a negative amount owing. To refund a paid invoice, the user ' +
                    'first credits it, e.g. cancels the enrolment with a refund or uses Duplicate and reverse invoice ' +
                    "in the invoice's cogwheel, then refunds the credit note.")
        }
        if (screen.name == CHECKOUT && owing <= 0) {
            throw new AssistantToolException("Invoice ${invoice.invoiceNumber} has nothing owing to pay in checkout.".toString())
        }
    }

    private static String title(Screen screen, Persistent record) {
        String name = AssistantLinks.name(record)
        switch (screen.name) {
            case REFUND:
                return "Open refund for ${name}".toString()
            case CHECKOUT:
                return record instanceof Invoice ? "Open checkout to pay ${name}".toString() : "Open checkout for ${name}".toString()
            case NEW_CLASS:
                return "Open a new class of ${name}".toString()
            case NEW_LEAD:
                return "Open a new lead for ${name}".toString()
            case NEW_PRIOR_LEARNING:
                return "Open new prior learning for ${name}".toString()
            case NEW_INVOICE:
                return "Open a new invoice to ${name}".toString()
            default:
                return "Open ${screen.name} for ${name}".toString()
        }
    }

    private static Screen screen(Map<String, Object> input) {
        Object name = input.get(SCREEN)
        return name instanceof String ? SCREENS.get((name as String).trim().toLowerCase()) : null
    }
}
