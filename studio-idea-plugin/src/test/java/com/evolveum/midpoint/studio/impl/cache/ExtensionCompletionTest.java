package com.evolveum.midpoint.studio.impl.cache;

import com.evolveum.midpoint.prism.PrismContext;
import com.evolveum.midpoint.prism.PrismObject;
import com.evolveum.midpoint.studio.StudioPlatformTestCase;
import com.evolveum.midpoint.studio.impl.StudioPrismContextService;
import com.evolveum.midpoint.xml.ns._public.common.common_3.SchemaType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.roots.ContentEntry;
import com.intellij.openapi.roots.ModifiableRootModel;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.ServiceContainerUtil;
import com.intellij.util.containers.ContainerUtil;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Completion inside the extension container of an object must offer the properties of the
 * extension schema of the selected environment, with the namespace prefix declared in the file.
 */
public class ExtensionCompletionTest extends StudioPlatformTestCase {

    private static final String EXT_NS = "http://example.com/midpoint";

    /**
     * Shape of a midPoint extension schema: properties are local elements of a complex type
     * bound to the object type through the a:extension annotation, no global elements.
     */
    private static final String EXT_XSD = """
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
                        <xsd:element name="countryCode" type="xsd:string" minOccurs="0"/>
                        <xsd:element name="country" type="xsd:string" minOccurs="0"/>
                    </xsd:sequence>
                </xsd:complexType>
            </xsd:schema>
            """.formatted(EXT_NS);

    private static final String SCHEMA_OBJECT_XML = """
            <schema xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3"
                    oid="00000000-0000-0000-0000-000000000abc">
                <name>ext</name>
                <definition>
            %s
                </definition>
            </schema>
            """;

    private static final String USER_XML = """
            <user xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3">
                <name>abaker</name>
                <extension xmlns:ext="%s">
                    <ext:<caret>
                </extension>
            </user>
            """.formatted(EXT_NS);

    /**
     * IDEA resolves the common-3 namespace through the midPoint schema jars on the project
     * classpath (XmlSchemaCacheService), without them it derives descriptors from the document
     * itself and completion does not reflect the IDE.
     */
    private final LightProjectDescriptor descriptor = new LightProjectDescriptor() {

        @Override
        public void configureModule(@NotNull Module module, @NotNull ModifiableRootModel model, @NotNull ContentEntry contentEntry) {
            super.configureModule(module, model, contentEntry);

            ClassLoader loader = ObjectType.class.getClassLoader();
            Set<String> roots = new LinkedHashSet<>();
            for (String resource : List.of(
                    "xml/ns/public/common/common-3.xsd",
                    "xml/ns/public/types-3.xsd",
                    "xml/ns/public/annotation-3.xsd",
                    "xml/ns/public/query-3.xsd")) {
                String root = PathManager.getResourceRoot(loader, resource);
                assertNotNull(resource, root);
                roots.add(root);
            }

            int i = 0;
            for (String root : roots) {
                File file = new File(root);
                PsiTestUtil.addLibrary(model, "midpoint-schema-" + i++, file.getParent(), file.getName());
            }
        }
    };

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return descriptor;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();

        addMidPointFacet();
    }

    private void seed(String xsd) {
        ExtensionSchemaCache seeded = new ExtensionSchemaCache(getProject()) {

            @Override
            protected Collection<SchemaType> loadSchemaObjects() {
                return List.of(schemaObject(xsd));
            }
        };
        seeded.reload();

        EnvironmentCacheManager manager = new EnvironmentCacheManager(getProject()) {

            @Override
            public <C extends Cache> C getCache(EnvironmentCacheManager.CacheKey<C> cache) {
                if (cache == EnvironmentCacheManager.KEY_EXTENSION_SCHEMA) {
                    return (C) seeded;
                }
                return super.getCache(cache);
            }
        };
        ServiceContainerUtil.replaceService(getProject(), EnvironmentCacheManager.class, manager, getTestRootDisposable());
    }

    public void testExtensionPropertiesOffered() {
        seed(EXT_XSD);
        myFixture.configureByText("user.xml", USER_XML);

        myFixture.completeBasic();

        List<String> items = myFixture.getLookupElementStrings();
        assertNotNull("completion offered nothing", items);
        assertTrue(items.toString(), items.contains("countryCode"));
        assertTrue(items.toString(), items.contains("country"));
    }

    public void testCompletedPropertyKeepsPrefix() {
        seed(EXT_XSD);
        myFixture.configureByText("user.xml", USER_XML);

        myFixture.completeBasic();
        LookupElement countryCode = ContainerUtil.find(myFixture.getLookupElements(), e -> "countryCode".equals(e.getLookupString()));
        assertNotNull("countryCode not offered", countryCode);
        myFixture.getLookup().setCurrentItem(countryCode);
        myFixture.finishLookup(Lookup.NORMAL_SELECT_CHAR);

        assertTrue(myFixture.getEditor().getDocument().getText(), myFixture.getEditor().getDocument().getText().contains("<ext:countryCode"));
    }


    private static SchemaType schemaObject(String xsd) {
        try {
            PrismContext prismContext = StudioPrismContextService.getDefaultPrismContext();
            PrismObject<SchemaType> object = prismContext.parserFor(SCHEMA_OBJECT_XML.formatted(xsd)).parse();
            return object.asObjectable();
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }
}
