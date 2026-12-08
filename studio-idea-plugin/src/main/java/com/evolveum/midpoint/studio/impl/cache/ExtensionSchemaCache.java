package com.evolveum.midpoint.studio.impl.cache;

import com.evolveum.midpoint.schema.SchemaConstantsGenerated;
import com.evolveum.midpoint.studio.impl.Environment;
import com.evolveum.midpoint.studio.impl.MidPointClient;
import com.evolveum.midpoint.util.DOMUtil;
import com.evolveum.midpoint.xml.ns._public.common.common_3.SchemaFileType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.SchemaType;
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.xml.XmlFile;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Extension schemas of the selected environment keyed by target namespace. Two sources: XSD files
 * served by the server from the midPoint home schema directory and schema objects stored in the
 * repository. Serves them as XSD PSI files to IDEA's XML support and as XSD text to the project
 * prism context.
 */
public class ExtensionSchemaCache extends Cache {

    private static final Logger LOG = Logger.getInstance(ExtensionSchemaCache.class);

    private static final QName XSD_ELEMENT = xsd("element");

    private static final QName XSD_COMPLEX_TYPE = xsd("complexType");

    private static final QName XSD_ANNOTATION = xsd("annotation");

    private static final QName XSD_APPINFO = xsd("appinfo");

    private static final QName XSD_SEQUENCE = xsd("sequence");

    private static final QName XSD_CHOICE = xsd("choice");

    private static final QName XSD_ALL = xsd("all");

    private static final QName A_EXTENSION = new QName(SchemaConstantsGenerated.NS_ANNOTATION, "extension");

    private record Schema(String xsd, XmlFile file) {
    }

    private static QName xsd(String name) {
        return new QName(XMLConstants.W3C_XML_SCHEMA_NS_URI, name);
    }

    /**
     * Replaced as a whole by a reload, never mutated, so readers need no lock.
     */
    private volatile Map<String, Schema> cache = new HashMap<>();

    public ExtensionSchemaCache(@NotNull Project project) {
        super(project);
    }

    @Override
    synchronized void clear() {
        cache = new HashMap<>();
    }

    @Override
    synchronized void reload() {
        LOG.info("Reloading cache");

        Map<String, Schema> loaded = new HashMap<>();

        loadSchemaFiles().forEach((file, xsd) -> put(loaded, file.getNamespace(), file.getFileName(), xsd));

        for (SchemaType object : loadSchemaObjects()) {
            Element element = object.getDefinition() != null ? object.getDefinition().getSchema() : null;
            if (element == null) {
                continue;
            }

            // prefixes declared on the object above xsd:schema and used only in attribute values
            // (a:extension ref) would be lost by serialization
            DOMUtil.fixNamespaceDeclarations(element);

            String namespace = element.getAttribute("targetNamespace");
            String name = object.getOid() != null ? object.getOid() : String.valueOf(object.getName());
            put(loaded, namespace, "schema-" + name + ".xsd", DOMUtil.serializeDOMToString(element));
        }

        cache = loaded;
        markReloaded();

        LOG.info("Reload finished, " + cache.size() + " objects in cache");
    }

    private void put(Map<String, Schema> target, String namespace, String fileName, String xsd) {
        if (StringUtils.isBlank(namespace) || StringUtils.isBlank(xsd)) {
            return;
        }

        String forIdea;
        try {
            forIdea = declareExtensionPropertiesGlobally(xsd);
        } catch (Exception ex) {
            LOG.warn("Couldn't prepare extension schema " + fileName + " for IDEA, serving it as is", ex);
            forIdea = xsd;
        }

        target.put(namespace, new Schema(xsd, createXmlFile(fileName, forIdea)));
    }

    /**
     * IDEA offers only global elements inside the extension container (xsd:any in ExtensionType),
     * midPoint extension schemas declare properties as local elements of a complex type bound to
     * the object type through a:extension. Copies those elements to global ones for IDEA, the
     * prism context keeps the original text.
     */
    static String declareExtensionPropertiesGlobally(String xsd) {
        Document document = DOMUtil.parseDocument(xsd);
        Element schema = document.getDocumentElement();

        Set<String> declared = DOMUtil.getChildElements(schema, XSD_ELEMENT).stream()
                .map(e -> e.getAttribute("name"))
                .collect(Collectors.toCollection(HashSet::new));

        for (Element complexType : DOMUtil.getChildElements(schema, XSD_COMPLEX_TYPE)) {
            if (!isExtensionType(complexType)) {
                continue;
            }

            for (Element element : localElements(complexType)) {
                String name = element.getAttribute("name");
                if (StringUtils.isBlank(name) || !declared.add(name)) {
                    continue;
                }

                Element global = (Element) element.cloneNode(true);
                global.removeAttribute("minOccurs");
                global.removeAttribute("maxOccurs");
                schema.appendChild(global);
            }
        }

        return DOMUtil.serializeDOMToString(document);
    }

    private static boolean isExtensionType(Element complexType) {
        Element annotation = DOMUtil.getChildElement(complexType, XSD_ANNOTATION);
        Element appinfo = annotation != null ? DOMUtil.getChildElement(annotation, XSD_APPINFO) : null;
        return appinfo != null && DOMUtil.getChildElement(appinfo, A_EXTENSION) != null;
    }

    private static List<Element> localElements(Element complexType) {
        for (QName compositor : List.of(XSD_SEQUENCE, XSD_CHOICE, XSD_ALL)) {
            Element group = DOMUtil.getChildElement(complexType, compositor);
            if (group != null) {
                return DOMUtil.getChildElements(group, XSD_ELEMENT);
            }
        }
        return List.of();
    }

    /**
     * Fetches the XSD files the server serves. Overridden in tests to supply schemas without a server.
     */
    protected Map<SchemaFileType, String> loadSchemaFiles() {
        Environment env = getEnvironment();
        if (env == null) {
            return Map.of();
        }

        MidPointClient client = new MidPointClient(getProject(), env, true, true);
        Map<SchemaFileType, String> schemas = client.getExtensionSchemas();

        return schemas != null ? schemas : Map.of();
    }

    /**
     * Schema objects of the environment, already loaded by the schema object cache which reloads
     * before this one. Overridden in tests.
     */
    protected Collection<SchemaType> loadSchemaObjects() {
        if (getEnvironment() == null) {
            return List.of();
        }

        ObjectCache<SchemaType> objects = EnvironmentCacheManager.getCache(getProject(), EnvironmentCacheManager.KEY_SCHEMA);
        return objects.list();
    }

    private XmlFile createXmlFile(String name, String content) {
        return ApplicationManager.getApplication().runReadAction(
                (Computable<XmlFile>) () -> (XmlFile) PsiFileFactory.getInstance(getProject())
                        .createFileFromText(name, XMLLanguage.INSTANCE, content));
    }

    /**
     * XSD text by namespace, for the prism context.
     */
    public Map<String, String> getSchemaSources() {
        return Collections.unmodifiableMap(cache.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().xsd())));
    }

    /**
     * XSD file for the namespace, for IDEA's XML support. Null when the namespace is not an
     * extension schema of the selected environment.
     */
    public XmlFile getSchema(String namespace) {
        if (namespace == null) {
            return null;
        }

        refreshIfStale();

        Schema schema = cache.get(namespace);
        return schema != null ? schema.file() : null;
    }
}
