/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesMetadataModelImpl;
import com.powsybl.cgmes.model.CgmesModelException;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.CgmesNamespace;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.commons.exceptions.UncheckedXmlStreamException;
import com.powsybl.commons.xml.XmlUtil;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import static com.powsybl.cgmes.model.CgmesNamespace.DM_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.ENTSOE_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.EU_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.MD_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.RDF_NAMESPACE;
import static com.powsybl.commons.xml.XmlUtil.getXMLInputFactory;

/**
 * Read a CGMES difference model from RDF/XML into a {@link CgmesDifferenceModel}.
 * The reader keeps each value as it is written and resolves nothing in a network.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class CgmesDifferenceXmlReader {

    private static final String DIFFERENCE_MODEL = "DifferenceModel";
    private static final String REVERSE_DIFFERENCES = "reverseDifferences";
    private static final String FORWARD_DIFFERENCES = "forwardDifferences";
    private static final String PARSE_TYPE = "parseType";
    private static final String STATEMENTS = "Statements";
    private static final String RDF_DESCRIPTION = "Description";
    private static final String DATATYPE = "datatype";
    private static final String XML_NAMESPACE = "http://www.w3.org/XML/1998/namespace";
    private static final Set<String> RDF_MD_DM_NAMESPACES = Set.of(RDF_NAMESPACE, MD_NAMESPACE, DM_NAMESPACE);
    private static final Set<String> EXTENSION_NAMESPACES = Set.of(EU_NAMESPACE, ENTSOE_NAMESPACE);
    private static final String ONLY_CIM = "The reader reads only the classes of the CIM namespace";
    private static final String ONLY_CIM_AND_EXTENSIONS = "The reader reads only the properties of the CIM, eu and entsoe namespaces";

    private CgmesDifferenceXmlReader() {
    }

    /**
     * Read the difference model of the given stream. The caller closes the stream.
     * The subject of a statement is the {@code rdf:ID} of the object, or its {@code rdf:about} without the first {@code #}.
     * A property in the eu or entsoe namespace gives a statement with that namespace.
     *
     * @param is the RDF/XML stream of one {@code dm:DifferenceModel}
     * @return the header and the statements of the model
     * @throws CgmesModelException if the content is not a difference model of CIM classes, and of CIM, eu and entsoe properties,
     *                             that the reader supports
     * @throws UncheckedXmlStreamException if the XML is not well formed
     */
    public static CgmesDifferenceModel read(InputStream is) {
        Objects.requireNonNull(is);
        try {
            XMLStreamReader reader = getXMLInputFactory().createXMLStreamReader(is);
            try {
                return readDocument(reader);
            } finally {
                reader.close();
                XmlUtil.gcXmlInputFactory(getXMLInputFactory());
            }
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
    }

    /**
     * Tell if the file of the stream is a difference model: the first element in its {@code rdf:RDF} root is a {@code dm:DifferenceModel}.
     * Return false for a file that is not valid XML. The caller closes the stream.
     */
    public static boolean isDifferenceModel(InputStream is) {
        Objects.requireNonNull(is);
        try {
            XMLStreamReader reader = getXMLInputFactory().createXMLStreamReader(is);
            try {
                return nextStartElement(reader) && isElement(reader, RDF_NAMESPACE, CgmesNames.RDF)
                    && nextStartElement(reader) && isElement(reader, DM_NAMESPACE, DIFFERENCE_MODEL);
            } finally {
                reader.close();
                XmlUtil.gcXmlInputFactory(getXMLInputFactory());
            }
        } catch (XMLStreamException e) {
            return false;
        }
    }

    /**
     * Go to the next start element. Return false at an end element or at the end of the file.
     */
    private static boolean nextStartElement(XMLStreamReader reader) throws XMLStreamException {
        boolean startElement = false;
        boolean endElement = false;
        while (!startElement && !endElement && reader.hasNext()) {
            int event = reader.next();
            startElement = event == XMLStreamConstants.START_ELEMENT;
            endElement = event == XMLStreamConstants.END_ELEMENT;
        }
        return startElement;
    }

    private static CgmesDifferenceModel readDocument(XMLStreamReader reader) throws XMLStreamException {
        reader.nextTag();
        if (!isElement(reader, RDF_NAMESPACE, CgmesNames.RDF)) {
            throw new CgmesModelException("The root element of a difference model file must be rdf:RDF, not " + name(reader));
        }
        CgmesDifferenceModel model = null;
        while (nextChild(reader)) {
            if (!isElement(reader, DM_NAMESPACE, DIFFERENCE_MODEL)) {
                throw new CgmesModelException("A difference model file must contain only one dm:DifferenceModel. It contains " + name(reader));
            }
            if (model != null) {
                throw new CgmesModelException("A difference model file must contain only one dm:DifferenceModel. It contains more than one");
            }
            model = readModel(reader);
        }
        if (model == null) {
            throw new CgmesModelException("A difference model file must contain one dm:DifferenceModel. It contains none");
        }
        return model;
    }

    // The values of the header while the reader reads them. CgmesMetadataModel has no field for the scenario time and the creation time
    private static final class Header {
        private final String id;
        private ZonedDateTime scenarioTime;
        private ZonedDateTime created;
        private String description;
        private Integer version;
        private String modelingAuthoritySet;
        private final List<String> profiles = new ArrayList<>();
        private final List<String> dependentOn = new ArrayList<>();
        private final List<String> supersedes = new ArrayList<>();

        private Header(String id) {
            this.id = id;
        }
    }

    private static CgmesDifferenceModel readModel(XMLStreamReader reader) throws XMLStreamException {
        String id = reader.getAttributeValue(RDF_NAMESPACE, CgmesNames.ABOUT);
        if (id == null) {
            throw new CgmesModelException("The dm:DifferenceModel has no rdf:about");
        }
        Header header = new Header(id);
        List<CgmesStatement> reverse = null;
        List<CgmesStatement> forward = null;
        while (nextChild(reader)) {
            String namespace = reader.getNamespaceURI();
            String name = reader.getLocalName();
            if (MD_NAMESPACE.equals(namespace)) {
                readHeaderProperty(reader, header);
            } else if (DM_NAMESPACE.equals(namespace) && REVERSE_DIFFERENCES.equals(name)) {
                checkFirstContainer(reverse, name);
                reverse = readContainer(reader);
            } else if (DM_NAMESPACE.equals(namespace) && FORWARD_DIFFERENCES.equals(name)) {
                checkFirstContainer(forward, name);
                forward = readContainer(reader);
            } else {
                throw new CgmesModelException("The dm:DifferenceModel " + id + " contains " + name(reader) + ". The reader does not support it");
            }
        }
        if (header.version == null) {
            throw new CgmesModelException("The dm:DifferenceModel " + id + " has no md:Model.version");
        }
        return new CgmesDifferenceModel(metadataModel(header), header.scenarioTime, header.created,
            reverse != null ? reverse : List.of(), forward != null ? forward : List.of());
    }

    private static void checkFirstContainer(List<CgmesStatement> container, String name) {
        if (container != null) {
            throw new CgmesModelException("The dm:DifferenceModel contains more than one dm:" + name);
        }
    }

    private static void readHeaderProperty(XMLStreamReader reader, Header header) throws XMLStreamException {
        String name = name(reader);
        switch (reader.getLocalName()) {
            case CgmesNames.SCENARIO_TIME -> {
                checkFirstValue(header.scenarioTime, name, header);
                header.scenarioTime = parseDateTime(name, readLiteral(reader));
            }
            case CgmesNames.CREATED -> {
                checkFirstValue(header.created, name, header);
                header.created = parseDateTime(name, readLiteral(reader));
            }
            case CgmesNames.DESCRIPTION -> {
                checkFirstValue(header.description, name, header);
                header.description = readLiteral(reader);
            }
            case CgmesNames.VERSION -> {
                checkFirstValue(header.version, name, header);
                header.version = parseVersion(name, readLiteral(reader));
            }
            case CgmesNames.MODELING_AUTHORITY_SET -> {
                checkFirstValue(header.modelingAuthoritySet, name, header);
                header.modelingAuthoritySet = readLiteral(reader);
            }
            case CgmesNames.PROFILE -> header.profiles.add(readLiteral(reader));
            case CgmesNames.DEPENDENT_ON -> header.dependentOn.add(readResource(reader));
            case CgmesNames.SUPERSEDES -> header.supersedes.add(readResource(reader));
            default -> throw new CgmesModelException("The header of a dm:DifferenceModel contains " + name + ". The reader does not support it");
        }
    }

    private static void checkFirstValue(Object current, String name, Header header) {
        if (current != null) {
            throw new CgmesModelException("The dm:DifferenceModel " + header.id + " contains more than one " + name);
        }
    }

    private static ZonedDateTime parseDateTime(String name, String value) {
        try {
            // As the CGMES import, a date and time without a zone is in UTC
            TemporalAccessor dateTime = DateTimeFormatter.ISO_DATE_TIME.parseBest(value.trim(), ZonedDateTime::from, LocalDateTime::from);
            return dateTime instanceof ZonedDateTime zonedDateTime ? zonedDateTime : ZonedDateTime.of((LocalDateTime) dateTime, ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new CgmesModelException("The " + name + " of a difference model must be a date and time, not " + value);
        }
    }

    private static int parseVersion(String name, String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new CgmesModelException("The " + name + " of a difference model must be an integer, not " + value);
        }
    }

    private static CgmesMetadataModel metadataModel(Header header) {
        return new CgmesMetadataModelImpl(CgmesSubset.UNKNOWN, header.modelingAuthoritySet)
            .setId(header.id)
            .setDescription(header.description)
            .setVersion(header.version)
            .addProfiles(header.profiles)
            .addDependentOn(header.dependentOn)
            .addSupersedes(header.supersedes);
    }

    private static List<CgmesStatement> readContainer(XMLStreamReader reader) throws XMLStreamException {
        String parseType = reader.getAttributeValue(RDF_NAMESPACE, PARSE_TYPE);
        if (!STATEMENTS.equals(parseType)) {
            throw new CgmesModelException("The container " + name(reader) + " must have rdf:parseType=\"Statements\", not " + parseType);
        }
        List<CgmesStatement> statements = new ArrayList<>();
        while (nextChild(reader)) {
            readObject(reader, statements);
        }
        return statements;
    }

    private static void readObject(XMLStreamReader reader, List<CgmesStatement> statements) throws XMLStreamException {
        String subject = subject(reader);
        boolean description = isElement(reader, RDF_NAMESPACE, RDF_DESCRIPTION);
        if (!description && RDF_MD_DM_NAMESPACES.contains(reader.getNamespaceURI())) {
            throw new CgmesModelException("A container of a difference model contains " + name(reader) + ". The reader does not support it");
        }
        if (!description && !CgmesNamespace.isValid(reader.getNamespaceURI())) {
            throw new CgmesModelException("A container of a difference model contains the class " + name(reader) + ". " + ONLY_CIM);
        }
        checkAttributes(reader, "The object " + subject, CgmesNames.ID, CgmesNames.ABOUT);
        if (!description) {
            statements.add(new CgmesStatement(subject, CgmesStatement.TYPE, reader.getLocalName(), true));
        }
        while (nextChild(reader)) {
            readProperty(reader, subject, statements);
        }
    }

    private static String subject(XMLStreamReader reader) {
        String id = reader.getAttributeValue(RDF_NAMESPACE, CgmesNames.ID);
        String about = reader.getAttributeValue(RDF_NAMESPACE, CgmesNames.ABOUT);
        String subject = null;
        if (id != null && about == null) {
            subject = id;
        } else if (id == null && about != null) {
            subject = about.startsWith("#") ? about.substring(1) : about;
        }
        if (subject == null || subject.isEmpty()) {
            throw new CgmesModelException("The object " + name(reader)
                + " in a difference model must have either rdf:ID or rdf:about, with a value that is not empty");
        }
        return subject;
    }

    private static void readProperty(XMLStreamReader reader, String subject, List<CgmesStatement> statements) throws XMLStreamException {
        String predicate = reader.getLocalName();
        if (RDF_MD_DM_NAMESPACES.contains(reader.getNamespaceURI())) {
            throw new CgmesModelException("The object " + subject + " has the property " + name(reader)
                + ". A property of a difference model must not be in the rdf, md or dm namespace");
        }
        String namespace = EXTENSION_NAMESPACES.contains(reader.getNamespaceURI()) ? reader.getNamespaceURI() : null;
        if (namespace == null && !CgmesNamespace.isValid(reader.getNamespaceURI())) {
            throw new CgmesModelException("The object " + subject + " has the property " + name(reader) + ". " + ONLY_CIM_AND_EXTENSIONS);
        }
        if (reader.getAttributeValue(RDF_NAMESPACE, PARSE_TYPE) != null) {
            throw nestedObject(subject, predicate);
        }
        checkAttributes(reader, "The property " + predicate + " of the object " + subject, CgmesNames.RESOURCE, DATATYPE);
        String resource = reader.getAttributeValue(RDF_NAMESPACE, CgmesNames.RESOURCE);
        String text = readText(reader, () -> nestedObject(subject, predicate));
        if (resource == null) {
            statements.add(new CgmesStatement(subject, predicate, text, false, namespace));
        } else if (text.isBlank()) {
            statements.add(new CgmesStatement(subject, predicate, resource, true, namespace));
        } else {
            throw new CgmesModelException("The property " + predicate + " of the object " + subject + " has an rdf:resource and a value");
        }
    }

    /**
     * Refuse each attribute that is not one of the given rdf: attributes or an xml: attribute.
     */
    private static void checkAttributes(XMLStreamReader reader, String owner, String... rdfAttributes) {
        Set<String> allowed = Set.of(rdfAttributes);
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            String namespace = reader.getAttributeNamespace(i);
            String localName = reader.getAttributeLocalName(i);
            boolean known = XML_NAMESPACE.equals(namespace) || RDF_NAMESPACE.equals(namespace) && allowed.contains(localName);
            if (!known) {
                String prefix = reader.getAttributePrefix(i);
                String attribute = prefix == null || prefix.isEmpty() ? localName : prefix + ":" + localName;
                throw new CgmesModelException(owner + " has the attribute " + attribute + ". The reader does not support it");
            }
        }
    }

    private static CgmesModelException nestedObject(String subject, String predicate) {
        return new CgmesModelException("The property " + predicate + " of the object " + subject
            + " contains a nested object. A difference model must give each property as a literal or an rdf:resource");
    }

    private static String readLiteral(XMLStreamReader reader) throws XMLStreamException {
        String name = name(reader);
        return readText(reader, () -> new CgmesModelException("The element " + name + " of a difference model must contain only text"));
    }

    private static String readResource(XMLStreamReader reader) throws XMLStreamException {
        String name = name(reader);
        String resource = reader.getAttributeValue(RDF_NAMESPACE, CgmesNames.RESOURCE);
        Supplier<CgmesModelException> notEmpty = () -> new CgmesModelException("The element " + name + " of a difference model must be empty with an rdf:resource");
        String text = readText(reader, notEmpty);
        if (resource == null || !text.isBlank()) {
            throw notEmpty.get();
        }
        return resource;
    }

    /**
     * Read the text of the current element as it is written.
     */
    private static String readText(XMLStreamReader reader, Supplier<CgmesModelException> onElement) throws XMLStreamException {
        StringBuilder text = new StringBuilder();
        while (true) {
            int event = reader.next();
            switch (event) {
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE -> text.append(reader.getText());
                case XMLStreamConstants.START_ELEMENT -> throw onElement.get();
                case XMLStreamConstants.END_ELEMENT -> {
                    return text.toString();
                }
                default -> {
                    // comments and processing instructions are not part of the value
                }
            }
        }
    }

    /**
     * Go to the next child element. Return {@code false} at the end of the current element.
     */
    private static boolean nextChild(XMLStreamReader reader) throws XMLStreamException {
        while (true) {
            int event = reader.next();
            switch (event) {
                case XMLStreamConstants.START_ELEMENT -> {
                    return true;
                }
                case XMLStreamConstants.END_ELEMENT -> {
                    return false;
                }
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                    if (!reader.isWhiteSpace()) {
                        throw new CgmesModelException("A difference model contains the text '" + reader.getText().trim() + "' outside a property");
                    }
                }
                default -> {
                    // white space, comments and processing instructions
                }
            }
        }
    }

    /**
     * Get the name of the current element as it is written, for example {@code dm:preconditions}.
     */
    private static String name(XMLStreamReader reader) {
        String prefix = reader.getPrefix();
        return prefix == null || prefix.isEmpty() ? reader.getLocalName() : prefix + ":" + reader.getLocalName();
    }

    private static boolean isElement(XMLStreamReader reader, String namespace, String localName) {
        return namespace.equals(reader.getNamespaceURI()) && localName.equals(reader.getLocalName());
    }
}
