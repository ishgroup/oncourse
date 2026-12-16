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

package ish.oncourse.server.messaging

import com.google.inject.Inject
import groovy.transform.CompileDynamic
import ish.common.types.MessageStatus
import ish.common.types.MessageType
import ish.messaging.SendMessageRequest
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.scripting.api.EmailMessage
import ish.oncourse.server.scripting.api.EmailSpec
import ish.oncourse.server.scripting.api.MailDeliveryParamBuilder
import ish.oncourse.server.scripting.api.MessageBuilder
import ish.oncourse.server.scripting.api.NeedToSendEmail
import ish.oncourse.server.scripting.api.SMTPMessage
import ish.oncourse.server.scripting.api.SendEmailViaMessage
import ish.oncourse.server.scripting.api.SendEmailViaSmtp
import ish.oncourse.server.scripting.api.SmtpParameters
import ish.oncourse.server.scripting.api.SmtpSpec
import ish.oncourse.server.services.AuditService

import java.util.function.Function

import static ish.oncourse.server.api.v1.function.MessageFunctions.getEntityTransformationProperty
import static ish.oncourse.server.api.v1.function.MessageFunctions.getRecipientsListFromEntity
import ish.oncourse.server.cayenne.Contact
import ish.oncourse.server.cayenne.EmailTemplate
import ish.oncourse.server.cayenne.Message
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.cayenne.glue.CayenneDataObject
import ish.oncourse.server.scripting.api.MessageSpec
import ish.oncourse.server.scripting.api.SmsSpec
import ish.oncourse.server.scripting.api.TemplateService
import ish.util.EntityUtil
import org.apache.cayenne.ObjectContext
import org.apache.cayenne.exp.Property
import org.apache.cayenne.query.ObjectSelect
import org.apache.cayenne.query.SelectById

import javax.mail.MessagingException

@CompileDynamic
class MessageService {

	ICayenneService cayenneService
	PreferenceController preferenceController
	TemplateService templateService
	MailDeliveryService mailDeliveryService
	AuditService auditService

    @Inject
    MessageService(ICayenneService cayenneService, PreferenceController preferenceController, TemplateService templateService,
				   MailDeliveryService mailDeliveryService, AuditService auditService) {
		this.cayenneService = cayenneService
        this.preferenceController = preferenceController
        this.templateService = templateService
		this.mailDeliveryService = mailDeliveryService
		this.auditService = auditService
    }

	def sendMessage(SendMessageRequest request) {
		def context = cayenneService.newContext

        def message = context.newObject(Message)

		message.emailSubject = request.emailSubject
		message.emailBody = request.emailBody
		message.emailHtmlBody = request.emailHtmlBody
		message.smsText = request.smsText
		message.postDescription = request.postDescription
		message.emailFrom = request.emailFrom ?: preferenceController.emailFromAddress

		if (request.createdById != null) {
			message.createdBy = SelectById.query(SystemUser, request.createdById).selectOne(context)
		}

		def counter = 0
		request.recipients.each { recipientId, sendingPreference ->
			def recipient = SelectById.query(Contact, recipientId).selectOne(context)

			if (sendingPreference.sendEmail) {
				buildMessage(message, recipient, MessageType.EMAIL)
			}
			if (sendingPreference.sendSms) {
				buildMessage(message, recipient, MessageType.SMS)
			}
			if (sendingPreference.sendPost) {
				buildMessage(message, recipient, MessageType.POST)
			}

			if (++counter == 100) {
				context.commitChanges()
				counter=0
			}
		}

		if (counter > 0) {
			context.commitChanges()
		}
	}

	static void buildMessage(Message message, Contact contact, MessageType type) {
		String destinationAddress = null
		switch (type) {
			case MessageType.SMS:
				if (!contact.mobilePhone) {
					return
				}
				destinationAddress = contact.mobilePhone
				break
			case MessageType.EMAIL:
				if (!contact.email) {
					return
				}
				destinationAddress = contact.email
				break
			case MessageType.POST:
				throw new UnsupportedOperationException()
		}
		buildMessage(message, contact, type, destinationAddress)
	}

	static void buildMessage(Message message, Contact contact, MessageType type, String destinationAddress) {
		message.destinationAddress = destinationAddress
		message.numberOfAttempts = 0
		message.status = MessageStatus.QUEUED
		message.type = type

		message.contact = contact
	}

	/**
	 * This helper method makes it easy to send SMS messages. Please refer to the usage example below:
	 *
	 * ```
	 *  sms {
	 *      to enrolment.student.contact
	 *      text "Your enrolment has been successful."
	 *  }
	 * ```
	 *
	 * Note that passed contact records must have mobile phone property set, otherwise sending will fail.
	 */
	def sms(@DelegatesTo(SmsSpec) Closure cl) {
		SmsSpec smsSpec = new SmsSpec()
		Closure build = cl.rehydrate(smsSpec, cl, this)
		build.resolveStrategy = Closure.DELEGATE_FIRST
		build()

		SendMessageRequest sendMessageRequest = new SendMessageRequest()
        sendMessageRequest.smsText = smsSpec.text
		smsSpec.recipients.each { recipient ->
			sendMessageRequest.addRecipient(recipient, new SendMessageRequest.SendingPreference(sendSms: true))
		}

		sendMessage(sendMessageRequest)
	}



	/**
	 * Script API method allowing calling message execution from groovy code.
	 */
	void message(@DelegatesTo(MessageSpec) Closure cl) throws MessagingException {
		MessageSpec messageSpec = new MessageSpec()
		def build = cl.rehydrate(messageSpec, cl, this)
		build.setResolveStrategy(Closure.DELEGATE_FIRST)
		build.call()

		sendMessage(messageSpec)
	}

	void sendMessage(MessageSpec messageSpec) throws MessagingException {
		Function<Contact, Boolean> collision = !messageSpec.creatorKey ? { c -> true } :
				{ contact -> NeedToSendEmail.valueOf(auditService, messageSpec.keyCollision, messageSpec.creatorKey, cayenneService.getNewContext(), contact).get() }

		if (messageSpec.entityRecords.isEmpty()) {
			if (!messageSpec.toList.isEmpty() && (messageSpec.templateIdentifier != null || messageSpec.content != null || !messageSpec.attachments.isEmpty())) {
				SmtpParameters parameters = new SmtpParameters(messageSpec)
				SendEmailViaSmtp.valueOf(parameters, cayenneService.newContext, templateService, mailDeliveryService, collision).send()
			}
		} else {

			messageSpec.fromAddress = messageSpec.fromAddress?:preferenceController.emailFromAddress
			messageSpec.fromName = messageSpec.fromName?:preferenceController.emailFromName

			sendMessage(messageSpec, collision)
		}
	}


	void sendMessage(MessageSpec messageSpec, Function<Contact, Boolean> collision) {
		EmailTemplate template = templateService.loadTemplate(messageSpec.templateIdentifier)
		ObjectContext context = template ? template.getContext() : cayenneService.newContext

		List<CayenneDataObject> records = []
		String entityName = (messageSpec.entityRecords[0] as CayenneDataObject).entityName.capitalize()
		String templateEntityName = template?.entity?.capitalize()
		if (templateEntityName != null && entityName != templateEntityName) {
			Property<Long> property = getEntityTransformationProperty(entityName, templateEntityName)
			if (!property) {
				throw new IllegalArgumentException("$template.name is not valid for $entityName records")
			}
			Class<? extends CayenneDataObject> clazz = EntityUtil.entityClassForName(templateEntityName)
			List<Long> ids = messageSpec.entityRecords.collect { (it as CayenneDataObject).id }
			records = ObjectSelect.query(clazz).where(property.in(ids)).select(context)
		} else {
			records = messageSpec.entityRecords.collect { it as CayenneDataObject } as List<CayenneDataObject>
		}


		int counter = 0
		Map<String, Object> bindings = messageSpec.bindings
		records.each { record ->
			List<Contact> recipients = getRecipientsListFromEntity(record)

			recipients.each { recipient ->

				bindings.put(record.class.simpleName.uncapitalize(), record)
				bindings.put(templateService.RECORD, record)
				bindings.put(templateService.TO, recipient)
				bindings.put(templateService.AUTHOR, messageSpec.createdBy)

				if (templateEntityName != null && templateEntityName.equalsIgnoreCase("contact")) {
					bindings.put("contact", recipient)
					bindings.put(templateService.RECORD, recipient)
				}

				boolean sentDirectly = !messageSpec.attachments.empty || messageSpec.content != null
				// sent directly, the email is copied to the script's cc/bcc, who must not get this contact's unsubscribe link
				bindings.put(templateService.HIDE_UNSUBSCRIBE_LINK,
						sentDirectly && !(messageSpec.ccList.empty && messageSpec.bccList.empty))

				if (!sentDirectly) {
					if (collision.apply(recipient)) {
						Message message = MessageBuilder.valueOf(templateService, messageSpec, template, bindings, context).build()
						buildMessage(message, context.localObject(recipient), template.type)
						if(message.contact == null)
							context.deleteObject(message)
					}
				} else if (recipient.email) {
					SmtpParameters parameters = new SmtpParameters(messageSpec)
					parameters.toList = List.of(recipient.email)

					SendEmailViaSmtp.valueOf(parameters, context, templateService, mailDeliveryService, collision).send()
				}
			}

			if (++counter == 50) {
				context.commitChanges()
				counter = 0
			}
		}

		if(!messageSpec.toList.isEmpty()){
			// 'to' still holds the last contact from the loop above: don't send that contact's unsubscribe link to these addresses
			bindings.put(templateService.HIDE_UNSUBSCRIBE_LINK, true)
			SmtpParameters parameters = new SmtpParameters(messageSpec)
			SendEmailViaSmtp.valueOf(parameters, context, templateService, mailDeliveryService, collision).send()
		}

		if (counter > 0) {
			context.commitChanges()
		}
	}

	EmailMessage createEmailMessage(String templateName) {
		EmailTemplate template = templateService.loadTemplate(templateName)

		if (template == null) {
			throw new IllegalArgumentException(String.format("No template with name '%s' found.", templateName))
		}

		ObjectContext context = cayenneService.newContext

		EmailMessage message = new EmailMessage(context.localObject(template), templateService)
		message.from(preferenceController.emailFromAddress)
		return message
	}

	SMTPMessage createSmtpMessage() {
		SMTPMessage message = new SMTPMessage()
		message.setMailDeliveryService(mailDeliveryService)
		message.from(preferenceController.emailFromAddress)
		return message
	}

	void sendEmail(EmailSpec spec) throws MessagingException {
		Function<Contact, Boolean> collision = spec.creatorKey == null ? { c -> true } :
				{ contact -> NeedToSendEmail.valueOf(auditService, spec.keyCollision, spec.creatorKey, cayenneService.newContext, contact).get() }

		if (spec.recipients.isEmpty()) {
			SendEmailViaSmtp.valueOf(spec, cayenneService.newContext, templateService, mailDeliveryService, collision).send()
		} else {
			SendEmailViaMessage.valueOf(spec, cayenneService.newContext, templateService, preferenceController, collision).send()
		}
	}

	void sendSmtp(SmtpSpec spec) throws MessagingException {
		def param = MailDeliveryParamBuilder.valueOf(new SmtpParameters(spec), templateService).build()
		mailDeliveryService.sendEmail(param)
	}
}
