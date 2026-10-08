/*
 * Copyright (C) 2026 Kadaster
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or (at
 * your option) any later version.
 */

package org.fao.geonet.schema;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.fao.geonet.utils.ResolverWrapper;
import org.fao.geonet.utils.TransformerFactoryFactory;
import org.fao.geonet.utils.Xml;
import org.jdom.Element;
import org.jdom.Namespace;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.Map;

import static org.fao.geonet.schema.TestSupport.getResource;
import static org.junit.Assert.*;

/** Uses this module's existing cross-schema index transformation harness. */
public class Iso19110IndexationTest {
    private static final Namespace GFC = Namespace.getNamespace("gfc", "http://www.isotc211.org/2005/gfc");
    private static final Namespace GCO = Namespace.getNamespace("gco", "http://www.isotc211.org/2005/gco");
    private static final Namespace XLINK = Namespace.getNamespace("xlink", "http://www.w3.org/1999/xlink");
    private static Field resolverMapField;

    @BeforeClass
    public static void configureTransformation() throws Exception {
        TransformerFactoryFactory.init("net.sf.saxon.TransformerFactoryImpl");
        resolverMapField = ResolverWrapper.class.getDeclaredField("resolverMap");
        resolverMapField.setAccessible(true);
        ((Map<?, ?>) resolverMapField.get(null)).clear();
        ResolverWrapper.createResolverForSchema("DEFAULT", getResource("gn-site/WEB-INF/oasis-catalog.xml"));
    }

    @AfterClass
    public static void clearResolver() throws Exception {
        ((Map<?, ?>) resolverMapField.get(null)).clear();
    }

    private Element property(String name, Namespace namespace, Element value) {
        return new Element(name, namespace).addContent(value);
    }

    private JsonNode index(String type, String link) throws Exception {
        Element attribute = new Element("FC_FeatureAttribute", GFC);
        attribute.addContent(property("memberName", GFC, new Element("LocalName", GCO).setText("name")));
        attribute.addContent(property("code", GFC,
            new Element("CharacterString", GCO).setText("code").setAttribute("href", link, XLINK)));
        attribute.addContent(property("valueType", GFC, property("TypeName", GCO,
            property("aName", GCO, new Element("CharacterString", GCO).setText(type)))));
        Element feature = new Element("FC_FeatureType", GFC);
        feature.addContent(property("typeName", GFC, new Element("LocalName", GCO).setText("Feature \"quoted\" \\ path")));
        feature.addContent(property("isAbstract", GFC, new Element("Boolean", GCO).setText("false")));
        feature.addContent(property("carrierOfCharacteristics", GFC, attribute));
        Element catalogue = property("FC_FeatureCatalogue", GFC, property("featureType", GFC, feature));
        Element fields = Xml.transform(catalogue,
            getResource("gn-site/WEB-INF/data/config/schema_plugins/iso19110/index-fields/index.xsl"));
        JsonNode features = new ObjectMapper().readTree(fields.getChildText("featureTypes"));
        assertTrue(features.isArray());
        assertEquals(1, features.size());
        JsonNode first = features.get(0);
        assertEquals("Feature \"quoted\" \\ path", first.get("typeName").textValue());
        assertEquals("false", first.get("isAbstract").textValue());
        assertEquals(0, first.get("aliases").size());
        assertEquals(1, first.get("attributeTable").size());
        JsonNode indexedAttribute = first.get("attributeTable").get(0);
        assertEquals("name", indexedAttribute.get("name").textValue());
        assertEquals(type, indexedAttribute.get("type").textValue());
        assertEquals(link, indexedAttribute.get("link").textValue());
        assertFalse(indexedAttribute.has("cardinality"));
        assertFalse(indexedAttribute.has("values"));
        return first;
    }

    @Test
    public void preservesQuotedTypesAndControlCharacters() throws Exception {
        index("\"string\" \\ path\nnext\tvalue\rreturn", "");
    }

    @Test
    public void preservesQuotedLinksAndBackslashes() throws Exception {
        index("string", "https://example.invalid/types?label=\"string\"&path=\\value");
    }

    @Test
    public void ordinaryCatalogueRetainsItsStructure() throws Exception {
        index("string", "https://example.invalid/type");
    }
}
