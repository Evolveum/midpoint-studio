package com.evolveum.midpoint.studio.impl.lang.prism.validator;

import com.evolveum.concepts.ValidationLog;
import com.evolveum.midpoint.prism.ItemDefinition;
import com.evolveum.midpoint.prism.ParsingContext;
import com.evolveum.midpoint.prism.PrismContext;
import com.evolveum.midpoint.prism.PrismParser;
import com.evolveum.midpoint.prism.xnode.RootXNode;
import com.evolveum.midpoint.studio.impl.StudioPrismContextService;
import com.evolveum.midpoint.studio.impl.lang.prism.PrismIntentionAction;
import com.evolveum.midpoint.studio.util.MidPointUtils;
import com.evolveum.midpoint.studio.util.PsiUtils;
import com.intellij.json.JsonLanguage;
import com.intellij.lang.Language;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.ExternalAnnotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.yaml.YAMLLanguage;

import java.util.List;

public class PrismExternalAnnotator
        extends ExternalAnnotator<PrismExternalAnnotator.PrismAnnotationInfo, List<ValidationLog>> {

    /**
     * Set on a virtual file that holds only a serialized item (not a whole object), e.g. value
     * shown in diff view. Such text is validated as an item of this definition.
     */
    public static final Key<ItemDefinition<?>> FRAGMENT_DEFINITION = Key.create("midpoint.prism.fragment.definition");

    public record PrismAnnotationInfo(
            Project project,
            PrismContext prismContext,
            Language language,
            List<String> texts,
            ItemDefinition<?> fragmentDefinition
    ) {
    }

    @Override
    public @Nullable PrismAnnotationInfo collectInformation(
            @NotNull PsiFile file,
            @NotNull Editor editor,
            boolean hasErrors) {

        if (!MidPointUtils.hasMidPointFacet(file.getProject())) {
            return null;
        }

        if (!MidPointUtils.isMidpointFile(file)) {
            return null;
        }

        PrismContext prismContext =
                StudioPrismContextService.getPrismContext(file.getProject());

        VirtualFile virtualFile = file.getOriginalFile().getVirtualFile();
        ItemDefinition<?> fragmentDefinition = virtualFile != null ? virtualFile.getUserData(FRAGMENT_DEFINITION) : null;

        return new PrismAnnotationInfo(
                file.getProject(),
                prismContext,
                file.getLanguage(),
                getTexts(file, editor.getDocument().getText(), fragmentDefinition),
                fragmentDefinition
        );
    }

    /**
     * Fragment of multi-value item contains more root tags, which is not well-formed XML.
     * Each root tag gets its own text with the rest blanked, so that positions stay the same.
     */
    private List<String> getTexts(PsiFile file, String text, ItemDefinition<?> fragmentDefinition) {
        if (fragmentDefinition == null || !(file instanceof XmlFile xmlFile) || xmlFile.getDocument() == null) {
            return List.of(text);
        }

        List<XmlTag> roots = PsiTreeUtil.getChildrenOfTypeAsList(xmlFile.getDocument(), XmlTag.class);
        if (roots.size() < 2) {
            return List.of(text);
        }

        return roots.stream()
                .map(root -> blankOutside(text, root.getTextRange()))
                .toList();
    }

    private String blankOutside(String text, TextRange range) {
        StringBuilder sb = new StringBuilder(text);
        for (int i = 0; i < sb.length(); i++) {
            if (!range.contains(i) && !Character.isWhitespace(sb.charAt(i))) {
                sb.setCharAt(i, ' ');
            }
        }

        return sb.toString();
    }

    /**
     * Runs on a platform thread with no project bound. Prism resolves definitions through the
     * static PrismContext.get() during the parse, so the project is bound around it.
     */
    @Override
    public @Nullable List<ValidationLog> doAnnotate(
            PrismAnnotationInfo info) {

        Project project = info.project();
        if (project.isDisposed()) {
            return null;
        }

        return StudioPrismContextService.runSupplierWithProject(project, () -> annotate(info));
    }

    private List<ValidationLog> annotate(PrismAnnotationInfo info) {
        var parsingCtx = info.prismContext()
                .createParsingContextForCompatibilityMode()
                .validation();

        for (String text : info.texts()) {
            annotate(info, text, parsingCtx);
        }

        return parsingCtx.getWarnings();
    }

    private void annotate(PrismAnnotationInfo info, String text, ParsingContext parsingCtx) {
        try {
            RootXNode root = info.prismContext()
                    .parserFor(text)
                    .language(getPrismLanguage(info.language()))
                    .context(parsingCtx)
                    .parseToXNode();

            PrismParser parser = info.prismContext()
                    .parserFor(root)
                    .context(parsingCtx);

            if (info.fragmentDefinition() != null) {
                parser.definition(info.fragmentDefinition()).parseItem();
            } else {
                parser.parse();
            }

        } catch (Exception ignore) {
            // TODO: decide whether parser exceptions should also be reported
        }
    }

    @Override
    public void apply(
            @NotNull PsiFile file,
            List<ValidationLog> annotationResult,
            @NotNull AnnotationHolder holder) {

        if (annotationResult == null) {
            return;
        }

        Language language = file.getLanguage();

        for (ValidationLog log : annotationResult) {

            PsiElement positionElement = null;

            if (log.location() != null) {
                int line = log.location().getLine();
                int column = log.location().getChar();

                var elementAtLineColumn =
                        PsiUtils.getElementAtLineColumn(
                                file,
                                line,
                                column
                        );

                if (language.isKindOf(XMLLanguage.INSTANCE)) {
                    positionElement =
                            PsiUtils.findXmlTagParent(elementAtLineColumn);

                } else if (language.isKindOf(JsonLanguage.INSTANCE)) {
                    positionElement =
                            PsiUtils.findJsonParent(elementAtLineColumn);

                } else if (language.isKindOf(YAMLLanguage.INSTANCE)) {
                    positionElement =
                            PsiUtils.findYamlKeyValueParent(elementAtLineColumn);
                }
            }

            HighlightSeverity severity = switch (log.validationLogType()) {
                case ERROR -> HighlightSeverity.ERROR;
                case WARNING -> HighlightSeverity.WARNING;
                default -> HighlightSeverity.ERROR;
            };

            if (positionElement != null) {
                holder.newAnnotation(
                                severity,
                                log.message()
                        )
                        .range(positionElement)
                        .withFix(new PrismIntentionAction(log))
                        .create();
            }
        }
    }

    private String getPrismLanguage(Language language) {
        if (language.isKindOf(XMLLanguage.INSTANCE)) {
            return XMLLanguage.INSTANCE.getID().toLowerCase();
        }

        if (language.isKindOf(JsonLanguage.INSTANCE)) {
            return JsonLanguage.INSTANCE.getID().toLowerCase();
        }

        if (language.isKindOf(YAMLLanguage.INSTANCE)) {
            return YAMLLanguage.INSTANCE.getID().toLowerCase();
        }

        throw new IllegalArgumentException(
                "Unsupported language: " + language
        );
    }
}