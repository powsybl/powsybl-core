/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.CgmesTestModels;
import com.powsybl.cgmes.conversion.export.SshExportedIdentifiables;
import com.powsybl.cgmes.conversion.export.SshExportedIdentifiablesTest.Change;
import com.powsybl.cgmes.conversion.export.SteadyStateHypothesisExport;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.datasource.MemDataSource;
import com.powsybl.commons.xml.XmlUtil;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.events.ExtensionCreationNetworkEvent;
import com.powsybl.iidm.network.events.ExtensionUpdateNetworkEvent;
import com.powsybl.iidm.network.events.UpdateNetworkEvent;
import com.powsybl.iidm.network.extensions.ActivePowerControl;
import com.powsybl.iidm.network.extensions.ActivePowerControlAdder;
import com.powsybl.iidm.network.extensions.ReferencePriorities;
import com.powsybl.iidm.network.extensions.ReferencePriority;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.test.BoundaryLineNetworkFactory;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import javax.xml.stream.XMLStreamException;
import java.io.IOException;
import java.io.OutputStream;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SshUpdateUndoTest {

    /**
     * The whole XIIDM after the change and its undo is the XIIDM before the change.
     */
    private static void assertUndoSetsBack(Network network, Runnable change) {
        String before = CgmesTestModels.xiidm(network);
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        change.run();
        undo.stop();
        assertNotEquals(before, CgmesTestModels.xiidm(network), "The change gives no difference");

        undo.undo();

        assertEquals(before, CgmesTestModels.xiidm(network));
    }

    /**
     * The SSH update of the partial SSH of the sender, then its undo, give the whole XIIDM of the receiver before the update.
     * A failure of the update is also a case of the undo. The undo fails with the name of an event of the update that has no undo.
     */
    private static void assertUndoSetsBackTheUpdate(Network sender, Set<Identifiable<?>> exported, Network receiver, boolean previousValues)
            throws IOException, XMLStreamException {
        MemDataSource partialSsh = new MemDataSource();
        try (OutputStream os = partialSsh.newOutputStream("partial_SSH.xml", false)) {
            SteadyStateHypothesisExport.write(sender, XmlUtil.initializeWriter(true, "    ", os),
                new CgmesExportContext(sender).setSshExportedIdentifiables(exported));
        }
        Properties parameters = new Properties();
        parameters.put(CgmesImport.USE_PREVIOUS_VALUES_DURING_UPDATE, String.valueOf(previousValues));
        String before = CgmesTestModels.xiidm(receiver);
        SshUpdateUndo undo = SshUpdateUndo.start(receiver);
        try {
            receiver.update(partialSsh, parameters);
        } catch (PowsyblException e) {
            // The undo sets back the network after a failure of the update
        }
        undo.stop();
        assertNotEquals(before, CgmesTestModels.xiidm(receiver), "The update gives no difference");

        undo.undo();

        assertEquals(before, CgmesTestModels.xiidm(receiver));
    }

    private static void assertUndoSetsBackTheUpdate(Supplier<Network> networkSupplier, Function<Network, Change> changeBuilder,
                                                    boolean previousValues) throws IOException, XMLStreamException {
        // The preparation of the change is part of the CGMES model
        Network base = networkSupplier.get();
        changeBuilder.apply(base);
        MemDataSource model = CgmesTestModels.cgmesFiles(base);
        Network sender = Network.read(model);
        Network receiver = Network.read(model);
        Change change = changeBuilder.apply(sender);
        changeBuilder.apply(receiver);
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        sender.addListener(recorder);
        change.action().run();
        sender.removeListener(recorder);
        assertUndoSetsBackTheUpdate(sender, SshExportedIdentifiables.fromEvents(sender, recorder.getEvents(), FAIL), receiver, previousValues);
    }

    /**
     * Each supported change of the partial SSH export. The SSH update of the change gives events that the undo covers.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SshExportedIdentifiablesTest#supportedChangesWithRoundTrip")
    void undoSetsBackTheSshUpdateOfASupportedChange(String description, Supplier<Network> networkSupplier, Function<Network, Change> changeBuilder)
            throws IOException, XMLStreamException {
        assertUndoSetsBackTheUpdate(networkSupplier, changeBuilder, true);
    }

    /**
     * The SSH update sets the reference priority of a generator. The test runs when the reference priorities notify their changes.
     */
    @Test
    void undoSetsBackTheSshUpdateOfAReferencePriority() throws IOException, XMLStreamException {
        Network notifying = EurostagTutorialExample1Factory.create();
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        notifying.addListener(recorder);
        ReferencePriority.set(notifying.getGenerator("GEN"), 1);
        ReferencePriority.set(notifying.getGenerator("GEN"), 2);
        assumeTrue(recorder.getEvents().stream().anyMatch(ExtensionUpdateNetworkEvent.class::isInstance),
            "The reference priorities do not notify their changes");

        Network base = EurostagTutorialExample1Factory.create();
        ReferencePriority.set(base.getGenerator("GEN"), 1);
        MemDataSource model = CgmesTestModels.cgmesFiles(base);
        Network sender = Network.read(model);
        Network receiver = Network.read(model);
        Generator generator = sender.getGenerator("GEN");
        ReferencePriority.set(generator, 2);
        assertUndoSetsBackTheUpdate(sender, Set.of(generator), receiver, true);
    }

    /**
     * Without the previous values, the update also gives the default values to the objects that the partial SSH does not give.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SshExportedIdentifiablesTest#supportedChangesWithRoundTrip")
    void undoSetsBackTheSshUpdateWithTheDefaultValues(String description, Supplier<Network> networkSupplier, Function<Network, Change> changeBuilder)
            throws IOException, XMLStreamException {
        assertUndoSetsBackTheUpdate(networkSupplier, changeBuilder, false);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("com.powsybl.cgmes.conversion.export.SshExportedIdentifiablesTest#supportedChanges")
    void undoSetsBackASupportedChange(String description, Supplier<Network> networkSupplier, Function<Network, Change> changeBuilder) {
        Network network = networkSupplier.get();
        Change change = changeBuilder.apply(network);
        assertUndoSetsBack(network, change.action());
    }

    /**
     * The SSH update sets the generation of a boundary line from the flows of its equivalent injection.
     */
    @Test
    void undoSetsBackTheGenerationOfABoundaryLine() {
        Network network = BoundaryLineNetworkFactory.createWithGeneration();
        BoundaryLine.Generation generation = network.getBoundaryLines().iterator().next().getGeneration();
        assertUndoSetsBack(network, () -> generation.setTargetP(generation.getTargetP() + 1.0).setTargetQ(generation.getTargetQ() + 1.0));
    }

    /**
     * The SSH update sets the loss factor of an HVDC converter station again.
     */
    @Test
    void undoSetsBackALossFactor() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        VscConverterStation station = network.getVscConverterStations().iterator().next();
        assertUndoSetsBack(network, () -> station.setLossFactor(station.getLossFactor() + 0.5f));
    }

    /**
     * The SSH update gives the load tap changing capabilities to a tap changer that regulates.
     */
    @Test
    void undoSetsBackTheLoadTapChangingCapabilities() {
        Network network = EurostagTutorialExample1Factory.create();
        RatioTapChanger tapChanger = network.getTwoWindingsTransformer("NHV2_NLOAD").getRatioTapChanger();
        tapChanger.getVoltageRegulation().setRegulating(false);
        tapChanger.setLoadTapChangingCapabilities(false);
        assertUndoSetsBack(network, () -> {
            tapChanger.setLoadTapChangingCapabilities(true);
            tapChanger.getVoltageRegulation().setRegulating(true);
        });
    }

    /**
     * The SSH update builds a voltage regulation again.
     */
    @Test
    void undoSetsBackARegulationThatIsBuiltAgain() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        Terminal remote = network.getLoad("LOAD").getTerminal();
        assertUndoSetsBack(network, () -> generator.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withTerminal(remote)
            .withTargetValue(150.0)
            .withTargetDeadband(1.0)
            .withRegulating(true)
            .build());
    }

    @Test
    void undoRemovesANewRegulation() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        generator.removeVoltageRegulation();
        assertUndoSetsBack(network, () -> generator.newVoltageRegulation()
            .withMode(RegulationMode.VOLTAGE)
            .withRegulating(false)
            .build());
    }

    /**
     * The SSH update does not remove a regulation.
     */
    @Test
    void removalOfARegulationHasNoUndo() {
        Network network = EurostagTutorialExample1Factory.create();
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        network.getGenerator("GEN").removeVoltageRegulation();
        undo.stop();

        PowsyblException e = assertThrows(PowsyblException.class, undo::undo);

        assertTrue(e.getMessage().contains("attribute=VoltageRegulation.removed"), e.getMessage());
    }

    @Test
    void eventWithNoUndoThrowsBeforeAnyUndo() {
        Network network = EurostagTutorialExample1Factory.create();
        Load load = network.getLoad("LOAD");
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        network.getTwoWindingsTransformer("NGEN_NHV1").setRatedU1(25.0);
        load.setP0(610.0);
        undo.stop();

        PowsyblException e = assertThrows(PowsyblException.class, undo::undo);

        assertTrue(e.getMessage().startsWith("The update can not be undone: the event UpdateNetworkEvent[id=NGEN_NHV1, attribute=ratedU1"), e.getMessage());
        assertEquals(610.0, load.getP0());
    }

    /**
     * The events that the setters send from PR 4173 on, not yet in this branch.
     */
    @Test
    void undoOfTheEventsOfTheCaseDateAndOfTheParticipationFactor() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        generator.newExtension(ActivePowerControlAdder.class).withParticipate(true).withParticipationFactor(0.8).add();
        ActivePowerControl<Generator> activePowerControl = generator.getExtension(ActivePowerControl.class);
        ZonedDateTime caseDate = network.getCaseDate();
        int forecastDistance = network.getForecastDistance();
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        network.setCaseDate(caseDate.plusHours(1));
        network.setForecastDistance(forecastDistance + 60);
        activePowerControl.setParticipationFactor(0.5);
        undo.stop();

        undo.undoEvents(List.of(
            new UpdateNetworkEvent(network.getId(), "caseDate", null, caseDate, caseDate.plusHours(1)),
            new UpdateNetworkEvent(network.getId(), "forecastDistance", null, forecastDistance, forecastDistance + 60),
            new ExtensionUpdateNetworkEvent("GEN", ActivePowerControl.NAME, "participationFactor", VariantManagerConstants.INITIAL_VARIANT_ID, 0.8, 0.5)));

        assertEquals(caseDate, network.getCaseDate());
        assertEquals(forecastDistance, network.getForecastDistance());
        assertEquals(0.8, activePowerControl.getParticipationFactor());
    }

    /**
     * The events that issue 4244 proposes.
     */
    @Test
    void undoOfTheEventsOfTheReferencePriority() {
        Network network = EurostagTutorialExample1Factory.create();
        Generator generator = network.getGenerator("GEN");
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        ReferencePriority.set(generator, 1);
        ReferencePriority.set(generator, 2);
        undo.stop();

        undo.undoEvents(List.of(
            new ExtensionCreationNetworkEvent("GEN", ReferencePriorities.NAME),
            new ExtensionUpdateNetworkEvent("GEN", ReferencePriorities.NAME, "referencePriority", VariantManagerConstants.INITIAL_VARIANT_ID, 1, 2)));

        assertNull(generator.getExtension(ReferencePriorities.class));
    }

    /**
     * The fictitious switch of a disconnected terminal that takes the place of an internal connection.
     */
    @Test
    void undoRemovesAFictitiousSwitchAndSetsBackTheInternalConnection() {
        Network network = Network.create("fictitiousSwitch", "test");
        VoltageLevel voltageLevel = network.newSubstation().setId("S").add().newVoltageLevel()
            .setId("VL").setNominalV(400).setTopologyKind(TopologyKind.NODE_BREAKER).add();
        voltageLevel.getNodeBreakerView().newBusbarSection().setId("BBS").setNode(0).add();
        Load load = voltageLevel.newLoad().setId("LOAD").setNode(1).setP0(10).setQ0(1).add();
        load.addAlias("LOAD_T", "CGMES.Terminal1");
        voltageLevel.getNodeBreakerView().newInternalConnection().setNode1(1).setNode2(0).add();
        String before = CgmesTestModels.xiidm(network);
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        Switch fictitiousSwitch = voltageLevel.getNodeBreakerView().newSwitch().setId("LOAD_T_SW_fict").setFictitious(true)
            .setKind(SwitchKind.BREAKER).setNode1(1).setNode2(0).setOpen(true).add();
        fictitiousSwitch.setProperty(Conversion.PROPERTY_IS_CREATED_FOR_DISCONNECTED_TERMINAL, "true");
        fictitiousSwitch.setProperty(Conversion.PROPERTY_TERMINAL, "LOAD_T");
        voltageLevel.getNodeBreakerView().removeInternalConnections(1, 0);
        undo.stop();

        undo.undo();

        assertEquals(before, CgmesTestModels.xiidm(network));
    }

    @Test
    void undoSetsBackADisconnection() {
        Network network = EurostagTutorialExample1Factory.create();
        Load load = network.getLoad("LOAD");
        load.getTerminal().disconnect();
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        load.getTerminal().connect();
        undo.stop();

        undo.undo();

        assertFalse(load.getTerminal().isConnected());
    }

    @Test
    void undoUnsetsASolvedTapPosition() {
        Network network = EurostagTutorialExample1Factory.create();
        RatioTapChanger tapChanger = network.getTwoWindingsTransformer("NHV2_NLOAD").getRatioTapChanger();
        assertNull(tapChanger.getSolvedTapPosition());
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        tapChanger.setSolvedTapPosition(2);
        undo.stop();

        undo.undo();

        assertNull(tapChanger.getSolvedTapPosition());
    }

    @Test
    void undoSetsBackTheProperties() {
        Network network = EurostagTutorialExample1Factory.create();
        Load load = network.getLoad("LOAD");
        load.setProperty("replaced", "a");
        load.setProperty("removed", "b");
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        load.setProperty("replaced", "c");
        load.removeProperty("removed");
        load.setProperty("added", "d");
        undo.stop();

        undo.undo();

        assertEquals("a", load.getProperty("replaced"));
        assertEquals("b", load.getProperty("removed"));
        assertFalse(load.hasProperty("added"));
    }

    @Test
    void undoSetsBackTheVoltagesOfNodeBreakerBuses() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        Bus bus = network.getVoltageLevel("S1VL2").getBusView().getBuses().iterator().next();
        double v = bus.getV();
        double angle = bus.getAngle();
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        bus.setV(Double.NaN).setAngle(Double.NaN);
        undo.stop();

        undo.undo();

        Bus busAfter = network.getVoltageLevel("S1VL2").getBusView().getBus(bus.getId());
        assertEquals(v, busAfter.getV());
        assertEquals(angle, busAfter.getAngle());
    }

    @Test
    void undoSetsBackTheHeader() {
        Network network = CgmesTestModels.cgmesRoundTrip(EurostagTutorialExample1Factory.create());
        ZonedDateTime caseDate = network.getCaseDate();
        int forecastDistance = network.getForecastDistance();
        CgmesMetadataModels metadata = network.getExtension(CgmesMetadataModels.class);
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        network.setCaseDate(caseDate.plusHours(1));
        network.setForecastDistance(forecastDistance + 60);
        network.removeExtension(CgmesMetadataModels.class);
        undo.stop();

        undo.undo();

        assertEquals(caseDate, network.getCaseDate());
        assertEquals(forecastDistance, network.getForecastDistance());
        assertSame(metadata, network.getExtension(CgmesMetadataModels.class));
    }

    @Test
    void undoOfANetworkWithNoMetadata() {
        Network network = EurostagTutorialExample1Factory.create();
        SshUpdateUndo undo = SshUpdateUndo.start(network);
        undo.stop();

        undo.undo();

        assertNull(network.getExtension(CgmesMetadataModels.class));
    }
}
