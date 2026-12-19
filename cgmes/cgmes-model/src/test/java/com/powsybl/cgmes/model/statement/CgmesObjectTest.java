/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.model.statement;

import org.junit.jupiter.api.Test;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.StringWriter;
import java.util.List;

import static com.powsybl.cgmes.model.CgmesNamespace.RDF_NAMESPACE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class CgmesObjectTest {

    private static final String CIM = "http://iec.ch/TC57/CIM100#";

    private static CgmesObject synchronousMachine() {
        return CgmesObject.builder("SynchronousMachine", "gen1")
            .literal("RotatingMachine.p", "-90")
            .resource("SynchronousMachine.operatingMode", CIM + "SynchronousMachineOperatingMode.generator")
            .build();
    }

    @Test
    void statements() {
        assertEquals(List.of(
                new CgmesStatement("gen1", CgmesStatement.TYPE, "SynchronousMachine", true),
                new CgmesStatement("gen1", "RotatingMachine.p", "-90", false),
                new CgmesStatement("gen1", "SynchronousMachine.operatingMode", CIM + "SynchronousMachineOperatingMode.generator", true)),
            synchronousMachine().statements());
    }

    @Test
    void writeXml() throws XMLStreamException {
        StringWriter stringWriter = new StringWriter();
        XMLStreamWriter writer = XMLOutputFactory.newInstance().createXMLStreamWriter(stringWriter);
        writer.setPrefix("cim", CIM);
        writer.setPrefix("rdf", RDF_NAMESPACE);
        new CgmesObjectXmlWriter(writer, CIM, subject -> "#_" + subject).write(synchronousMachine());
        writer.close();
        assertEquals("<cim:SynchronousMachine rdf:about=\"#_gen1\">"
                + "<cim:RotatingMachine.p>-90</cim:RotatingMachine.p>"
                + "<cim:SynchronousMachine.operatingMode rdf:resource=\"" + CIM + "SynchronousMachineOperatingMode.generator\"/>"
                + "</cim:SynchronousMachine>",
            stringWriter.toString());
    }

    // "-0" and "0" are the same xsd:float value: the old value of an event and the value after its undo can have the two signs of zero
    @Test
    void sameAsWithTheTwoSignsOfZero() {
        CgmesObject zero = CgmesObject.builder("EnergyConsumer", "load1").literal("EnergyConsumer.p", "0").build();
        CgmesObject negativeZero = CgmesObject.builder("EnergyConsumer", "load1").literal("EnergyConsumer.p", "-0").build();
        CgmesObject one = CgmesObject.builder("EnergyConsumer", "load1").literal("EnergyConsumer.p", "1").build();
        CgmesObject otherSubject = CgmesObject.builder("EnergyConsumer", "load2").literal("EnergyConsumer.p", "0").build();
        CgmesObject resource = CgmesObject.builder("EnergyConsumer", "load1").resource("EnergyConsumer.p", "0").build();

        assertTrue(zero.sameAs(negativeZero));
        assertTrue(negativeZero.sameAs(zero));
        assertTrue(synchronousMachine().sameAs(synchronousMachine()));
        assertFalse(zero.sameAs(one));
        assertFalse(zero.sameAs(otherSubject));
        assertFalse(zero.sameAs(resource));
        assertFalse(CgmesProperty.sameObject("-0", "-1"));
    }

    // The same predicate in another namespace is another property
    @Test
    void sameAsComparesTheNamespaces() {
        String eu = "http://iec.ch/TC57/CIM100-European#";
        CgmesObject cim = CgmesObject.builder("OperationalLimitType", "olt1").resource("OperationalLimitType.kind", eu + "LimitKind.tatl").build();
        CgmesObject euKind = CgmesObject.builder("OperationalLimitType", "olt1").resource(eu, "OperationalLimitType.kind", eu + "LimitKind.tatl").build();

        assertTrue(euKind.sameAs(euKind));
        assertFalse(cim.sameAs(euKind));
        assertEquals(eu, euKind.properties().get(0).namespace());
        assertNull(cim.properties().get(0).namespace());
    }

    // A statement keeps the namespace of its property
    @Test
    void statementsHaveTheNamespaces() {
        String eu = "http://iec.ch/TC57/CIM100-European#";
        CgmesObject limitType = CgmesObject.builder("OperationalLimitType", "olt1")
            .literal("IdentifiedObject.name", "TATL")
            .resource(eu, "OperationalLimitType.kind", eu + "LimitKind.tatl")
            .build();

        assertEquals(List.of(
            new CgmesStatement("olt1", CgmesStatement.TYPE, "OperationalLimitType", true),
            new CgmesStatement("olt1", "IdentifiedObject.name", "TATL", false),
            new CgmesStatement("olt1", "OperationalLimitType.kind", eu + "LimitKind.tatl", true, eu)), limitType.statements());
    }

    // Another tool can write the same number in another lexical form
    @Test
    void sameObjectComparesTheValueOfTwoNumbers() {
        assertTrue(CgmesProperty.sameObject("600", "600.0"));
        assertTrue(CgmesProperty.sameObject("0.001", "1e-3"));
        assertTrue(CgmesProperty.sameObject("+5", "5.0E0"));
        assertTrue(CgmesProperty.sameObject(".5", "0.5"));
        assertTrue(CgmesProperty.sameObject("true", "true"));
        assertFalse(CgmesProperty.sameObject("1e-12", "0"));
        assertFalse(CgmesProperty.sameObject("600", "600.1"));
        assertFalse(CgmesProperty.sameObject("true", "1"));
        assertFalse(CgmesProperty.sameObject("1f", "1"));
        assertFalse(CgmesProperty.sameObject("0x1p0", "1"));
        assertFalse(CgmesProperty.sameObject("NaN", "0"));
        assertTrue(CgmesProperty.sameObject("NaN", "NaN"));
    }
}
