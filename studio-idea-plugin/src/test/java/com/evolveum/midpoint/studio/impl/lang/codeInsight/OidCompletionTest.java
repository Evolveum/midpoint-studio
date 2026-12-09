package com.evolveum.midpoint.studio.impl.lang.codeInsight;

import com.evolveum.midpoint.studio.StudioPlatformTestCase;
import com.intellij.testFramework.LightProjectDescriptor;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Completion in the oid attribute of an object element offers only a generated random OID.
 */
public class OidCompletionTest extends StudioPlatformTestCase {

    private static final Pattern UUID_PATTERN =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final LightProjectDescriptor descriptor = new LightProjectDescriptor();

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return descriptor;
    }

    public void testEmptyOidOffersRandomOid() {
        assertRandomOidOffered("""
                <user xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3" oid="<caret>">
                    <name>u</name>
                </user>
                """);
    }

    public void testEmptyOidInObjectsWrapperOffersRandomOid() {
        assertRandomOidOffered("""
                <objects xmlns="http://midpoint.evolveum.com/xml/ns/public/common/common-3">
                    <user oid="<caret>">
                        <name>u</name>
                    </user>
                </objects>
                """);
    }

    private void assertRandomOidOffered(String xml) {
        addMidPointFacet();
        myFixture.configureByText("user.xml", xml);

        myFixture.completeBasic();

        // the random OID is the only variant, so it is inserted right away and no lookup is shown
        List<String> lookups = myFixture.getLookupElementStrings();
        assertNull("Unexpected variants in oid attribute: " + lookups, lookups);
        assertTrue(UUID_PATTERN.matcher(myFixture.getEditor().getDocument().getText()).find());
    }
}
