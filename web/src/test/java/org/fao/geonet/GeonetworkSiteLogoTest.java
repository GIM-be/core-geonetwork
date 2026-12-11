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
import org.fao.geonet.resources.Resources;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.DirectoryStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class GeonetworkSiteLogoTest {
    @Test
    public void preservesAnExistingLogoFromTheConfiguredResourceStore() throws Exception {
        final String nodeUuid = "node-id";
        final Resources resources = mock(Resources.class);
        final Source source = new Source();
        final SourceRepository repository = mock(SourceRepository.class);
        final ServiceContext context = mock(ServiceContext.class);
        when(context.getBean(Resources.class)).thenReturn(resources);
        when(repository.findOneByUuid(nodeUuid)).thenReturn(source);
        when(resources.listFiles(eq(context), eq("logos"), any())).thenAnswer(invocation -> {
            DirectoryStream.Filter<Path> filter = invocation.getArgument(2);
            Path logo = Paths.get("virtual", "logos", nodeUuid + ".svg");
            if (filter.accept(logo)) {
                return Set.of(logo);
            }
            return Set.of();
        });

        ReflectionTestUtils.invokeMethod(new Geonetwork(), "createSiteLogo", nodeUuid, context, repository);

        assertEquals(nodeUuid + ".svg", source.getLogo());
        verify(repository).save(source);
        verify(resources, never()).copyLogo(eq(context), anyString(), eq(nodeUuid));
    }
}
