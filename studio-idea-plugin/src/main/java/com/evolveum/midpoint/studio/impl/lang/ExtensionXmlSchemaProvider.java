package com.evolveum.midpoint.studio.impl.lang;

import com.evolveum.midpoint.studio.impl.cache.EnvironmentCacheManager;
import com.evolveum.midpoint.studio.impl.cache.ExtensionSchemaCache;
import com.evolveum.midpoint.studio.util.MidPointUtils;
import com.evolveum.midpoint.util.DOMUtil;
import com.intellij.openapi.module.Module;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.xml.XmlSchemaProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Serves extension schemas of the selected environment (schema files and schema objects) to IDEA's
 * XML support, so extension namespaces resolve and elements under extension complete.
 */
public class ExtensionXmlSchemaProvider extends XmlSchemaProvider {

    @Override
    public boolean isAvailable(@NotNull XmlFile file) {
        if (!MidPointUtils.hasMidPointFacet(file.getProject())) {
            return false;
        }

        if (MidPointUtils.isMidpointFile(file)) {
            return true;
        }

        // extension XSDs import each other
        XmlTag root = file.getRootTag();
        return root != null && DOMUtil.XSD_SCHEMA_ELEMENT.equals(MidPointUtils.createQName(root));
    }

    @Nullable
    @Override
    public XmlFile getSchema(@NotNull String url, @Nullable Module module, @NotNull PsiFile baseFile) {
        ExtensionSchemaCache cache = EnvironmentCacheManager.getCache(
                baseFile.getProject(), EnvironmentCacheManager.KEY_EXTENSION_SCHEMA);

        return cache.getSchema(url);
    }
}
