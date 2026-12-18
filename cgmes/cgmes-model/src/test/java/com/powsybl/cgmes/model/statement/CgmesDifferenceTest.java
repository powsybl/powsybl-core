/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import com.powsybl.cgmes.model.CgmesModelException;
import org.junit.jupiter.api.Test;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.StringWriter;
import java.util.List;

import static com.powsybl.cgmes.model.CgmesNamespace.DM_NAMESPACE;
import static com.powsybl.cgmes.model.CgmesNamespace.RDF_NAMESPACE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class CgmesDifferenceTest {

    private static final String CIM = "http://iec.ch/TC57/CIM100#";

    private static CgmesObject synchronousMachine(String p) {
        return CgmesObject.builder("SynchronousMachine", "gen1")
            .literal("RotatingMachine.p", p)
            .resource("SynchronousMachine.operatingMode", CIM + "SynchronousMachineOperatingMode.generator")
            .build();
    }

    private static CgmesObject terminal(boolean connected) {
        return CgmesObject.builder("Terminal", "t1")
            .literal("ACDCTerminal.connected", String.valueOf(connected))
            .build();
    }

    private static CgmesDifference difference() {
        return new CgmesDifference(List.of(
            new CgmesObjectChange(synchronousMachine("-90"), synchronousMachine("-100")),
            new CgmesObjectChange(terminal(true), terminal(false))));
    }

    @Test
    void changeNeedsTheSameSubjectAndClass() {
        CgmesObject otherSubject = CgmesObject.builder("SynchronousMachine", "gen2").build();
        CgmesObject otherClass = CgmesObject.builder("EnergyConsumer", "gen1").build();
        CgmesObject gen1 = synchronousMachine("-90");
        assertThrows(CgmesModelException.class, () -> new CgmesObjectChange(gen1, otherSubject));
        assertThrows(CgmesModelException.class, () -> new CgmesObjectChange(gen1, otherClass));
    }

    @Test
    void changeNeedsAnObject() {
        assertThrows(CgmesModelException.class, () -> new CgmesObjectChange(null, null));
    }

    // An addition and a removal contain the class statement: the receiver must create or delete the object
    @Test
    void additionAndRemoval() {
        CgmesObjectChange addition = CgmesObjectChange.addition(terminal(true));
        CgmesObjectChange removal = CgmesObjectChange.removal(terminal(false));
        CgmesObjectChange change = new CgmesObjectChange(terminal(true), terminal(false));

        assertTrue(addition.isAdditionOrRemoval());
        assertTrue(removal.isAdditionOrRemoval());
        assertFalse(change.isAdditionOrRemoval());
        assertEquals("t1", addition.subject());
        assertEquals("t1", removal.subject());
        assertEquals(List.of(), addition.reverseStatements());
        assertEquals(List.of(
                new CgmesStatement("t1", CgmesStatement.TYPE, "Terminal", true),
                new CgmesStatement("t1", "ACDCTerminal.connected", "true", false)),
            addition.forwardStatements());
        assertEquals(List.of(
                new CgmesStatement("t1", CgmesStatement.TYPE, "Terminal", true),
                new CgmesStatement("t1", "ACDCTerminal.connected", "false", false)),
            removal.reverseStatements());
        assertEquals(List.of(), removal.forwardStatements());
    }

    // A difference has only one change for each object, so that each container describes an object only once
    @Test
    void differenceNeedsOneChangeForEachSubject() {
        CgmesObjectChange change1 = new CgmesObjectChange(terminal(true), terminal(false));
        CgmesObjectChange change2 = new CgmesObjectChange(terminal(false), terminal(true));
        List<CgmesObjectChange> changes = List.of(change1, change2);
        assertThrows(CgmesModelException.class, () -> new CgmesDifference(changes));
    }

    // A difference has no class statement: the class of an object does not change
    @Test
    void statements() {
        CgmesDifference difference = difference();
        assertEquals(List.of(
                new CgmesStatement("gen1", "RotatingMachine.p", "-90", false),
                new CgmesStatement("gen1", "SynchronousMachine.operatingMode", CIM + "SynchronousMachineOperatingMode.generator", true),
                new CgmesStatement("t1", "ACDCTerminal.connected", "true", false)),
            difference.reverseStatements());
        assertEquals(List.of(
                new CgmesStatement("gen1", "RotatingMachine.p", "-100", false),
                new CgmesStatement("gen1", "SynchronousMachine.operatingMode", CIM + "SynchronousMachineOperatingMode.generator", true),
                new CgmesStatement("t1", "ACDCTerminal.connected", "false", false)),
            difference.forwardStatements());
    }

    @Test
    void emptyDifference() {
        CgmesDifference difference = new CgmesDifference(List.of());
        assertTrue(difference.reverseStatements().isEmpty());
        assertTrue(difference.forwardStatements().isEmpty());
    }

    // The containers of a difference model contain the objects as rdf:Description elements, without their class
    @Test
    void writeXml() throws XMLStreamException {
        StringWriter stringWriter = new StringWriter();
        XMLStreamWriter writer = XMLOutputFactory.newInstance().createXMLStreamWriter(stringWriter);
        writer.setPrefix("cim", CIM);
        writer.setPrefix("rdf", RDF_NAMESPACE);
        writer.setPrefix("dm", DM_NAMESPACE);
        new CgmesDifferenceXmlWriter(writer, CIM, subject -> "#_" + subject).write(difference());
        writer.close();
        assertEquals("<dm:reverseDifferences rdf:parseType=\"Statements\">"
                + "<rdf:Description rdf:about=\"#_gen1\">"
                + "<cim:RotatingMachine.p>-90</cim:RotatingMachine.p>"
                + "<cim:SynchronousMachine.operatingMode rdf:resource=\"" + CIM + "SynchronousMachineOperatingMode.generator\"/>"
                + "</rdf:Description>"
                + "<rdf:Description rdf:about=\"#_t1\">"
                + "<cim:ACDCTerminal.connected>true</cim:ACDCTerminal.connected>"
                + "</rdf:Description>"
                + "</dm:reverseDifferences>"
                + "<dm:forwardDifferences rdf:parseType=\"Statements\">"
                + "<rdf:Description rdf:about=\"#_gen1\">"
                + "<cim:RotatingMachine.p>-100</cim:RotatingMachine.p>"
                + "<cim:SynchronousMachine.operatingMode rdf:resource=\"" + CIM + "SynchronousMachineOperatingMode.generator\"/>"
                + "</rdf:Description>"
                + "<rdf:Description rdf:about=\"#_t1\">"
                + "<cim:ACDCTerminal.connected>false</cim:ACDCTerminal.connected>"
                + "</rdf:Description>"
                + "</dm:forwardDifferences>",
            stringWriter.toString());
    }

    // An added or removed object is an element of its class, only in the container of its side.
    // A property can have another namespace than the CIM namespace.
    @Test
    void writeAdditionAndRemoval() throws XMLStreamException {
        String eu = "http://iec.ch/TC57/CIM100-European#";
        CgmesObject limitType = CgmesObject.builder("OperationalLimitType", "olt1")
            .literal("IdentifiedObject.name", "TATL")
            .resource(eu, "OperationalLimitType.kind", eu + "LimitKind.tatl")
            .build();
        CgmesDifference difference = new CgmesDifference(List.of(
            CgmesObjectChange.addition(limitType),
            CgmesObjectChange.removal(terminal(true))));
        StringWriter stringWriter = new StringWriter();
        XMLStreamWriter writer = XMLOutputFactory.newInstance().createXMLStreamWriter(stringWriter);
        writer.setPrefix("cim", CIM);
        writer.setPrefix("eu", eu);
        writer.setPrefix("rdf", RDF_NAMESPACE);
        writer.setPrefix("dm", DM_NAMESPACE);
        new CgmesDifferenceXmlWriter(writer, CIM, subject -> "#_" + subject).write(difference);
        writer.close();
        assertEquals("<dm:reverseDifferences rdf:parseType=\"Statements\">"
                + "<cim:Terminal rdf:about=\"#_t1\">"
                + "<cim:ACDCTerminal.connected>true</cim:ACDCTerminal.connected>"
                + "</cim:Terminal>"
                + "</dm:reverseDifferences>"
                + "<dm:forwardDifferences rdf:parseType=\"Statements\">"
                + "<cim:OperationalLimitType rdf:about=\"#_olt1\">"
                + "<cim:IdentifiedObject.name>TATL</cim:IdentifiedObject.name>"
                + "<eu:OperationalLimitType.kind rdf:resource=\"" + eu + "LimitKind.tatl\"/>"
                + "</cim:OperationalLimitType>"
                + "</dm:forwardDifferences>",
            stringWriter.toString());
    }

    @Test
    void writeEmptyDifference() throws XMLStreamException {
        StringWriter stringWriter = new StringWriter();
        XMLStreamWriter writer = XMLOutputFactory.newInstance().createXMLStreamWriter(stringWriter);
        writer.setPrefix("rdf", RDF_NAMESPACE);
        writer.setPrefix("dm", DM_NAMESPACE);
        new CgmesDifferenceXmlWriter(writer, CIM, subject -> "#_" + subject).write(new CgmesDifference(List.of()));
        writer.close();
        assertEquals("<dm:reverseDifferences rdf:parseType=\"Statements\"></dm:reverseDifferences>"
                + "<dm:forwardDifferences rdf:parseType=\"Statements\"></dm:forwardDifferences>",
            stringWriter.toString());
    }
}
