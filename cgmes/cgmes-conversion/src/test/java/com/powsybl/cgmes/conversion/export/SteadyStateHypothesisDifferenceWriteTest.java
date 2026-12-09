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
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.extensions.ActivePowerControlAdder;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.Test;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisDifferenceWriteTest {

    private static String write(Network network, CgmesExportContext context, CgmesMetadataModel model) throws XMLStreamException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        SteadyStateHypothesisExport.write(network, writer, context, model);
        writer.close();
        return os.toString(StandardCharsets.UTF_8);
    }

    // With the events of a difference, write writes a difference model: the header of the given model in a dm:DifferenceModel element,
    // then the reverse and the forward differences of the changed objects
    @Test
    void writeDifferenceModel() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.create();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        network.getLoad("LOAD").setP0(610);
        CgmesExportContext context = new CgmesExportContext(network)
            .setSshDifferenceEvents(recorder.getEvents(), SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL)
            .setScenarioTime(ZonedDateTime.parse("2026-11-30T10:00:00Z"))
            .setModelCreated(ZonedDateTime.parse("2026-11-30T11:00:00Z"))
            .setModelDescription("Difference")
            .setModelVersion("2");
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
        model.setId("urn:uuid:difference");
        model.clearSupersedes();
        model.addSupersedes("urn:uuid:base-ssh");
        model.addDependentOn(List.of("urn:uuid:eq"));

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
                        <rdf:Description rdf:about="#_LOAD">
                            <cim:EnergyConsumer.p>600</cim:EnergyConsumer.p>
                            <cim:EnergyConsumer.q>200</cim:EnergyConsumer.q>
                        </rdf:Description>
                    </dm:reverseDifferences>
                    <dm:forwardDifferences rdf:parseType="Statements">
                        <rdf:Description rdf:about="#_LOAD">
                            <cim:EnergyConsumer.p>610</cim:EnergyConsumer.p>
                            <cim:EnergyConsumer.q>200</cim:EnergyConsumer.q>
                        </rdf:Description>
                    </dm:forwardDifferences>
                </dm:DifferenceModel>
            </rdf:RDF>""", write(network, context, model).replace("\r\n", "\n").strip());
    }

    // The second stage writes the difference of the first stage as the same file, or a part of it
    @Test
    void writerWritesTheExportedDifferenceAsTheSameFile() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.create();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        network.getLoad("LOAD").setP0(610);
        network.getGenerator("GEN").setTargetP(610);
        CgmesExportContext context = new CgmesExportContext(network)
            .setSshDifferenceEvents(recorder.getEvents(), SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL)
            .setModelCreated(ZonedDateTime.parse("2026-12-09T10:00:00Z"));
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
        model.addSupersedes("urn:uuid:base-ssh");

        CgmesDifference difference = SteadyStateHypothesisExport.exportDifference(network, context);
        assertEquals(write(network, context, model), writeDifference(network, context, model, difference));

        // A filtered difference: only the changes of the load
        CgmesDifference loadDifference = new CgmesDifference(difference.changes().stream()
            .filter(change -> change.forward().subject().equals("LOAD"))
            .toList());
        String loadSsh = writeDifference(network, context, model, loadDifference);
        assertEquals(1, loadDifference.changes().size());
        assertTrue(loadSsh.contains("#_LOAD"));
        assertFalse(loadSsh.contains("#_GEN"));
    }

    private static String writeDifference(Network network, CgmesExportContext context, CgmesMetadataModel model, CgmesDifference difference) throws XMLStreamException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        new SteadyStateHypothesisWriter(writer, context).writeDifference(network, model, difference);
        writer.close();
        return os.toString(StandardCharsets.UTF_8);
    }

    // The difference is calculated before the header is written, so a failure writes nothing
    @Test
    void failedDifferenceWritesNothing() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.create();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        network.getGenerator("GEN").newExtension(ActivePowerControlAdder.class)
            .withParticipate(true).withDroop(4.0).withParticipationFactor(0.8).add();
        CgmesExportContext context = new CgmesExportContext(network)
            .setSshDifferenceEvents(recorder.getEvents(), SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL);
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
        model.addSupersedes("urn:uuid:base-ssh");
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);

        PowsyblException e = assertThrows(PowsyblException.class, () -> SteadyStateHypothesisExport.write(network, writer, context, model));
        // The failure comes from the unsupported change, not from the header
        assertFalse(e.getMessage().contains("superseded model"));
        writer.flush();
        assertEquals("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", os.toString(StandardCharsets.UTF_8).strip());
    }

    // A receiver applies a difference only on the model that it supersedes, so a difference without a superseded model is not written
    @Test
    void differenceWithoutSupersededModelIsNotWritten() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.create();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        network.getLoad("LOAD").setP0(610);
        CgmesExportContext context = new CgmesExportContext(network)
            .setSshDifferenceEvents(recorder.getEvents(), SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL);
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);

        PowsyblException e = assertThrows(PowsyblException.class, () -> SteadyStateHypothesisExport.write(network, writer, context));
        assertTrue(e.getMessage().contains("SSH difference export"));
        // The writer of the second stage obeys the same rule
        CgmesDifference difference = SteadyStateHypothesisExport.exportDifference(network, context);
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
        model.clearSupersedes();
        SteadyStateHypothesisWriter sshWriter = new SteadyStateHypothesisWriter(writer, context);
        assertThrows(PowsyblException.class, () -> sshWriter.writeDifference(network, model, difference));
        writer.flush();
        assertEquals("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", os.toString(StandardCharsets.UTF_8).strip());
    }
}
