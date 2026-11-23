package com.evolveum.midpoint.studio.impl.lang;

import com.evolveum.midpoint.studio.StudioPlatformTestCase;
import com.intellij.psi.xml.XmlFile;
import com.intellij.testFramework.LightProjectDescriptor;
import org.jetbrains.annotations.NotNull;

/**
 * The provider must stay off in projects without the MidPoint facet and must answer only for
 * midPoint object files and extension XSDs.
 */
public class ExtensionXmlSchemaProviderTest extends StudioPlatformTestCase {

    private static final String USER_XML = """
            <user xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3">
                <name>abaker</name>
                <extension xmlns:ext="http://example.com/midpoint">
                    <ext:countryCode>Stone State</ext:countryCode>
                </extension>
            </user>
            """;

    private static final String POM_XML = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
            </project>
            """;

    private static final String XSD = """
            <xsd:schema xmlns:xsd="http://www.w3.org/2001/XMLSchema" targetNamespace="http://example.com/other"/>
            """;

    private final LightProjectDescriptor descriptor = new LightProjectDescriptor();

    private final ExtensionXmlSchemaProvider provider = new ExtensionXmlSchemaProvider();

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return descriptor;
    }

    public void testNotAvailableWithoutFacet() {
        XmlFile file = (XmlFile) myFixture.configureByText("user.xml", USER_XML);

        assertFalse(provider.isAvailable(file));
    }

    public void testAvailableForMidpointFileWithFacet() {
        addMidPointFacet();
        XmlFile file = (XmlFile) myFixture.configureByText("user.xml", USER_XML);

        assertTrue(provider.isAvailable(file));
    }

    public void testAvailableForXsdWithFacet() {
        addMidPointFacet();
        XmlFile file = (XmlFile) myFixture.configureByText("ext.xsd", XSD);

        assertTrue(provider.isAvailable(file));
    }

    public void testNotAvailableForOtherXmlWithFacet() {
        addMidPointFacet();
        XmlFile file = (XmlFile) myFixture.configureByText("pom.xml", POM_XML);

        assertFalse(provider.isAvailable(file));
    }

    public void testUnknownNamespaceWithoutEnvironmentAnswersNull() {
        addMidPointFacet();
        XmlFile file = (XmlFile) myFixture.configureByText("user.xml", USER_XML);

        assertNull(provider.getSchema("http://example.com/midpoint", null, file));
    }
}
