/*
 * Copyright (C) 2026 Kadaster
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or (at
 * your option) any later version.
 */

package jeeves.server.sources.http;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Collection;

import static org.junit.Assert.assertEquals;

public class HttpServiceRequestTest {

    @Test
    public void beginStreamReplacesExistingNoCacheHeaders() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.addHeader("Pragma", "existing-pragma");
        response.addHeader("Cache-Control", "max-age=3600");
        response.addHeader("Expires", "Thu, 01 Jan 1970 00:00:00 GMT");

        new HttpServiceRequest(response).beginStream("text/plain", false);

        assertSingleHeader(response.getHeaders("Pragma"), "no-cache");
        assertSingleHeader(response.getHeaders("Cache-Control"), "no-cache");
        assertSingleHeader(response.getHeaders("Expires"), "-1");
    }

    private void assertSingleHeader(Collection<String> values, String expected) {
        assertEquals(1, values.size());
        assertEquals(expected, values.iterator().next());
    }
}
