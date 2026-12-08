package com.evolveum.midpoint.studio.impl.cache;

import com.evolveum.midpoint.prism.PrismContext;
import com.evolveum.midpoint.prism.PrismObject;
import com.evolveum.midpoint.schema.SchemaConstantsGenerated;
import com.evolveum.midpoint.studio.StudioPlatformTestCase;
import com.evolveum.midpoint.studio.impl.StudioPrismContextService;
import com.evolveum.midpoint.util.DOMUtil;
import com.evolveum.midpoint.xml.ns._public.common.common_3.SchemaFileType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.SchemaType;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;

import org.apache.commons.lang3.StringUtils;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * The cache serves extension XSDs to IDEA by namespace, from both sources an environment has:
 * schema files served by the server and schema objects stored in the repository.
 */
public class ExtensionSchemaCacheTest extends StudioPlatformTestCase {

    private static final String FILE_NS = "http://example.com/file";

    private static final String OBJECT_NS = "http://example.com/midpoint";

    private static final String FILE_XSD = xsd(FILE_NS, "fileProperty");

    private static final String OBJECT_XSD = xsd(OBJECT_NS, "countryCode");

    private static final String SCHEMA_OBJECT_XML = """
            <schema xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3"
                    oid="00000000-0000-0000-0000-000000000abc">
                <name>ext</name>
                <definition>
            %s
                </definition>
            </schema>
            """.formatted(OBJECT_XSD);

    private static final String INHERITED_NS = "http://example.com/inherited";

    /** The c prefix is declared on the object root only, as the server returns it. */
    private static final String INHERITED_PREFIX_OBJECT_XML = """
            <schema xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3"
                    xmlns:c="http://midpoint.evolveum.com/xml/ns/public/common/common-3"
                    oid="00000000-0000-0000-0000-000000000abd">
                <name>inherited</name>
                <definition>
                    <xsd:schema xmlns:xsd="http://www.w3.org/2001/XMLSchema"
                                xmlns:a="http://prism.evolveum.com/xml/ns/public/annotation-3"
                                elementFormDefault="qualified"
                                targetNamespace="%s">
                        <xsd:complexType name="ServiceExtensionType">
                            <xsd:annotation>
                                <xsd:appinfo>
                                    <a:extension ref="c:ServiceType"/>
                                </xsd:appinfo>
                            </xsd:annotation>
                            <xsd:sequence>
                                <xsd:element name="tier" type="xsd:string" minOccurs="0"/>
                            </xsd:sequence>
                        </xsd:complexType>
                    </xsd:schema>
                </definition>
            </schema>
            """.formatted(INHERITED_NS);

    private ExtensionSchemaCache cache;

    @Override
    protected void setUp() throws Exception {
        super.setUp();

        cache = new ExtensionSchemaCache(getProject()) {

            @Override
            protected Map<SchemaFileType, String> loadSchemaFiles() {
                SchemaFileType file = new SchemaFileType();
                file.setNamespace(FILE_NS);
                file.setFileName("file.xsd");
                return Map.of(file, FILE_XSD);
            }

            @Override
            protected Collection<SchemaType> loadSchemaObjects() {
                return List.of(schemaObject(SCHEMA_OBJECT_XML));
            }
        };
    }

    /**
     * A prefix used only in an attribute value (a:extension ref) and declared outside of
     * xsd:schema must survive, otherwise prism fails to build the whole context.
     */
    public void testSchemaObjectKeepsPrefixDeclaredOnParent() {
        ExtensionSchemaCache inherited = new ExtensionSchemaCache(getProject()) {

            @Override
            protected Map<SchemaFileType, String> loadSchemaFiles() {
                return Map.of();
            }

            @Override
            protected Collection<SchemaType> loadSchemaObjects() {
                return List.of(schemaObject(INHERITED_PREFIX_OBJECT_XML));
            }
        };
        inherited.reload();

        String source = inherited.getSchemaSources().get(INHERITED_NS);

        assertNotNull(source);
        Element schema = DOMUtil.parseDocument(source).getDocumentElement();
        assertEquals(SchemaConstantsGenerated.NS_COMMON, schema.lookupNamespaceURI("c"));
    }

    public void testSchemaFileServedByNamespace() {
        cache.reload();

        XmlFile schema = cache.getSchema(FILE_NS);

        assertNotNull(schema);
        assertEquals(FILE_NS, targetNamespace(schema));
    }

    public void testSchemaObjectServedByNamespace() {
        cache.reload();

        XmlFile schema = cache.getSchema(OBJECT_NS);

        assertNotNull(schema);
        assertEquals(OBJECT_NS, targetNamespace(schema));
        assertTrue(schema.getText().contains("countryCode"));
    }

    /**
     * IDEA offers only global elements inside the extension container (xsd:any), midPoint
     * extension schemas declare properties as local elements of the a:extension complex type.
     */
    public void testExtensionPropertiesDeclaredGloballyForIdea() {
        cache.reload();

        XmlFile schema = cache.getSchema(OBJECT_NS);

        assertNotNull(schema);
        List<String> globals = Arrays.stream(schema.getRootTag().findSubTags("element", XMLConstants.W3C_XML_SCHEMA_NS_URI))
                .map(t -> t.getAttributeValue("name"))
                .toList();
        assertEquals(List.of("countryCode"), globals);
    }

    public void testPrismSourceKeepsOriginalShape() {
        cache.reload();

        String source = cache.getSchemaSources().get(OBJECT_NS);

        assertEquals(1, StringUtils.countMatches(source, "countryCode"));
    }

    public void testUnknownNamespaceAnswersNull() {
        cache.reload();

        assertNull(cache.getSchema("http://example.com/unknown"));
    }

    public void testSourcesHoldBothSchemas() {
        cache.reload();

        Map<String, String> sources = cache.getSchemaSources();

        assertEquals(2, sources.size());
        assertTrue(sources.get(FILE_NS).contains("fileProperty"));
        assertTrue(sources.get(OBJECT_NS).contains("countryCode"));
    }

    public void testClearForgetsSchemas() {
        cache.reload();
        cache.clear();

        assertNull(cache.getSchema(OBJECT_NS));
        assertTrue(cache.getSchemaSources().isEmpty());
    }

    private static String targetNamespace(XmlFile schema) {
        XmlTag root = schema.getRootTag();
        assertNotNull(root);
        assertEquals("schema", root.getLocalName());
        return root.getAttributeValue("targetNamespace");
    }

    private static SchemaType schemaObject(String xml) {
        try {
            PrismContext prismContext = StudioPrismContextService.getDefaultPrismContext();
            PrismObject<SchemaType> object = prismContext.parserFor(xml).parse();
            return object.asObjectable();
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private static String xsd(String namespace, String element) {
        return """
                <xsd:schema xmlns:xsd="http://www.w3.org/2001/XMLSchema"
                            xmlns:a="http://prism.evolveum.com/xml/ns/public/annotation-3"
                            xmlns:c="http://midpoint.evolveum.com/xml/ns/public/common/common-3"
                            xmlns:tns="%1$s"
                            elementFormDefault="qualified"
                            targetNamespace="%1$s">
                    <xsd:complexType name="UserExtensionType">
                        <xsd:annotation>
                            <xsd:appinfo>
                                <a:extension ref="c:UserType"/>
                            </xsd:appinfo>
                        </xsd:annotation>
                        <xsd:sequence>
                            <xsd:element name="%2$s" type="xsd:string" minOccurs="0"/>
                        </xsd:sequence>
                    </xsd:complexType>
                </xsd:schema>
                """.formatted(namespace, element);
    }
}
