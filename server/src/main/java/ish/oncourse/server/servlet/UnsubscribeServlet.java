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

import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * One-touch unsubscribe link from the email footer and the List-Unsubscribe header.
 *
 * GET is the link a person clicks in the email. POST is the RFC 8058 one-click request that
 * mail clients (Gmail, Outlook and others) send from their own "Unsubscribe" button.
 *
 * This servlet is outside the authentication mechanism: the signed key in the link is the check.
 */
public class UnsubscribeServlet extends HttpServlet {

	private static final String SUCCESS_MESSAGE = "You have been unsubscribed. You will no longer receive marketing emails from us.";
	private static final String INVALID_MESSAGE = "This unsubscribe link is invalid. It may have been copied incorrectly, or the email address has changed since it was sent.";

	private final UnsubscribeService unsubscribeService;

	public UnsubscribeServlet(UnsubscribeService unsubscribeService) {
		this.unsubscribeService = unsubscribeService;
	}

	@Override
	protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
		handle(request, response);
	}

	/**
	 * Link checkers (e.g. email security scanners) send HEAD requests: answer them without unsubscribing.
	 * By default HttpServlet handles HEAD with doGet, which would unsubscribe the contact.
	 */
	@Override
	protected void doHead(HttpServletRequest request, HttpServletResponse response) {
		response.setStatus(HttpServletResponse.SC_OK);
	}

	@Override
	protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
		handle(request, response);
	}

	private void handle(HttpServletRequest request, HttpServletResponse response) throws IOException {
		boolean unsubscribed = unsubscribeService.unsubscribe(
				request.getParameter(UnsubscribeService.CONTACT_PARAM),
				request.getParameter(UnsubscribeService.KEY_PARAM));

		response.setStatus(unsubscribed ? HttpServletResponse.SC_OK : HttpServletResponse.SC_BAD_REQUEST);
		response.setContentType("text/html");
		response.setCharacterEncoding("UTF-8");
		response.getWriter().print(page(unsubscribed ? SUCCESS_MESSAGE : INVALID_MESSAGE));
	}

	private static String page(String message) {
		return "<!DOCTYPE html><html><head><meta charset=\"UTF-8\">"
				+ "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>Unsubscribe</title></head>"
				+ "<body style=\"font-family: Arial, 'Helvetica Neue', Helvetica, sans-serif; color: #464646; background: #f6f6f6; margin: 0; padding: 48px 16px;\">"
				+ "<div style=\"max-width: 480px; margin: 0 auto; background: #ffffff; border: 1px solid #e0e0e0; border-radius: 4px; padding: 24px; text-align: center;\">"
				+ "<p style=\"font-size: 15px; line-height: 150%; margin: 0;\">" + message + "</p>"
				+ "</div></body></html>";
	}
}
