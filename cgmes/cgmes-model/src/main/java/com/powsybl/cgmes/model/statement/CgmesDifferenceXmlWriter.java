/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import static com.powsybl.cgmes.model.CgmesNamespace.DM_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.RDF_NAMESPACE;

/**
 * Write a {@link CgmesDifference} in RDF/XML as the two containers of a difference model.
 * {@code dm:reverseDifferences} contains the objects before the changes. {@code dm:forwardDifferences} contains the objects after the changes.
 * The object of a change is an rdf:Description without its class.
 * The object of an addition or a removal is an element of its class, because the receiver must create or delete it.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class CgmesDifferenceXmlWriter {

    private static final String REVERSE_DIFFERENCES = "reverseDifferences";
    private static final String FORWARD_DIFFERENCES = "forwardDifferences";
    private static final String PARSE_TYPE = "parseType";
    private static final String STATEMENTS = "Statements";

    private final XMLStreamWriter writer;
    private final CgmesObjectXmlWriter objectWriter;

    /**
     * @param writer the XML writer
     * @param cimNamespace the CIM namespace of the predicates
     * @param toRdfAbout convert the subject of an object to its rdf:about reference
     */
    public CgmesDifferenceXmlWriter(XMLStreamWriter writer, String cimNamespace, UnaryOperator<String> toRdfAbout) {
        this.writer = Objects.requireNonNull(writer);
        this.objectWriter = new CgmesObjectXmlWriter(writer, cimNamespace, toRdfAbout);
    }

    /**
     * Write the two containers of the given difference.
     */
    public void write(CgmesDifference difference) throws XMLStreamException {
        writeContainer(REVERSE_DIFFERENCES, difference, CgmesObjectChange::reverse);
        writeContainer(FORWARD_DIFFERENCES, difference, CgmesObjectChange::forward);
    }

    private void writeContainer(String name, CgmesDifference difference, Function<CgmesObjectChange, CgmesObject> side) throws XMLStreamException {
        writer.writeStartElement(DM_NAMESPACE, name);
        writer.writeAttribute(RDF_NAMESPACE, PARSE_TYPE, STATEMENTS);
        for (CgmesObjectChange change : difference.changes()) {
            CgmesObject cgmesObject = side.apply(change);
            if (cgmesObject != null && change.isAdditionOrRemoval()) {
                objectWriter.write(cgmesObject);
            } else if (cgmesObject != null) {
                objectWriter.writeDescription(cgmesObject);
            }
        }
        writer.writeEndElement();
    }
}
