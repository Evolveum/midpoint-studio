package com.evolveum.midpoint.studio.impl.lang.prism.validator;

import com.evolveum.concepts.ValidationLog;
import com.evolveum.midpoint.prism.ItemDefinition;
import com.evolveum.midpoint.prism.PrismContext;
import com.evolveum.midpoint.prism.path.ItemPath;
import com.evolveum.midpoint.xml.ns._public.common.common_3.DeploymentInformationType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ResourceAttributeDefinitionType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ResourceObjectTypeDefinitionType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ResourceType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.SchemaHandlingType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.SystemConfigurationType;
import com.evolveum.midpoint.studio.StudioPlatformTestCase;
import com.evolveum.midpoint.studio.impl.StudioPrismContextService;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * The external annotator is registered for every XML, JSON and YAML file in every project.
 * It must not touch the project prism context in a project without the MidPoint facet or
 * for a file that is not a midPoint object file.
 *
 * Each test gets its own light project (fresh descriptor instance), so "service not created"
 * is a meaningful assertion regardless of test order.
 */
public class PrismExternalAnnotatorTest extends StudioPlatformTestCase {

    private static final String POM_XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>example</artifactId>
                <version>1.0</version>
            </project>
            """;

    private static final String USER_XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <user xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3"
                  oid="00000000-0000-0000-0000-000000000002">
                <name>administrator</name>
            </user>
            """;

    private static final String HEADER_COLOR_XML = """
            <headerColor xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3">darkcyan</headerColor>
            """;

    private static final String INBOUND_XML = """
            <inbound xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3"
                     xmlns:c="http://midpoint.evolveum.com/xml/ns/public/common/common-3">
                <name>locality-into-locality</name>
                <lifecycleState>archived</lifecycleState>
                <strength>strong</strength>
                <target>
                    <path>c:locality</path>
                </target>
            </inbound>
            """;

    private static final String INBOUND_UNKNOWN_ITEM_XML = """
            <inbound xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3">
                <name>locality-into-locality</name>
                <nonsense>value</nonsense>
            </inbound>
            """;

    private static final ItemPath HEADER_COLOR_PATH = ItemPath.create(
            SystemConfigurationType.F_DEPLOYMENT_INFORMATION, DeploymentInformationType.F_HEADER_COLOR);

    private static final ItemPath INBOUND_PATH = ItemPath.create(
            ResourceType.F_SCHEMA_HANDLING, SchemaHandlingType.F_OBJECT_TYPE,
            ResourceObjectTypeDefinitionType.F_ATTRIBUTE, ResourceAttributeDefinitionType.F_INBOUND);

    private final LightProjectDescriptor descriptor = new LightProjectDescriptor();

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return descriptor;
    }

    public void testMidpointXmlWithoutFacetIsSkipped() {
        PsiFile file = myFixture.configureByText("administrator.xml", USER_XML);

        assertNull(collectInformation(file));
        assertNull("project without facet must not build project prism context",
                getProject().getServiceIfCreated(StudioPrismContextService.class));
    }

    public void testNonMidpointXmlWithFacetIsSkipped() {
        addMidPointFacet();
        PsiFile file = myFixture.configureByText("pom.xml", POM_XML);

        assertNull(collectInformation(file));
    }

    public void testMidpointXmlWithFacetIsCollected() {
        addMidPointFacet();
        PsiFile file = myFixture.configureByText("administrator.xml", USER_XML);

        assertNotNull(collectInformation(file));
    }

    /**
     * doAnnotate runs on a platform thread that has no project bound. Prism internals resolve
     * type classes through the static PrismContext.get() during the parse, which must reach
     * the project context instead of falling back to the default one.
     */
    public void testDoAnnotateBindsProjectContext() {
        addMidPointFacet();
        PsiFile file = myFixture.configureByText("administrator.xml", USER_XML);
        PrismExternalAnnotator.PrismAnnotationInfo info = collectInformation(file);
        assertNotNull(info);

        StudioPrismContextService.resetDefaultContextFallbackCount();

        List<ValidationLog> result = new PrismExternalAnnotator().doAnnotate(info);

        assertNotNull(result);
        assertEquals("parse fell back to the default prism context",
                0, StudioPrismContextService.getDefaultContextFallbackCount());
    }

    /**
     * Issue 13336: diff view shows single serialized item, which is not an object.
     */
    public void testPropertyFragmentWithoutDefinitionIsParsedAsObject() {
        addMidPointFacet();

        assertFalse(annotateFragment(HEADER_COLOR_XML, null, null).isEmpty());
    }

    public void testPropertyFragmentWithDefinition() {
        addMidPointFacet();

        assertEmpty(annotateFragment(HEADER_COLOR_XML, SystemConfigurationType.class, HEADER_COLOR_PATH));
    }

    public void testContainerFragmentWithDefinition() {
        addMidPointFacet();

        assertEmpty(annotateFragment(INBOUND_XML, ResourceType.class, INBOUND_PATH));
    }

    public void testContainerFragmentWithDefinitionIsStillValidated() {
        addMidPointFacet();

        List<ValidationLog> result = annotateFragment(INBOUND_UNKNOWN_ITEM_XML, ResourceType.class, INBOUND_PATH);

        assertEquals(result.toString(), 1, result.size());
        assertTrue(result.toString(), result.get(0).message().contains("nonsense"));
    }

    /**
     * Diff view serializes values of multi-value item one after another, without wrapper element.
     */
    public void testMultiValueFragmentWithDefinition() {
        addMidPointFacet();

        assertEmpty(annotateFragment(INBOUND_XML + INBOUND_XML, ResourceType.class, INBOUND_PATH));
    }

    public void testMultiValueFragmentWithUnknownItem() {
        addMidPointFacet();

        List<ValidationLog> result = annotateFragment(
                INBOUND_XML + INBOUND_UNKNOWN_ITEM_XML, ResourceType.class, INBOUND_PATH);

        assertEquals(result.toString(), 1, result.size());
        assertTrue(result.toString(), result.get(0).message().contains("nonsense"));
        // position must point into the second value
        assertEquals(result.toString(), 12, result.get(0).location().getLine());
    }

    private List<ValidationLog> annotateFragment(String text, Class<?> objectType, ItemPath path) {
        PsiFile file = myFixture.configureByText("fragment.xml", text);

        if (objectType != null) {
            PrismContext prismContext = StudioPrismContextService.getPrismContext(getProject());
            ItemDefinition<?> definition = prismContext.getSchemaRegistry()
                    .findContainerDefinitionByCompileTimeClass((Class) objectType)
                    .findItemDefinition(path);
            assertNotNull(definition);

            file.getVirtualFile().putUserData(PrismExternalAnnotator.FRAGMENT_DEFINITION, definition);
        }

        PrismExternalAnnotator.PrismAnnotationInfo info = collectInformation(file);
        assertNotNull(info);

        List<ValidationLog> result = new PrismExternalAnnotator().doAnnotate(info);
        assertNotNull(result);

        return result;
    }

    private PrismExternalAnnotator.PrismAnnotationInfo collectInformation(PsiFile file) {
        return new PrismExternalAnnotator().collectInformation(file, myFixture.getEditor(), false);
    }
}
