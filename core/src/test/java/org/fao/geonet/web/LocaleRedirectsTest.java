/*
 * Copyright (C) 2026 Kadaster
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or (at
 * your option) any later version.
 */

package org.fao.geonet.web;

import jeeves.config.springutil.JeevesDispatcherServlet;
import org.fao.geonet.ApplicationContextHolder;
import org.fao.geonet.NodeInfo;
import org.fao.geonet.api.exception.ResourceNotFoundException;
import org.fao.geonet.domain.Source;
import org.fao.geonet.domain.SourceType;
import org.fao.geonet.repository.SourceRepository;
import org.junit.Before;
import org.junit.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.ModelAndView;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class LocaleRedirectsTest {
    private LocaleRedirects controller;
    private MockHttpServletRequest request;

    @Before
    public void setUp() {
        controller = new LocaleRedirects();
        controller.defaultLanguage = new DefaultLanguage();
        controller.defaultLanguage.setLanguage("eng");
        controller.currentNode = mock(NodeInfo.class);
        when(controller.currentNode.getId()).thenReturn("srv");
        controller.sourceRepository = mock(SourceRepository.class);
        request = new MockHttpServletRequest();
        request.setContextPath("/geonetwork");
        request.setRequestURI("/geonetwork/");
    }

    private URI render(ModelAndView result) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        result.getView().render(result.getModel(), request, response);
        assertEquals(302, response.getStatus());
        URI location = URI.create(response.getHeader("Location"));
        assertNull(location.getAuthority());
        assertNull(location.getFragment());
        assertTrue(location.getPath().startsWith("/geonetwork/"));
        return location;
    }

    private URI root(String cookie, String parameter, String header, String node) throws Exception {
        return render(controller.redirectRootPath(request, cookie, "text/html", parameter, header, node));
    }

    private Map<String, List<String>> query(URI location) {
        Map<String, List<String>> values = new LinkedHashMap<>();
        if (location.getRawQuery() != null) {
            for (String part : location.getRawQuery().split("&")) {
                String[] pair = part.split("=", 2);
                String name = URLDecoder.decode(pair[0], StandardCharsets.UTF_8);
                String value = pair.length == 1 ? "" : URLDecoder.decode(pair[1], StandardCharsets.UTF_8);
                values.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
            }
        }
        return values;
    }

    @Test
    public void normalRootRedirect() throws Exception {
        URI location = root(null, null, null, null);
        assertEquals("/geonetwork/srv/eng/catalog.search", location.getPath());
        assertNull(location.getRawQuery());
    }

    @Test
    public void bracesAreLiteralQueryData() throws Exception {
        String uuid = "{d6b08cf9-fdf1-4fe9-b906-02d0feb39e4e}";
        request.addParameter("uuid", uuid);
        URI location = root(null, null, null, null);
        assertEquals(Collections.singletonList(uuid), query(location).get("uuid"));
        assertTrue(location.getRawQuery().contains("%7B"));
    }

    @Test
    public void queryNamesAndValuesAreEncodedExactlyOnce() throws Exception {
        String name = "q&=+{}";
        String value = "a&b=c+#fragment \\\" café\n%7B";
        request.addParameter(name, value);
        assertEquals(Collections.singletonMap(name, Collections.singletonList(value)),
            query(root(null, null, null, null)));
    }

    @Test
    public void repeatedAndEmptyParametersArePreserved() throws Exception {
        request.addParameter("q", "first", "second&third", "");
        request.addParameter("flag", "");
        URI location = root(null, null, null, null);
        assertEquals(Arrays.asList("first", "second&third", ""), query(location).get("q"));
        assertEquals(Collections.singletonList(""), query(location).get("flag"));
        assertTrue(location.getRawQuery().endsWith("&flag"));
    }

    @Test
    public void languageSelectionAndNodeOverrideArePreserved() throws Exception {
        request.addParameter("hl", "fre");
        request.addParameter("node", "srv");
        request.addParameter("referer", "ignored");
        assertEquals("/geonetwork/srv/fre/catalog.search", root("ger", "fre", "nl-NL", "srv").getPath());
        assertEquals(Collections.singletonMap("node", Collections.singletonList("srv")),
            query(root("ger", "fre", "nl-NL", "srv")));
        assertEquals("/geonetwork/srv/ger/catalog.search", root("ger", null, "nl-NL", null).getPath());
        assertEquals("/geonetwork/srv/dut/catalog.search", root(null, null, "nl-NL", null).getPath());
        controller.defaultLanguage.setForceDefault(true);
        assertEquals("/geonetwork/srv/eng/catalog.search", root("ger", "fre", "nl-NL", null).getPath());
    }

    @Test
    public void knownPortalRedirectsWithLiteralBraces() throws Exception {
        when(controller.sourceRepository.findById("test-portal")).thenReturn(Optional.of(new Source()));
        request.addParameter("uuid", "{example}");
        URI location = render(controller.redirectPortalPath(request, "test-portal", null, "text/html", "dut", null));
        assertEquals("/geonetwork/test-portal/dut/catalog.search", location.getPath());
        assertEquals(Collections.singletonList("{example}"), query(location).get("uuid"));
    }

    @Test
    public void missingHtmlPortalFallsBackToDefaultNode() throws Exception {
        when(controller.sourceRepository.findById("missing")).thenReturn(Optional.empty());
        when(controller.sourceRepository.findByType(SourceType.subportal, null)).thenReturn(Collections.emptyList());
        when(controller.sourceRepository.findByType(SourceType.portal, null)).thenReturn(Collections.emptyList());
        assertEquals("/geonetwork/srv/eng/catalog.search", root(null, null, null, "missing").getPath());
    }

    @Test(expected = ResourceNotFoundException.class)
    public void missingNonHtmlPortalStillReturnsNotFound() throws Exception {
        when(controller.sourceRepository.findById("missing")).thenReturn(Optional.empty());
        when(controller.sourceRepository.findByType(SourceType.subportal, null)).thenReturn(Collections.emptyList());
        controller.redirectRootPath(request, null, "application/json", null, null, "missing");
    }

    @Test
    public void loginPreservesQueryValues() throws Exception {
        request.addParameter("uuid", "{example}");
        URI location = render(controller.login(request, "dut", "test-portal", null, null));
        assertEquals("/geonetwork/test-portal/dut/catalog.signin", location.getPath());
        assertEquals(Collections.singletonList("{example}"), query(location).get("uuid"));
    }

    @Test
    public void bareLegacyLoginUsesDefaultPortal() throws Exception {
        ConfigurableApplicationContext previousContext = ApplicationContextHolder.get();
        try (StaticApplicationContext context = new StaticApplicationContext()) {
            NodeInfo dispatchedNode = new NodeInfo();
            context.getBeanFactory().registerSingleton("nodeInfo", dispatchedNode);
            context.refresh();
            ApplicationContextHolder.set(context);

            request.setRequestURI("/geonetwork/login.jsp");
            request.setPathInfo("/login.jsp");
            request.addParameter("uuid", "{example}");
            ReflectionTestUtils.invokeMethod(new JeevesDispatcherServlet(), "setNodeId", request);
            controller.currentNode = dispatchedNode;

            URI location = render(controller.login(request, "dut", null, null, null));
            assertEquals("/geonetwork/srv/dut/catalog.signin", location.getPath());
            assertEquals(Collections.singletonList("{example}"), query(location).get("uuid"));
        } finally {
            ApplicationContextHolder.set(previousContext);
        }
    }

    @Test
    public void accessDeniedEncodesRefererAndAdditionalParameters() throws Exception {
        String referer = "https://example.invalid/path?uuid={example}&q=café+#fragment%7B";
        request.addParameter("referer", referer);
        request.addParameter("q", "a&b");
        URI location = render(controller.accessDenied(request, "dut", "srv", null, referer, null));
        assertEquals("/geonetwork/srv/dut/service-not-allowed", location.getPath());
        assertEquals(Collections.singletonList(referer), query(location).get("referer"));
        assertEquals(Collections.singletonList("a&b"), query(location).get("q"));
        assertEquals(2, query(location).size());
    }

    @Test
    public void accessDeniedStillBreaksRedirectLoops() throws Exception {
        for (String referer : Arrays.asList(null, "", " ", "/accessDenied.jsp", "/service-not-allowed")) {
            URI location = render(controller.accessDenied(request, null, null, null, referer, null));
            assertEquals(Collections.singletonList("UNKNOWN"), query(location).get("referer"));
        }
    }
}
