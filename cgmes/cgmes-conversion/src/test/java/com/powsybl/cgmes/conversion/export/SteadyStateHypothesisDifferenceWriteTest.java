/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.CgmesExport;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.Test;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisDifferenceWriteTest {

    private static CgmesObject terminal(boolean connected) {
        return CgmesObject.builder("Terminal", "GEN_T")
            .literal("ACDCTerminal.connected", String.valueOf(connected))
            .build();
    }

    private static String writeDifference(Network network, CgmesDifference difference, CgmesExportContext context, CgmesMetadataModel model)
            throws XMLStreamException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        SteadyStateHypothesisExport.writeDifference(network, difference, writer, context, model);
        writer.close();
        return os.toString(StandardCharsets.UTF_8);
    }

    // A difference model has the header of the given model in a dm:DifferenceModel element, then the reverse and the forward differences
    @Test
    void writeDifferenceModel() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.create();
        CgmesExportContext context = new CgmesExportContext(network)
            .setScenarioTime(ZonedDateTime.parse("2026-11-30T10:00:00Z"))
            .setModelCreated(ZonedDateTime.parse("2026-11-30T11:00:00Z"))
            .setModelDescription("Difference")
            .setModelVersion("2");
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
        model.setId("urn:uuid:difference");
        model.clearSupersedes();
        model.addSupersedes("urn:uuid:base-ssh");
        model.addDependentOn(List.of("urn:uuid:eq"));
        CgmesDifference difference = new CgmesDifference(List.of(new CgmesObjectChange(terminal(true), terminal(false))));

        assertEquals("""
            <?xml version="1.0" encoding="UTF-8"?>
            <rdf:RDF xmlns:entsoe="http://entsoe.eu/CIM/SchemaExtension/3/1#" xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:cim="http://iec.ch/TC57/2013/CIM-schema-cim16#" xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#" xmlns:dm="http://iec.ch/TC57/61970-552/DifferenceModel/1#">
                <dm:DifferenceModel rdf:about="urn:uuid:difference">
                    <md:Model.scenarioTime>2026-11-30T10:00:00Z</md:Model.scenarioTime>
                    <md:Model.created>2026-11-30T11:00:00Z</md:Model.created>
                    <md:Model.description>Difference</md:Model.description>
                    <md:Model.version>2</md:Model.version>
                    <md:Model.DependentOn rdf:resource="urn:uuid:eq"/>
                    <md:Model.Supersedes rdf:resource="urn:uuid:base-ssh"/>
                    <md:Model.profile>http://entsoe.eu/CIM/SteadyStateHypothesis/1/1</md:Model.profile>
                    <md:Model.modelingAuthoritySet>powsybl.org</md:Model.modelingAuthoritySet>
                    <dm:reverseDifferences rdf:parseType="Statements">
                        <rdf:Description rdf:about="#_GEN_T">
                            <cim:ACDCTerminal.connected>true</cim:ACDCTerminal.connected>
                        </rdf:Description>
                    </dm:reverseDifferences>
                    <dm:forwardDifferences rdf:parseType="Statements">
                        <rdf:Description rdf:about="#_GEN_T">
                            <cim:ACDCTerminal.connected>false</cim:ACDCTerminal.connected>
                        </rdf:Description>
                    </dm:forwardDifferences>
                </dm:DifferenceModel>
            </rdf:RDF>""", writeDifference(network, difference, context, model).replace("\r\n", "\n").strip());
    }

    // A receiver applies a difference only on the model that it supersedes, so a difference without a superseded model is not written
    @Test
    void differenceWithoutSupersededModelIsNotWritten() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.create();
        CgmesExportContext context = new CgmesExportContext(network);
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
        model.clearSupersedes();
        CgmesDifference difference = new CgmesDifference(List.of(new CgmesObjectChange(terminal(true), terminal(false))));
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        writer.flush();
        int xmlDeclarationSize = os.size();

        PowsyblException e = assertThrows(PowsyblException.class, () -> SteadyStateHypothesisExport.writeDifference(network, difference, writer, context, model));
        assertTrue(e.getMessage().contains("SSH difference export"));
        // The writer of the second stage obeys the same rule
        SteadyStateHypothesisWriter sshWriter = new SteadyStateHypothesisWriter(writer, context);
        assertThrows(PowsyblException.class, () -> sshWriter.writeDifference(network, model, difference));
        writer.flush();
        assertEquals(xmlDeclarationSize, os.size());
    }
}
