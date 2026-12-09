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
        // HEAD is answered by HttpServlet's body-less response wrapper, which reads the charset
        Mockito.when(response.getCharacterEncoding()).thenReturn('UTF-8')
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
    void testGetDoesNotUnsubscribe() {
        // email security scanners open every link with GET: that must not unsubscribe anyone
        Mockito.when(service.isValidLink(CODE, KEY)).thenReturn(true)
        call('GET', KEY)
        Mockito.verify(service, Mockito.never()).unsubscribe(Mockito.any(), Mockito.any())
        Mockito.verify(response).setStatus(HttpServletResponse.SC_OK)
        // the page only shows a button the person has to click: no script submits the form,
        // so scanners that run scripts in a headless browser don't unsubscribe anyone either
        Assertions.assertTrue(body.toString().contains('<form method="post"'))
        Assertions.assertTrue(body.toString().contains('<button type="submit"'))
        Assertions.assertFalse(body.toString().contains('<script'))
    }

    @Test
    void testGetInvalidLinkReturnsBadRequest() {
        call('GET', 'wrong')
        Mockito.verify(response).setStatus(HttpServletResponse.SC_BAD_REQUEST)
        Assertions.assertTrue(body.toString().contains('This unsubscribe link is invalid'))
    }

    @Test
    void testPostUnsubscribes() {
        call('POST', KEY)
        Mockito.verify(service).unsubscribe(CODE, KEY)
        Mockito.verify(response).setStatus(HttpServletResponse.SC_OK)
        Assertions.assertTrue(body.toString().contains('You have been unsubscribed'))
    }

    @Test
    void testPostInvalidLinkReturnsBadRequest() {
        call('POST', 'wrong')
        Mockito.verify(response).setStatus(HttpServletResponse.SC_BAD_REQUEST)
        Assertions.assertTrue(body.toString().contains('This unsubscribe link is invalid'))
    }

    @Test
    void testErrorShowsFriendlyPage() {
        Mockito.when(service.unsubscribe(CODE, KEY)).thenThrow(new RuntimeException('commit failed'))
        call('POST', KEY)
        Mockito.verify(response).setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR)
        Assertions.assertTrue(body.toString().contains("we couldn't unsubscribe you"))
    }

    @Test
    void testHeadDoesNotUnsubscribe() {
        call('HEAD', KEY)
        Mockito.verify(service, Mockito.never()).unsubscribe(Mockito.any(), Mockito.any())
    }

    @Test
    void testPageIsNotCached() {
        call('POST', KEY)
        Mockito.verify(response).setHeader('Cache-Control', 'no-store')
    }
}
