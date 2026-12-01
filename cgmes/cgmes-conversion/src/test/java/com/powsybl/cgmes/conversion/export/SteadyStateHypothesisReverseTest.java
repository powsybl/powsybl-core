/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.iidm.network.Battery;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkEventRecorder;
import com.powsybl.iidm.network.PhaseTapChanger;
import com.powsybl.iidm.network.events.ExtensionCreationNetworkEvent;
import com.powsybl.iidm.network.events.ExtensionUpdateNetworkEvent;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.extensions.ActivePowerControl;
import com.powsybl.iidm.network.extensions.ActivePowerControlAdder;
import com.powsybl.iidm.network.extensions.ReferencePriorities;
import com.powsybl.iidm.network.extensions.ReferencePriority;
import com.powsybl.iidm.network.test.BatteryNetworkFactory;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import com.powsybl.iidm.network.test.HvdcTestNetwork;
import com.powsybl.iidm.network.test.PhaseShifterTestCaseFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static com.powsybl.cgmes.conversion.Conversion.PROPERTY_GENERATING_UNIT;
import static com.powsybl.cgmes.conversion.Conversion.PROPERTY_NORMAL_PF;
import static com.powsybl.cgmes.conversion.export.SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The reverse of an SSH object, from the recorded changes, is the SSH object of the network before the changes.
 * The expected object comes from a second network, built by the same factory, with no change.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
class SteadyStateHypothesisReverseTest {

    private static Arguments generatorCase(String name, Supplier<Network> network, String generatorId, Consumer<Generator> change) {
        return Arguments.of(name, network, generatorId, change);
    }

    static Stream<Arguments> generatorChanges() {
        Supplier<Network> eurostag = EurostagTutorialExample1Factory::create;
        Supplier<Network> fourSubstations = FourSubstationsNodeBreakerFactory::create;
        return Stream.of(
            generatorCase("targetP", eurostag, "GEN", g -> g.setTargetP(g.getTargetP() + 10)),
            generatorCase("targetP to motor", eurostag, "GEN", g -> g.setTargetP(-10)),
            generatorCase("targetP to zero", fourSubstations, "GH1", g -> g.setTargetP(0)),
            generatorCase("localTargetQ", fourSubstations, "GH1", g -> g.setLocalTargetQ(g.getLocalTargetQ() + 5)),
            generatorCase("regulating", eurostag, "GEN", g -> g.getVoltageRegulation().setRegulating(false)),
            generatorCase("minP and targetP", fourSubstations, "GH1", g -> {
                g.setMinP(-100);
                g.setTargetP(0);
            }),
            generatorCase("maxP and targetP", fourSubstations, "GH1", g -> {
                g.setMaxP(0);
                g.setTargetP(0);
            }),
            generatorCase("reactive limits and targetP", eurostag, "GEN", g -> {
                g.newReactiveCapabilityCurve()
                    .beginPoint().setP(-50).setMinQ(-10).setMaxQ(10).endPoint()
                    .beginPoint().setP(0).setMinQ(-10).setMaxQ(10).endPoint()
                    .add();
                g.setTargetP(0);
            }),
            generatorCase("two changes of targetP", eurostag, "GEN", g -> {
                g.setTargetP(1);
                g.setTargetP(2);
            })
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("generatorChanges")
    void reverseSynchronousMachineIsTheObjectBeforeTheChange(String name, Supplier<Network> networkSupplier, String generatorId, Consumer<Generator> change) {
        Network before = networkSupplier.get();
        Network changed = networkSupplier.get();
        List<NetworkEvent> events = record(changed, n -> change.accept(n.getGenerator(generatorId)));

        CgmesExportContext context = new CgmesExportContext(changed);
        Generator generator = changed.getGenerator(generatorId);
        CgmesObject reverse = SteadyStateHypothesisExport.collectSynchronousMachine(generator, context, SshOldValues.of(changed, events))
            .normalize(context.getCim().getNamespace());

        CgmesObject expected = sshObject(before, "SynchronousMachine", generatorId);
        assertEquals(expected, reverse);
        assertNotEquals(sshObject(changed, "SynchronousMachine", generatorId), reverse, "The change does not change the SSH object");
    }

    // A change of the reference priority. IIDM does not record it yet (issue 4244): the test gives the event
    @Test
    void reverseReferencePriority() {
        Network before = EurostagTutorialExample1Factory.create();
        ReferencePriority.set(before.getGenerator("GEN"), 1);
        Network changed = EurostagTutorialExample1Factory.create();
        ReferencePriority.set(changed.getGenerator("GEN"), 2);
        List<NetworkEvent> events = List.of(new ExtensionUpdateNetworkEvent("GEN", ReferencePriorities.NAME, "referencePriority", null, 1, 2));

        assertEquals(sshObject(before, "SynchronousMachine", "GEN"), reverseSynchronousMachine(changed, "GEN", events));
    }

    // A reference priority that the changes created: before them, the priority was 0
    @Test
    void reverseCreatedReferencePriority() {
        Network before = EurostagTutorialExample1Factory.create();
        Network changed = EurostagTutorialExample1Factory.create();
        ReferencePriority.set(changed.getGenerator("GEN"), 2);
        List<NetworkEvent> events = List.of(new ExtensionCreationNetworkEvent("GEN", ReferencePriorities.NAME));

        assertEquals(sshObject(before, "SynchronousMachine", "GEN"), reverseSynchronousMachine(changed, "GEN", events));
    }

    // A change of the participation factor. Our base does not record it yet (PR 4173): the test gives the event
    @Test
    void reverseParticipationFactor() {
        Network before = withGeneratingUnit(EurostagTutorialExample1Factory.create());
        addActivePowerControl(before, 0.5);
        Network changed = withGeneratingUnit(EurostagTutorialExample1Factory.create());
        addActivePowerControl(changed, 0.8);
        List<NetworkEvent> events = List.of(new ExtensionUpdateNetworkEvent("GEN", ActivePowerControl.NAME, "participationFactor", null, 0.5, 0.8));

        assertEquals(sshObject(before, "GeneratingUnit", "GEN"), reverseGeneratingUnit(changed, events));
    }

    // An ActivePowerControl that the changes created: the GeneratingUnit existed before with the normalPF property of the import
    @Test
    void reverseCreatedActivePowerControlWithNormalPf() {
        Network before = withGeneratingUnit(EurostagTutorialExample1Factory.create());
        before.getGenerator("GEN").setProperty(PROPERTY_NORMAL_PF, "0.5");
        Network changed = withGeneratingUnit(EurostagTutorialExample1Factory.create());
        changed.getGenerator("GEN").setProperty(PROPERTY_NORMAL_PF, "0.5");
        List<NetworkEvent> events = record(changed, n -> addActivePowerControl(n, 0.8));

        assertEquals(sshObject(before, "GeneratingUnit", "GEN"), reverseGeneratingUnit(changed, events));
    }

    // An ActivePowerControl that the changes created, without the normalPF property: the GeneratingUnit is a new object
    @Test
    void reverseCreatedActivePowerControlWithoutNormalPf() {
        Network changed = withGeneratingUnit(EurostagTutorialExample1Factory.create());
        List<NetworkEvent> events = record(changed, n -> addActivePowerControl(n, 0.8));

        SshOldValues.UnknownOldValueException e = assertThrows(SshOldValues.UnknownOldValueException.class, () -> reverseGeneratingUnit(changed, events));
        assertEquals("The changes created the ActivePowerControl of GEN, so its GeneratingUnit did not exist before the changes", e.getMessage());
    }

    /**
     * The supported changes of the partial SSH export without a reverse test, and the reason.
     */
    private static final String NODE_BREAKER_TERMINAL = "a node-breaker terminal records only beginConnect or beginDisconnect, with no side suffix, "
        + "so the reverse uses its live connection";

    private static final Map<String, String> NO_REVERSE = Map.of(
        "BusbarSection.connected", NODE_BREAKER_TERMINAL,
        "Generator.connected (node-breaker)", NODE_BREAKER_TERMINAL,
        "Ground.connected", "the SSH export of the network fails",
        "activePowerControl", "the change creates the GeneratingUnit, so its old value is unknown (see reverseCreatedActivePowerControlWithoutNormalPf)");

    /**
     * The supported changes that do not change the SSH output of the partial export, and the reason.
     * For these changes, the reverse is equal to the export of the changed network.
     */
    private static final Map<String, String> NO_OUTPUT_CHANGE = Map.of(
        "Area.interchangeTarget", "the area of the test network is not of type Interchange, so the SSH has no ControlArea for it",
        "LineCommutatedConverter.targetP", "the converter controls the DC voltage, so the SSH writes a target active power of 0",
        "VoltageSourceConverter.targetP", "the converter controls the DC voltage, so the SSH writes a target active power of 0",
        "TwoWindingsTransformer.phaseTapChanger.regulationValue", "the phase tap changer is a current limiter, so the SSH writes no regulation value for it",
        "TwoWindingsTransformer.phaseTapChanger.targetDeadband", "the phase tap changer is a current limiter, so the SSH writes no deadband for it");

    static Stream<Arguments> supportedChangesWithReverse() {
        return SshExportedIdentifiablesTest.supportedChanges().filter(arguments -> !NO_REVERSE.containsKey((String) arguments.get()[0]));
    }

    /**
     * The reverse of the partial SSH export of a recorded change is the partial SSH export of the same identifiables
     * in a second network, built by the same factory and prepared in the same way, but without the change.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedChangesWithReverse")
    void reverseOfSupportedChangeIsTheExportBeforeTheChange(String description, Supplier<Network> networkSupplier,
                                                           Function<Network, SshExportedIdentifiablesTest.Change> changeBuilder) {
        // The change builder prepares the network, but it does not run the change
        Network before = networkSupplier.get();
        changeBuilder.apply(before);
        Network changed = networkSupplier.get();
        SshExportedIdentifiablesTest.Change change = changeBuilder.apply(changed);
        List<NetworkEvent> events = record(changed, n -> change.action().run());
        Set<Identifiable<?>> identifiables = SshExportedIdentifiables.fromEvents(changed, events, FAIL);

        List<CgmesObject> reverse = new ArrayList<>();
        SteadyStateHypothesisExport.export(changed, reverse::add, new CgmesExportContext(changed).setSshExportedIdentifiables(identifiables),
            SshOldValues.of(changed, events));

        Set<Identifiable<?>> identifiablesBefore = new LinkedHashSet<>();
        identifiables.forEach(identifiable -> identifiablesBefore.add(before.getIdentifiable(identifiable.getId())));
        List<CgmesObject> expected = new ArrayList<>();
        SteadyStateHypothesisExport.export(before, expected::add, new CgmesExportContext(before).setSshExportedIdentifiables(identifiablesBefore));

        assertEquals(expected, reverse);
        List<CgmesObject> forward = new ArrayList<>();
        SteadyStateHypothesisExport.export(changed, forward::add, new CgmesExportContext(changed).setSshExportedIdentifiables(identifiables));
        if (NO_OUTPUT_CHANGE.containsKey(description)) {
            assertEquals(forward, reverse);
        } else {
            assertNotEquals(forward, reverse, "The change does not change the SSH output");
        }
    }

    private static Arguments reverseCase(String name, Supplier<Network> network, Consumer<Network> preparation, Consumer<Network> change,
                                         String... identifiableIds) {
        return Arguments.of(name, network, preparation, change, List.of(identifiableIds));
    }

    /**
     * Changes that the partial SSH export does not record as a change of their own, but that change the reverse of other values.
     */
    static Stream<Arguments> otherChanges() {
        Supplier<Network> lcc = HvdcTestNetwork::createLcc;
        Supplier<Network> vsc = HvdcTestNetwork::createVsc;
        Consumer<Network> noPreparation = n -> { };
        // In both HVDC networks, the station C1 is the inverter: its values depend on the loss factor of the rectifier C2
        return Stream.of(
            reverseCase("LCC: loss factor of the other station and activePowerSetpoint", lcc, noPreparation, n -> {
                n.getHvdcConverterStation("C2").setLossFactor(2.0f);
                n.getHvdcLine("L").setActivePowerSetpoint(200);
            }, "L"),
            reverseCase("VSC: loss factor of the other station and activePowerSetpoint", vsc, noPreparation, n -> {
                n.getHvdcConverterStation("C2").setLossFactor(2.0f);
                n.getHvdcLine("L").setActivePowerSetpoint(200);
            }, "L"),
            reverseCase("HVDC nominalV and activePowerSetpoint", lcc, noPreparation, n -> {
                n.getHvdcLine("L").setNominalV(500);
                n.getHvdcLine("L").setActivePowerSetpoint(200);
            }, "L"),
            reverseCase("HVDC r and activePowerSetpoint", lcc, noPreparation, n -> {
                n.getHvdcLine("L").setR(2);
                n.getHvdcLine("L").setActivePowerSetpoint(200);
            }, "L"),
            // With no target active power and no target reactive power, the operating mode comes from the kind, so from the limits
            reverseCase("battery minP with targetP 0", BatteryNetworkFactory::create, n -> {
                Battery b = n.getBattery("BAT");
                b.setTargetP(0);
                b.setLocalTargetQ(0);
                b.setMaxP(0);
            }, n -> n.getBattery("BAT").setMinP(0), "BAT"),
            reverseCase("phase tap changer regulationMode", PhaseShifterTestCaseFactory::create, noPreparation,
                n -> n.getTwoWindingsTransformer("PS1").getPhaseTapChanger().setRegulationMode(PhaseTapChanger.RegulationMode.ACTIVE_POWER_CONTROL),
                "PS1")
        );
    }

    /**
     * The reverse of the partial SSH export of the given identifiables is their export in a second network, built and prepared in the same way,
     * without the change.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("otherChanges")
    void reverseOfOtherChangeIsTheExportBeforeTheChange(String name, Supplier<Network> networkSupplier, Consumer<Network> preparation,
                                                        Consumer<Network> change, List<String> identifiableIds) {
        Network before = networkSupplier.get();
        preparation.accept(before);
        Network changed = networkSupplier.get();
        preparation.accept(changed);
        List<NetworkEvent> events = record(changed, change);

        List<CgmesObject> reverse = partialExport(changed, identifiableIds, SshOldValues.of(changed, events));

        assertEquals(partialExport(before, identifiableIds, SshOldValues.NONE), reverse);
        assertNotEquals(partialExport(changed, identifiableIds, SshOldValues.NONE), reverse, "The change does not change the SSH output");
    }

    private static List<CgmesObject> partialExport(Network network, List<String> identifiableIds, SshOldValues oldValues) {
        Set<Identifiable<?>> identifiables = new LinkedHashSet<>();
        identifiableIds.forEach(id -> identifiables.add(network.getIdentifiable(id)));
        List<CgmesObject> objects = new ArrayList<>();
        SteadyStateHypothesisExport.export(network, objects::add, new CgmesExportContext(network).setSshExportedIdentifiables(identifiables), oldValues);
        return objects;
    }

    private static Network withGeneratingUnit(Network network) {
        network.getGenerator("GEN").setProperty(PROPERTY_GENERATING_UNIT, "GEN_GU");
        return network;
    }

    private static void addActivePowerControl(Network network, double participationFactor) {
        network.getGenerator("GEN").newExtension(ActivePowerControlAdder.class)
            .withParticipate(true).withDroop(4.0).withParticipationFactor(participationFactor).add();
    }

    private static CgmesObject reverseSynchronousMachine(Network changed, String generatorId, List<NetworkEvent> events) {
        CgmesExportContext context = new CgmesExportContext(changed);
        return SteadyStateHypothesisExport.collectSynchronousMachine(changed.getGenerator(generatorId), context, SshOldValues.of(changed, events))
            .normalize(context.getCim().getNamespace());
    }

    private static CgmesObject reverseGeneratingUnit(Network changed, List<NetworkEvent> events) {
        CgmesExportContext context = new CgmesExportContext(changed);
        return SteadyStateHypothesisExport.collectGeneratingUnit(changed.getGenerator("GEN"), context, SshOldValues.of(changed, events))
            .normalize(context.getCim().getNamespace());
    }

    private static List<NetworkEvent> record(Network network, Consumer<Network> change) {
        NetworkEventRecorder recorder = new NetworkEventRecorder();
        network.addListener(recorder);
        change.accept(network);
        network.removeListener(recorder);
        return recorder.getEvents();
    }

    private static CgmesObject sshObject(Network network, String type, String identifiableId) {
        CgmesExportContext context = new CgmesExportContext(network);
        Identifiable<?> identifiable = network.getIdentifiable(identifiableId);
        String subject = "GeneratingUnit".equals(type)
            ? context.getNamingStrategy().getCgmesIdFromProperty(identifiable, PROPERTY_GENERATING_UNIT)
            : context.getNamingStrategy().getCgmesId(identifiable);
        List<CgmesObject> objects = new ArrayList<>();
        SteadyStateHypothesisExport.export(network, objects::add, context);
        return objects.stream()
            .filter(o -> o.type().equals(type) && o.subject().equals(subject))
            .findFirst()
            .orElseThrow();
    }
}
