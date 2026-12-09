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
package ish.oncourse.server.servlet;

import ish.oncourse.server.messaging.UnsubscribeService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * One-touch unsubscribe link from the email footer and the List-Unsubscribe header.
 *
 * GET (the link a person clicks in the email) changes nothing: it checks the link and returns a page
 * with an Unsubscribe button the person has to click. The form is never submitted by a script, so
 * email security scanners that open links, even in a headless browser that runs scripts
 * (Microsoft Defender Safe Links, Proofpoint), don't unsubscribe anyone.
 * POST unsubscribes. It is both that form and the RFC 8058 one-click request that mail clients
 * (Gmail, Outlook and others) send from their own "Unsubscribe" button, which stays one-click.
 *
 * This servlet is outside the authentication mechanism: the signed key in the link is the check.
 */
public class UnsubscribeServlet extends HttpServlet {

	private static final Logger logger = LogManager.getLogger(UnsubscribeServlet.class);

	private static final String SUCCESS_MESSAGE = "You have been unsubscribed. You will no longer receive marketing emails from us.";
	private static final String INVALID_MESSAGE = "This unsubscribe link is invalid. It may have been copied incorrectly, or the email address has changed since it was sent.";
	private static final String ERROR_MESSAGE = "Sorry, we couldn't unsubscribe you right now. Please try the link again later.";

	// posts back to the same address (with the same contactId and key) only when the person clicks the button
	private static final String CONFIRM_FORM = "<form method=\"post\" action=\"\">"
			+ "<p style=\"font-size: 15px; line-height: 150%; margin: 0 0 16px 0;\">Do you want to unsubscribe from marketing emails?</p>"
			+ "<button type=\"submit\" style=\"padding: 8px 20px; font-size: 13px; font-weight: bold; color: #ffffff; background: #0084b4; border: 1px solid #0084b4; border-radius: 4px; cursor: pointer;\">Unsubscribe</button>"
			+ "</form>";

	private final UnsubscribeService unsubscribeService;

	public UnsubscribeServlet(UnsubscribeService unsubscribeService) {
		this.unsubscribeService = unsubscribeService;
	}

	@Override
	protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
		try {
			if (unsubscribeService.isValidLink(contactCode(request), key(request))) {
				write(response, HttpServletResponse.SC_OK, CONFIRM_FORM);
			} else {
				write(response, HttpServletResponse.SC_BAD_REQUEST, message(INVALID_MESSAGE));
			}
		} catch (Exception e) {
			logger.error("Unsubscribe link check failed for contact code {}", contactCode(request), e);
			write(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, message(ERROR_MESSAGE));
		}
	}

	@Override
	protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
		try {
			if (unsubscribeService.unsubscribe(contactCode(request), key(request))) {
				write(response, HttpServletResponse.SC_OK, message(SUCCESS_MESSAGE));
			} else {
				write(response, HttpServletResponse.SC_BAD_REQUEST, message(INVALID_MESSAGE));
			}
		} catch (Exception e) {
			logger.error("Unsubscribe failed for contact code {}", contactCode(request), e);
			write(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, message(ERROR_MESSAGE));
		}
	}

	private static String contactCode(HttpServletRequest request) {
		return request.getParameter(UnsubscribeService.CONTACT_PARAM);
	}

	private static String key(HttpServletRequest request) {
		return request.getParameter(UnsubscribeService.KEY_PARAM);
	}

	private static String message(String text) {
		return "<p style=\"font-size: 15px; line-height: 150%; margin: 0;\">" + text + "</p>";
	}

	private static void write(HttpServletResponse response, int status, String content) throws IOException {
		response.setStatus(status);
		// the page depends on the contact's current state: never serve it from a cache
		response.setHeader("Cache-Control", "no-store");
		response.setContentType("text/html");
		response.setCharacterEncoding("UTF-8");
		response.getWriter().print("<!DOCTYPE html><html><head><meta charset=\"UTF-8\">"
				+ "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>Unsubscribe</title></head>"
				+ "<body style=\"font-family: Arial, 'Helvetica Neue', Helvetica, sans-serif; color: #464646; background: #f6f6f6; margin: 0; padding: 48px 16px;\">"
				+ "<div style=\"max-width: 480px; margin: 0 auto; background: #ffffff; border: 1px solid #e0e0e0; border-radius: 4px; padding: 24px; text-align: center;\">"
				+ content
				+ "</div></body></html>");
	}
}
