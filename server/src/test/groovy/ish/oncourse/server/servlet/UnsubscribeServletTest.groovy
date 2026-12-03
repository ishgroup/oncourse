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

package ish.oncourse.server.servlet

import ish.oncourse.server.messaging.UnsubscribeService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.mockito.Mockito

import javax.servlet.http.HttpServletRequest
import javax.servlet.http.HttpServletResponse

class UnsubscribeServletTest {

    private static final String CODE = 'ABC'
    private static final String KEY = 'XYZ'

    private UnsubscribeService service = Mockito.mock(UnsubscribeService)
    private UnsubscribeServlet servlet = new UnsubscribeServlet(service)
    private StringWriter body = new StringWriter()
    private HttpServletResponse response = Mockito.mock(HttpServletResponse)

    UnsubscribeServletTest() {
        Mockito.when(response.getWriter()).thenReturn(new PrintWriter(body))
        Mockito.when(service.unsubscribe(CODE, KEY)).thenReturn(true)
    }

    private void call(String method, String key) {
        HttpServletRequest request = Mockito.mock(HttpServletRequest)
        Mockito.when(request.getMethod()).thenReturn(method)
        Mockito.when(request.getParameter(UnsubscribeService.CONTACT_PARAM)).thenReturn(CODE)
        Mockito.when(request.getParameter(UnsubscribeService.KEY_PARAM)).thenReturn(key)
        servlet.service(request, response)
    }

    @Test
    void testGetUnsubscribes() {
        call('GET', KEY)
        Mockito.verify(service).unsubscribe(CODE, KEY)
        Mockito.verify(response).setStatus(HttpServletResponse.SC_OK)
        Assertions.assertTrue(body.toString().contains('You have been unsubscribed'))
    }

    @Test
    void testOneClickPostUnsubscribes() {
        call('POST', KEY)
        Mockito.verify(service).unsubscribe(CODE, KEY)
        Mockito.verify(response).setStatus(HttpServletResponse.SC_OK)
    }

    @Test
    void testInvalidLinkReturnsBadRequest() {
        call('GET', 'wrong')
        Mockito.verify(response).setStatus(HttpServletResponse.SC_BAD_REQUEST)
        Assertions.assertTrue(body.toString().contains('This unsubscribe link is invalid'))
    }

    @Test
    void testHeadDoesNotUnsubscribe() {
        call('HEAD', KEY)
        Mockito.verify(service, Mockito.never()).unsubscribe(Mockito.any(), Mockito.any())
        Mockito.verify(response).setStatus(HttpServletResponse.SC_OK)
    }
}
