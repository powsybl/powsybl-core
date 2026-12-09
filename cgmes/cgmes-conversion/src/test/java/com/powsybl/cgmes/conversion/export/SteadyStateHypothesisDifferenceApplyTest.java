/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.CgmesDifferenceImport;
import com.powsybl.cgmes.conversion.CgmesDifferencePlan;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest.Exchange;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesMetadataModelImpl;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.statement.CgmesDifference;
import com.powsybl.cgmes.model.statement.CgmesDifferenceModel;
import com.powsybl.cgmes.model.statement.CgmesDifferenceXmlReader;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.datasource.MemDataSource;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.VscConverterStation;
import com.powsybl.iidm.network.regulation.RegulationMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.IGNORE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The apply of the SSH difference export of a sender, on a receiver in the same state, gives the IIDM data of the sender.
 * The comparison is {@link CgmesTestModels#iidmData}: it does not contain the state variables, because the SSH update sets them again.
 * The cases are the ones of {@link SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip()}.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisDifferenceApplyTest {

    private static final String DIFFERENCE_ID = "urn:uuid:difference";
    private static final String UNDO_ID = "urn:uuid:undo";
    private static final String VSC_REGULATION_MODE = "VscConverterStation.VoltageRegulation.RegulationMode";

    /**
     * The changes that the swapped difference does not undo, and the reason.
     */
    private static final Map<String, String> NO_UNDO = Map.of(VSC_REGULATION_MODE,
        "the import gives a voltage regulation with the terminal of the station and a target value, but the SSH update gives a local voltage regulation");

    /**
     * The CGMES metadata in the XIIDM: the apply gives the network the SSH model of the difference, so the tests compare it apart.
     */
    private static final Pattern METADATA = Pattern.compile("\\s*<cmm:cgmesMetadataModels>.*?</cmm:cgmesMetadataModels>", Pattern.DOTALL);

    /**
     * The IIDM data of {@link CgmesTestModels#iidmData} without the CGMES metadata.
     */
    private static String iidmDataWithoutMetadata(Network network) {
        return METADATA.matcher(CgmesTestModels.iidmData(network)).replaceAll("");
    }

    static Stream<Arguments> supportedChangesWithUndo() {
        return SteadyStateHypothesisDifferencePlanTest.supportedChangesWithDifferenceRoundTrip()
            .filter(arguments -> !NO_UNDO.containsKey((String) arguments.get()[0]));
    }

    private static String sshModelId(Network network) {
        return network.getExtension(CgmesMetadataModels.class).getModelForSubset(CgmesSubset.STEADY_STATE_HYPOTHESIS).orElseThrow().getId();
    }

    private static CgmesDifferenceModel statements(Exchange exchange) {
        return new CgmesDifferenceModel(exchange.header(), null, null,
            exchange.difference().reverseStatements(), exchange.difference().forwardStatements());
    }

    private static void planAndApply(Network network, CgmesDifferenceModel difference) {
        CgmesDifferenceImport.apply(network, CgmesDifferenceImport.plan(network, difference, FAIL), ReportNode.NO_OP);
    }

    /**
     * The difference with the reverse and the forward swapped. It supersedes the difference.
     */
    private static CgmesDifferenceModel undo(Exchange exchange) {
        CgmesMetadataModel undoHeader = new CgmesMetadataModelImpl(CgmesSubset.STEADY_STATE_HYPOTHESIS, exchange.header().getModelingAuthoritySet())
            .setId(UNDO_ID)
            .setVersion(exchange.header().getVersion() + 1)
            .addProfiles(exchange.header().getProfiles())
            .addSupersedes(Set.of(DIFFERENCE_ID));
        return new CgmesDifferenceModel(undoHeader, null, null,
            exchange.difference().forwardStatements(), exchange.difference().reverseStatements());
    }

    /**
     * T1: the receiver applies the statements of the difference of the sender, with no XML file of the difference.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip")
    void applyOfTheStatementsGivesTheDataOfTheSender(String description, Supplier<Network> networkSupplier,
                                                     Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        assertNotEquals(iidmDataWithoutMetadata(exchange.sender()), iidmDataWithoutMetadata(exchange.receiver()), "The change gives no difference");

        planAndApply(exchange.receiver(), statements(exchange));

        assertEquals(iidmDataWithoutMetadata(exchange.sender()), iidmDataWithoutMetadata(exchange.receiver()));
        assertEquals(DIFFERENCE_ID, sshModelId(exchange.receiver()));
    }

    /**
     * T1: the receiver applies the file of the difference of the sender, read by {@link CgmesDifferenceXmlReader}.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip")
    void applyOfTheFileGivesTheDataOfTheSender(String description, Supplier<Network> networkSupplier,
                                               Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) throws XMLStreamException {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        SteadyStateHypothesisExport.write(exchange.sender(), writer, exchange.context(), exchange.header());
        writer.close();
        CgmesDifferenceModel difference = CgmesDifferenceXmlReader.read(new ByteArrayInputStream(os.toByteArray()));

        planAndApply(exchange.receiver(), difference);

        assertEquals(iidmDataWithoutMetadata(exchange.sender()), iidmDataWithoutMetadata(exchange.receiver()));
        assertEquals(DIFFERENCE_ID, sshModelId(exchange.receiver()));
    }

    /**
     * T1: the receiver updates its network with the file of the difference of the sender, by {@link Network#update}.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip")
    void updateWithTheFileGivesTheDataOfTheSender(String description, Supplier<Network> networkSupplier,
                                                  Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) throws XMLStreamException {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        XMLStreamWriter writer = XmlUtil.initializeWriter(true, "    ", os);
        SteadyStateHypothesisExport.write(exchange.sender(), writer, exchange.context(), exchange.header());
        writer.close();
        MemDataSource file = new MemDataSource();
        file.putData("difference_SSH.xml", os.toByteArray());

        exchange.receiver().update(file);

        assertEquals(iidmDataWithoutMetadata(exchange.sender()), iidmDataWithoutMetadata(exchange.receiver()));
        assertEquals(DIFFERENCE_ID, sshModelId(exchange.receiver()));
    }

    /**
     * T2: the difference, then the same difference with the reverse and the forward swapped, give the network of before.
     * The second difference supersedes the first one.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedChangesWithUndo")
    void swappedDifferenceGivesTheNetworkOfBefore(String description, Supplier<Network> networkSupplier,
                                                  Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        String before = iidmDataWithoutMetadata(exchange.receiver());
        planAndApply(exchange.receiver(), statements(exchange));

        planAndApply(exchange.receiver(), undo(exchange));

        assertEquals(before, iidmDataWithoutMetadata(exchange.receiver()));
        assertEquals(UNDO_ID, sshModelId(exchange.receiver()));
    }

    /**
     * T7: a failure in the middle of the update leaves the receiver unchanged: the whole XIIDM, also the state variables,
     * the case date and the CGMES metadata.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip")
    void failureInTheUpdateLeavesTheReceiverUnchanged(String description, Supplier<Network> networkSupplier,
                                                      Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        Network receiver = exchange.receiver();
        CgmesDifferencePlan plan = CgmesDifferenceImport.plan(receiver, statements(exchange), FAIL);
        String before = CgmesTestModels.xiidm(receiver);
        ReportNode failingReportNode = CgmesTestModels.failingReportNode();

        assertThrows(PowsyblException.class, () -> CgmesDifferenceImport.apply(receiver, plan, failingReportNode));

        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    /**
     * The case of {@link #NO_UNDO}: the swapped difference gives back the voltage mode,
     * but the SSH update gives a local voltage regulation, with no terminal and no target value.
     */
    @Test
    @SuppressWarnings("unchecked")
    void swappedRegulationModeOfAVscGivesALocalVoltageRegulation() {
        Object[] arguments = SteadyStateHypothesisDifferencePlanTest.supportedChangesWithDifferenceRoundTrip()
            .map(Arguments::get)
            .filter(a -> a[0].equals(VSC_REGULATION_MODE))
            .findFirst()
            .orElseThrow();
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange((Supplier<Network>) arguments[1],
            (Function<Network, SshExportedIdentifiablesTest.Change>) arguments[2]);
        VscConverterStation before = exchange.receiver().getVscConverterStations().iterator().next();
        assertSame(before.getTerminal(), before.getVoltageRegulation().getTerminal());
        assertEquals(400.0, before.getVoltageRegulation().getTargetValue());

        planAndApply(exchange.receiver(), statements(exchange));
        planAndApply(exchange.receiver(), undo(exchange));

        VscConverterStation after = exchange.receiver().getVscConverterStations().iterator().next();
        assertEquals(RegulationMode.VOLTAGE, after.getVoltageRegulation().getMode());
        assertNull(after.getVoltageRegulation().getTerminal());
        assertTrue(Double.isNaN(after.getVoltageRegulation().getTargetValue()));
        assertEquals(400.0, after.getLocalTargetV());
    }

    /**
     * T6: a receiver that records the events of the apply exports the same difference again, with {@code IGNORE}.
     * The SSH update removes the CGMES metadata extension and adds it again. The partial SSH export does not support
     * the event of this removal, so {@code FAIL} throws.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SteadyStateHypothesisDifferencePlanTest#supportedChangesWithDifferenceRoundTrip")
    void recordedApplyGivesTheSameDifference(String description, Supplier<Network> networkSupplier,
                                             Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        Exchange exchange = SteadyStateHypothesisDifferencePlanTest.exchange(networkSupplier, changeBuilder);
        Network receiver = exchange.receiver();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        receiver.addListener(recorder);

        planAndApply(receiver, statements(exchange));

        receiver.removeListener(recorder);
        CgmesExportContext failContext = new CgmesExportContext(receiver).setSshDifferenceEvents(recorder.getEvents(), FAIL);
        PowsyblException e = assertThrows(PowsyblException.class, () -> SteadyStateHypothesisExport.exportDifference(receiver, failContext));
        assertTrue(e.getMessage().contains("ExtensionRemovalNetworkEvent[id=" + receiver.getId() + ", extensionName=cgmesMetadataModels"), e.getMessage());
        CgmesExportContext ignoreContext = new CgmesExportContext(receiver).setSshDifferenceEvents(recorder.getEvents(), IGNORE);
        CgmesDifference difference = SteadyStateHypothesisExport.exportDifference(receiver, ignoreContext);
        assertEquals(exchange.difference().changes(), difference.changes());
    }
}
