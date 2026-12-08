package com.evolveum.midpoint.studio.impl.lang;

import com.evolveum.midpoint.schema.SchemaConstantsGenerated;
import com.evolveum.midpoint.schema.constants.MidPointConstants;
import com.evolveum.midpoint.studio.util.MidPointUtils;
import com.evolveum.midpoint.util.DOMUtil;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ScriptExpressionEvaluatorType;
import com.evolveum.midpoint.xml.ns._public.model.scripting_3.ExecuteScriptActionExpressionType;
import com.intellij.lang.injection.MultiHostInjector;
import com.intellij.lang.injection.MultiHostRegistrar;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.plugins.groovy.GroovyLanguage;

import java.util.Collections;
import java.util.List;

/**
 * Created by Viliam Repan (lazyman).
 */
public class GroovyMultiHostInjector implements MultiHostInjector {

    @Override
    public void getLanguagesToInject(@NotNull MultiHostRegistrar registrar, @NotNull PsiElement context) {
        Project project = context.getProject();
        if (!MidPointUtils.hasMidPointFacet(project)) {
            return;
        }

        if (!(context instanceof XmlText)) {
            return;
        }

        XmlText text = (XmlText) context;
        XmlTag code = text.getParentTag();
        if (code == null || !MidPointUtils.isTagMatchingNameOrType(code, ScriptExpressionEvaluatorType.F_CODE, DOMUtil.XSD_STRING)) {
            return;
        }

        XmlTag script = code.getParentTag();
        if (!isParentScript(code)) {
            return;
        }

        String codeText = code.getValue().getText();
        if (codeText.trim().startsWith("$(")) {
            // currently we'll disable groovy completion if there's $() for property replacement
            return;
        }

        XmlTag language = MidPointUtils.findSubTag(script, ScriptExpressionEvaluatorType.F_LANGUAGE);
        if (language != null) {
            String languageText = language.getValue().getTrimmedText();
            if (!"groovy".equals(languageText)
                    && !MidPointConstants.EXPRESSION_LANGUAGE_GROOVY_URL.equals(languageText)) {
                return;
            }
        }

        registrar
                .startInjecting(GroovyLanguage.INSTANCE)
                .addPlace(null, null, (PsiLanguageInjectionHost) context, new TextRange(0, context.getTextLength()))
                .doneInjecting();
    }

    @NotNull
    @Override
    public List<? extends Class<? extends PsiElement>> elementsToInjectIn() {
        return Collections.singletonList(XmlText.class);
    }

    private boolean isParentScript(XmlTag code) {
        XmlTag parent = code.getParentTag();

        return MidPointUtils.isTagMatchingNameOrType(parent, ExecuteScriptActionExpressionType.F_SCRIPT, ScriptExpressionEvaluatorType.COMPLEX_TYPE)
                || MidPointUtils.isTagMatchingNameOrType(parent, SchemaConstantsGenerated.C_SCRIPT, ScriptExpressionEvaluatorType.COMPLEX_TYPE);
    }
}
