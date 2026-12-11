/*
 * Copyright (C) 2001-2026 Food and Agriculture Organization of the
 * United Nations (FAO-UN), United Nations World Food Programme (WFP)
 * and United Nations Environment Programme (UNEP)
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or (at
 * your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301, USA
 *
 * Contact: Jeroen Ticheler - FAO - Viale delle Terme di Caracalla 2,
 * Rome - Italy. email: geonetwork@osgeo.org
 */
package org.fao.geonet;

import jeeves.server.context.ServiceContext;
import org.fao.geonet.domain.Source;
import org.fao.geonet.repository.SourceRepository;
import org.fao.geonet.resources.FileResources;
import org.junit.Test;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.DirectoryStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class GeonetworkSiteLogoTest {
    @Test
    public void preservesAnExistingLogoFromTheConfiguredResourceStore() {
        final String nodeUuid = "node-id";
        final Path logosDir = Paths.get("object-store", "images", "logos");
        final Path logo = logosDir.resolve(nodeUuid + ".svg");
        final FileResources resources = new FileResources() {
            @Override
            public Path locateLogosDir(ServiceContext context) {
                return logosDir;
            }

            @Override
            protected void addFiles(DirectoryStream.Filter<Path> filter, Path directory, HashSet<Path> result) {
                assertEquals(logosDir, directory);
                try {
                    if (filter.accept(logo)) {
                        result.add(logo);
                    }
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            }

            @Override
            public String copyLogo(ServiceContext context, String source, String destination) {
                throw new AssertionError("Existing logo should not be replaced");
            }
        };
        final Source source = new Source();
        final SourceRepository repository = (SourceRepository) Proxy.newProxyInstance(
            SourceRepository.class.getClassLoader(), new Class<?>[] {SourceRepository.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "findOneByUuid":
                        assertEquals(nodeUuid, args[0]);
                        return source;
                    case "save":
                        assertSame(source, args[0]);
                        return source;
                    default:
                        throw new AssertionError(method);
                }
            });
        try (StaticApplicationContext application = new StaticApplicationContext()) {
            application.getBeanFactory().registerSingleton("resources", resources);
            application.refresh();
            final ServiceContext context = new ServiceContext("test", application, Map.of(), null);
            ReflectionTestUtils.invokeMethod(new Geonetwork(), "createSiteLogo", nodeUuid, context, repository);
        }

        assertEquals(nodeUuid + ".svg", source.getLogo());
    }
}
