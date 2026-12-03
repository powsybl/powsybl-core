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
import com.powsybl.cgmes.model.statement.CgmesDifferenceModel;
import com.powsybl.cgmes.model.statement.CgmesDifferenceXmlReader;
import com.powsybl.cgmes.model.statement.CgmesStatement;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The reader of a difference model gives back the header and the statements of the SSH difference export.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisDifferenceReadTest {

    private static byte[] write(Network network, CgmesExportContext context, CgmesMetadataModel model) throws XMLStreamException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        SteadyStateHypothesisExport.write(network, writer, context, model);
        writer.close();
        return os.toByteArray();
    }

    private static CgmesMetadataModel model(Network network, CgmesExportContext context) {
        CgmesMetadataModel model = CgmesExport.initializeModelForExport(network, CgmesSubset.STEADY_STATE_HYPOTHESIS, context, true, true);
        model.setId("urn:uuid:difference");
        model.clearSupersedes();
        model.addSupersedes("urn:uuid:base-ssh");
        return model;
    }

    /**
     * The statements of the sender, with the subject that the file gives: the rdf:about of the writer without its first "#".
     */
    private static List<CgmesStatement> asWritten(List<CgmesStatement> statements, CgmesExportContext context) {
        return statements.stream()
            .map(s -> new CgmesStatement(CgmesExportUtil.toRdfAbout(s.subject(), context).substring(1), s.predicate(), s.object(), s.resource()))
            .toList();
    }

    @Test
    void headerAndStatements() throws XMLStreamException {
        Network network = EurostagTutorialExample1Factory.create();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        network.getLoad("LOAD").setP0(610);
        CgmesExportContext context = new CgmesExportContext(network)
            .setSshDifferenceEvents(recorder.getEvents(), FAIL)
            .setScenarioTime(ZonedDateTime.parse("2026-11-30T10:00:00Z"))
            .setModelCreated(ZonedDateTime.parse("2026-11-30T11:00:00Z"))
            .setModelDescription("Difference")
            .setModelVersion("2");
        CgmesMetadataModel model = model(network, context);
        model.addDependentOn(List.of("urn:uuid:eq"));

        CgmesDifferenceModel read = CgmesDifferenceXmlReader.read(new ByteArrayInputStream(write(network, context, model)));

        assertEquals("urn:uuid:difference", read.header().getId());
        assertEquals(ZonedDateTime.parse("2026-11-30T10:00:00Z"), read.scenarioTime());
        assertEquals(ZonedDateTime.parse("2026-11-30T11:00:00Z"), read.created());
        assertEquals("Difference", read.header().getDescription());
        assertEquals(2, read.header().getVersion());
        assertEquals(Set.of("urn:uuid:eq"), read.header().getDependentOn());
        assertEquals(Set.of("urn:uuid:base-ssh"), read.header().getSupersedes());
        assertEquals(Set.of("http://entsoe.eu/CIM/SteadyStateHypothesis/1/1"), read.header().getProfiles());
        assertEquals("powsybl.org", read.header().getModelingAuthoritySet());
        assertEquals(List.of(
                new CgmesStatement("_LOAD", "EnergyConsumer.p", "600", false),
                new CgmesStatement("_LOAD", "EnergyConsumer.q", "200", false)),
            read.reverse());
        assertEquals(List.of(
                new CgmesStatement("_LOAD", "EnergyConsumer.p", "610", false),
                new CgmesStatement("_LOAD", "EnergyConsumer.q", "200", false)),
            read.forward());
    }

    /**
     * For each supported change with a reverse, the reader gives back the statements of the difference that the export writes.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisReverseTest#supportedChangesWithReverse")
    void writtenDifferenceIsReadBack(String description, Supplier<Network> networkSupplier,
                                     Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) throws XMLStreamException {
        Network network = networkSupplier.get();
        SshExportedIdentifiablesTest.Change change = changeBuilder.apply(network);
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        change.action().run();
        network.removeListener(recorder);
        CgmesExportContext context = new CgmesExportContext(network).setSshDifferenceEvents(recorder.getEvents(), FAIL);
        CgmesDifference difference = SteadyStateHypothesisExport.exportDifference(network, context);

        CgmesDifferenceModel read = CgmesDifferenceXmlReader.read(new ByteArrayInputStream(write(network, context, model(network, context))));

        assertEquals(asWritten(difference.reverseStatements(), context), read.reverse());
        assertEquals(asWritten(difference.forwardStatements(), context), read.forward());
    }
}
