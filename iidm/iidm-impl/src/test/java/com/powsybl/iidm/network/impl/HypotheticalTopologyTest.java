/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.impl;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import com.powsybl.iidm.network.util.HypotheticalTopology;
import com.powsybl.iidm.network.util.HypotheticalTopology.BusChangeType;
import com.powsybl.iidm.network.util.HypotheticalTopology.HypotheticalBus;
import com.powsybl.iidm.network.util.HypotheticalTopology.TerminalChange;
import com.powsybl.iidm.network.util.TopologyHypothesis;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that the hypothetical topology describes the same thing as the network on which the changes are really
 * applied (on another variant).
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class HypotheticalTopologyTest {

    private static final String REAL_VARIANT = "real";

    private static List<Terminal> getTerminals(Network network) {
        List<Terminal> terminals = new ArrayList<>();
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            for (Connectable<?> connectable : voltageLevel.getConnectables()) {
                for (Terminal terminal : connectable.getTerminals()) {
                    if (terminal.getVoltageLevel() == voltageLevel) {
                        terminals.add(terminal);
                    }
                }
            }
        }
        return terminals;
    }

    /**
     * Everything which can be read about the topology of the working variant
     */
    private static String describe(Network network) {
        StringBuilder description = new StringBuilder();
        network.getSwitchStream().forEach(sw -> description.append(sw.getId()).append(sw.isOpen()).append(';'));
        network.getBusView().getBusStream().forEach(bus -> description.append(bus.getId()).append(';'));
        for (Terminal terminal : getTerminals(network)) {
            description.append(terminal.isConnected()).append(terminal.getBusView().getBus() != null).append(';');
        }
        return description.toString();
    }

    /**
     * Compares the hypothetical topology computed on the working variant to the bus view of a clone of this variant
     * on which the changes are really applied.
     */
    private static void assertSameAsRealModification(Network network, TopologyHypothesis hypothesis, Runnable realModification, String label) {
        String workingVariantId = network.getVariantManager().getWorkingVariantId();
        List<Terminal> terminals = getTerminals(network);
        String descriptionBefore = describe(network);
        Set<Terminal> connectedBefore = new HashSet<>();
        terminals.stream().filter(terminal -> terminal.getBusView().getBus() != null).forEach(connectedBefore::add);
        Map<Terminal, String> busIdBefore = new HashMap<>();
        Map<Terminal, Integer> componentBefore = new HashMap<>();
        Map<Terminal, Set<Terminal>> busTerminalsBefore = new HashMap<>();
        for (Terminal terminal : terminals) {
            Bus bus = terminal.getBusView().getBus();
            if (bus != null) {
                busIdBefore.put(terminal, bus.getId());
                componentBefore.put(terminal, bus.getConnectedComponent().getNum());
                Set<Terminal> busTerminals = new HashSet<>();
                bus.getConnectedTerminals().forEach(busTerminals::add);
                busTerminalsBefore.put(terminal, busTerminals);
            }
        }

        // what-if computation: the network must not be modified
        HypotheticalTopology topology = HypotheticalTopology.compute(network, hypothesis);
        // the changes are read before the real modification, as they describe the working variant
        Map<Terminal, TerminalChange> changes = new HashMap<>();
        terminals.forEach(terminal -> changes.put(terminal, topology.getTerminalChange(terminal)));
        Set<Terminal> changedTerminals = new HashSet<>();
        topology.getTerminalChanges().forEach(change -> changedTerminals.add(change.getTerminal()));
        Map<Terminal, String> existingBusIdAfter = new HashMap<>();
        changes.forEach((terminal, change) -> change.getExistingBusAfter().ifPresent(bus -> existingBusIdAfter.put(terminal, bus.getId())));
        Set<String> correspondingBusIds = new HashSet<>();
        for (HypotheticalBus bus : topology.getBuses()) {
            // each bus of the working variant corresponds to at most one hypothetical bus
            bus.getCurrentBus().ifPresent(currentBus -> assertTrue(correspondingBusIds.add(currentBus.getId())));
            assertEquals(bus.getCurrentBus().isEmpty(), bus.isNew());
        }
        assertEquals(descriptionBefore, describe(network), "the network has been modified by " + label);

        // real modification, on another variant
        network.getVariantManager().cloneVariant(workingVariantId, REAL_VARIANT);
        network.getVariantManager().setWorkingVariant(REAL_VARIANT);
        try {
            realModification.run();

            // same buses: same sets of terminals, voltage level by voltage level
            assertEquals(network.getBusView().getBusStream().count(), topology.getBuses().size(), "number of buses with " + label);
            for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
                Set<Set<Terminal>> expectedBuses = new HashSet<>();
                for (Bus bus : voltageLevel.getBusView().getBuses()) {
                    Set<Terminal> busTerminals = new HashSet<>();
                    bus.getConnectedTerminals().forEach(busTerminals::add);
                    expectedBuses.add(busTerminals);
                }
                Set<Set<Terminal>> actualBuses = new HashSet<>();
                for (HypotheticalBus bus : topology.getBuses(voltageLevel)) {
                    assertSame(voltageLevel, bus.getVoltageLevel());
                    actualBuses.add(new HashSet<>(bus.getConnectedTerminals()));
                }
                assertEquals(expectedBuses, actualBuses, "buses of " + voltageLevel.getId() + " with " + label);
            }

            // same connection of the terminals and same connected components (the numbering of components of the
            // same size may differ: the partitions are compared)
            assertEquals(network.getBusView().getConnectedComponents().size(), topology.getConnectedComponentCount(), "number of components with " + label);
            Map<Integer, Integer> realToHypotheticalComponent = new HashMap<>();
            Map<Integer, Integer> hypotheticalToRealComponent = new HashMap<>();
            Map<Integer, Integer> realToHypotheticalSynchronousComponent = new HashMap<>();
            Map<Integer, Integer> hypotheticalToRealSynchronousComponent = new HashMap<>();
            Set<Terminal> expectedNewlyConnected = new HashSet<>();
            Set<Terminal> expectedNewlyDisconnected = new HashSet<>();
            for (Terminal terminal : terminals) {
                Bus bus = terminal.getBusView().getBus();
                String terminalLabel = "terminal of " + terminal.getConnectable().getId() + " in " + terminal.getVoltageLevel().getId() + " with " + label;
                assertEquals(bus != null, topology.isConnected(terminal), "connection of " + terminalLabel);
                if (bus != null) {
                    int realComponent = bus.getConnectedComponent().getNum();
                    int hypotheticalComponent = topology.getConnectedComponentNum(terminal);
                    assertEquals(hypotheticalComponent, realToHypotheticalComponent.computeIfAbsent(realComponent, k -> hypotheticalComponent), "component of " + terminalLabel);
                    assertEquals(realComponent, hypotheticalToRealComponent.computeIfAbsent(hypotheticalComponent, k -> realComponent), "component of " + terminalLabel);
                    assertEquals(bus.getConnectedComponent().getSize(), topology.getConnectedComponentSize(hypotheticalComponent));
                    assertEquals(bus.isInMainConnectedComponent(), topology.isInMainConnectedComponent(terminal));
                    // synchronous components: same partition, same main one
                    int realSynchronousComponent = bus.getSynchronousComponent().getNum();
                    int hypotheticalSynchronousComponent = topology.getSynchronousComponentNum(terminal);
                    assertEquals(hypotheticalSynchronousComponent, realToHypotheticalSynchronousComponent.computeIfAbsent(realSynchronousComponent, k -> hypotheticalSynchronousComponent),
                        "synchronous component of " + terminalLabel);
                    assertEquals(realSynchronousComponent, hypotheticalToRealSynchronousComponent.computeIfAbsent(hypotheticalSynchronousComponent, k -> realSynchronousComponent),
                        "synchronous component of " + terminalLabel);
                    assertEquals(bus.isInMainSynchronousComponent(), topology.isInMainSynchronousComponent(terminal), "main synchronous component of " + terminalLabel);
                    assertEquals(bus.isInMainConnectedComponent(), topology.getBus(terminal).orElseThrow().isInMainConnectedComponent());
                    if (!connectedBefore.contains(terminal)) {
                        expectedNewlyConnected.add(terminal);
                    }
                } else {
                    assertEquals(-1, topology.getConnectedComponentNum(terminal));
                    assertEquals(-1, topology.getSynchronousComponentNum(terminal));
                    if (connectedBefore.contains(terminal)) {
                        expectedNewlyDisconnected.add(terminal);
                    }
                }
            }

            // terminal by terminal: bus and connected component number, before and after
            Set<Terminal> expectedChangedTerminals = new HashSet<>();
            for (Terminal terminal : terminals) {
                TerminalChange change = changes.get(terminal);
                String terminalLabel = "terminal of " + terminal.getConnectable().getId() + " in " + terminal.getVoltageLevel().getId() + " with " + label;
                assertSame(terminal, change.getTerminal());
                assertEquals(busIdBefore.containsKey(terminal), change.getBusBefore().isPresent(), "bus before of " + terminalLabel);
                assertEquals(componentBefore.getOrDefault(terminal, -1), change.getConnectedComponentNumBefore(), "component before of " + terminalLabel);
                assertEquals(topology.getConnectedComponentNum(terminal), change.getConnectedComponentNumAfter());
                Bus busAfter = terminal.getBusView().getBus();
                assertEquals(busAfter != null, change.getBusAfter().isPresent());
                if (busAfter == null) {
                    assertEquals(connectedBefore.contains(terminal) ? BusChangeType.NO_BUS : BusChangeType.SAME_BUS, change.getBusChangeType(), "bus change of " + terminalLabel);
                    assertFalse(existingBusIdAfter.containsKey(terminal));
                } else {
                    assertNotEquals(BusChangeType.NO_BUS, change.getBusChangeType());
                    assertEquals(change.getBusChangeType() != BusChangeType.NEW_BUS, existingBusIdAfter.containsKey(terminal));
                    Set<Terminal> busTerminalsAfter = new HashSet<>();
                    busAfter.getConnectedTerminals().forEach(busTerminalsAfter::add);
                    if (busTerminalsAfter.equals(busTerminalsBefore.get(terminal))) {
                        // the bus of the terminal connects exactly the same terminals: it is the same bus
                        assertEquals(BusChangeType.SAME_BUS, change.getBusChangeType(), "bus change of " + terminalLabel);
                        assertEquals(busIdBefore.get(terminal), existingBusIdAfter.get(terminal));
                    }
                    if (change.getBusChangeType() == BusChangeType.SAME_BUS) {
                        assertEquals(busIdBefore.get(terminal), existingBusIdAfter.get(terminal));
                    } else if (change.getBusChangeType() == BusChangeType.OTHER_EXISTING_BUS) {
                        assertNotEquals(busIdBefore.get(terminal), existingBusIdAfter.get(terminal));
                    }
                }
                assertEquals(change.getBusChangeType() != BusChangeType.SAME_BUS, change.isBusChanged());
                assertEquals(change.getConnectedComponentNumBefore() != change.getConnectedComponentNumAfter(), change.isConnectedComponentNumChanged());
                if (change.isBusChanged() || change.isConnectedComponentNumChanged()) {
                    expectedChangedTerminals.add(terminal);
                }
            }
            assertEquals(expectedChangedTerminals, changedTerminals, "changed terminals with " + label);

            // same changes compared to the initial topology
            assertEquals(expectedNewlyConnected, new HashSet<>(topology.getNewlyConnectedTerminals()), "newly connected terminals with " + label);
            assertEquals(expectedNewlyDisconnected, new HashSet<>(topology.getNewlyDisconnectedTerminals()), "newly disconnected terminals with " + label);

            // consistency of the components
            int busCount = 0;
            for (int num = 0; num < topology.getConnectedComponentCount(); num++) {
                assertEquals(topology.getConnectedComponentSize(num), topology.getConnectedComponentBuses(num).size());
                busCount += topology.getConnectedComponentSize(num);
            }
            assertEquals(topology.getBuses().size(), busCount);
        } finally {
            network.getVariantManager().setWorkingVariant(workingVariantId);
            network.getVariantManager().removeVariant(REAL_VARIANT);
        }
    }

    private static void assertSameAsRealSwitchPositions(Network network, Map<String, Boolean> switchOpen) {
        TopologyHypothesis.Builder builder = TopologyHypothesis.builder();
        switchOpen.forEach(builder::withSwitchOpen);
        assertSameAsRealModification(network, builder.build(),
            () -> switchOpen.forEach((switchId, open) -> network.getSwitch(switchId).setOpen(open)), switchOpen.toString());
    }

    @Test
    void testEmptyHypothesis() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        assertTrue(TopologyHypothesis.empty().isEmpty());
        assertSameAsRealModification(network, TopologyHypothesis.empty(), () -> { }, "no change");

        HypotheticalTopology topology = HypotheticalTopology.compute(network, TopologyHypothesis.empty());
        assertTrue(topology.getRecomputedVoltageLevels().isEmpty());
        assertTrue(topology.getNewlyConnectedTerminals().isEmpty());
        assertTrue(topology.getNewlyDisconnectedTerminals().isEmpty());
        assertFalse(topology.changesConnectedComponentCount());
        // the buses are the ones of the network
        for (HypotheticalBus bus : topology.getBuses()) {
            assertTrue(bus.getCurrentBus().isPresent());
            assertEquals(bus.getCurrentBus().orElseThrow().getConnectedTerminalCount(), bus.getConnectedTerminals().size());
        }
    }

    @Test
    void testEachSwitchToggledInNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        for (Switch aSwitch : network.getSwitches()) {
            assertSameAsRealSwitchPositions(network, Map.of(aSwitch.getId(), !aSwitch.isOpen()));
        }
    }

    @Test
    void testPairsOfSwitchesToggledInNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        List<Switch> switches = new ArrayList<>();
        network.getSwitches().forEach(switches::add);
        // every pair would be too long: a deterministic sample of pairs, in the same voltage level or not
        for (int i = 0; i < switches.size(); i++) {
            for (int j = i + 1; j < switches.size(); j += 7) {
                Switch switch1 = switches.get(i);
                Switch switch2 = switches.get(j);
                assertSameAsRealSwitchPositions(network, Map.of(switch1.getId(), !switch1.isOpen(), switch2.getId(), !switch2.isOpen()));
            }
        }
    }

    @Test
    void testOnlyTheTargetedVoltageLevelsAreRecomputed() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        Switch aSwitch = network.getSwitches().iterator().next();
        HypotheticalTopology topology = HypotheticalTopology.compute(network,
            TopologyHypothesis.builder().withSwitchOpen(aSwitch.getId(), !aSwitch.isOpen()).build());
        assertEquals(Set.of(aSwitch.getVoltageLevel()), topology.getRecomputedVoltageLevels());
        for (HypotheticalBus bus : topology.getBuses()) {
            if (bus.getVoltageLevel() != aSwitch.getVoltageLevel()) {
                // the very same bus as in the network
                assertTrue(bus.isUnchanged());
                assertTrue(bus.getCurrentBus().isPresent());
            }
        }
    }

    @Test
    void testEachEquipmentDisconnectedInBusBreakerNetwork() {
        Network network = EurostagTutorialExample1Factory.create();
        List<Connectable<?>> connectables = new ArrayList<>();
        network.getVoltageLevelStream().forEach(voltageLevel -> voltageLevel.getConnectables().forEach(connectables::add));
        for (Connectable<?> connectable : new HashSet<>(connectables)) {
            // the whole equipment
            assertSameAsRealModification(network, TopologyHypothesis.builder().withConnectableConnected(connectable, false).build(),
                () -> connectable.getTerminals().forEach(Terminal::disconnect), "disconnection of " + connectable.getId());
            // each of its terminals
            for (Terminal terminal : connectable.getTerminals()) {
                assertSameAsRealModification(network, TopologyHypothesis.builder().withTerminalConnected(terminal, false).build(),
                    terminal::disconnect, "disconnection of a terminal of " + connectable.getId());
            }
        }
    }

    @Test
    void testPairsOfEquipmentsDisconnectedInBusBreakerNetwork() {
        Network network = EurostagTutorialExample1Factory.create();
        Set<Connectable<?>> distinctConnectables = new HashSet<>();
        network.getVoltageLevelStream().forEach(voltageLevel -> voltageLevel.getConnectables().forEach(distinctConnectables::add));
        List<Connectable<?>> connectables = new ArrayList<>(distinctConnectables);
        // it covers the buses which do not exist any more once all their equipments are disconnected
        for (int i = 0; i < connectables.size(); i++) {
            for (int j = i + 1; j < connectables.size(); j++) {
                Connectable<?> connectable1 = connectables.get(i);
                Connectable<?> connectable2 = connectables.get(j);
                assertSameAsRealModification(network,
                    TopologyHypothesis.builder().withConnectableConnected(connectable1, false).withConnectableConnected(connectable2, false).build(),
                    () -> {
                        connectable1.getTerminals().forEach(Terminal::disconnect);
                        connectable2.getTerminals().forEach(Terminal::disconnect);
                    }, "disconnection of " + connectable1.getId() + " and " + connectable2.getId());
            }
        }
    }

    @Test
    void testReconnectionInBusBreakerNetwork() {
        Network network = EurostagTutorialExample1Factory.create();
        Line line1 = network.getLine("NHV1_NHV2_1");
        Line line2 = network.getLine("NHV1_NHV2_2");
        // both parallel lines are out of service in the network: two connected components
        line1.getTerminals().forEach(Terminal::disconnect);
        line2.getTerminals().forEach(Terminal::disconnect);
        assertEquals(2, network.getBusView().getConnectedComponents().size());

        TopologyHypothesis hypothesis = TopologyHypothesis.builder().withConnectableConnected(line1, true).build();
        assertSameAsRealModification(network, hypothesis, () -> line1.getTerminals().forEach(Terminal::connect), "reconnection of " + line1.getId());

        HypotheticalTopology topology = HypotheticalTopology.compute(network, hypothesis);
        assertEquals(1, topology.getConnectedComponentCount());
        assertTrue(topology.changesConnectedComponentCount());
        assertEquals(Set.of(line1), topology.getNewlyConnectedConnectables());
        assertTrue(topology.getNewlyDisconnectedConnectables().isEmpty());
        assertTrue(topology.isConnected(line1));
        assertFalse(topology.isConnected(line2));

        // side 1 of the line: no bus now, it would arrive on the existing bus of its voltage level, in the main component
        Bus busOfVoltageLevel1 = network.getVoltageLevel("VLHV1").getBusView().getBuses().iterator().next();
        TerminalChange change = topology.getTerminalChange(line1.getTerminal1());
        assertTrue(change.getBusBefore().isEmpty());
        assertEquals(BusChangeType.OTHER_EXISTING_BUS, change.getBusChangeType());
        assertEquals(busOfVoltageLevel1.getId(), change.getExistingBusAfter().orElseThrow().getId());
        assertFalse(change.getBusAfter().orElseThrow().isUnchanged());
        assertEquals(-1, change.getConnectedComponentNumBefore());
        assertEquals(0, change.getConnectedComponentNumAfter());
        // the generator stays on its bus; the two components are merged into one
        TerminalChange generatorChange = topology.getTerminalChange(network.getGenerator("GEN").getTerminal());
        TerminalChange loadChange = topology.getTerminalChange(network.getLoad("LOAD").getTerminal());
        assertEquals(BusChangeType.SAME_BUS, generatorChange.getBusChangeType());
        assertEquals(BusChangeType.SAME_BUS, loadChange.getBusChangeType());
        assertNotEquals(generatorChange.getConnectedComponentNumBefore(), loadChange.getConnectedComponentNumBefore());
        assertEquals(0, generatorChange.getConnectedComponentNumAfter());
        assertEquals(0, loadChange.getConnectedComponentNumAfter());

        // reconnecting only one side does not merge the components
        assertSameAsRealModification(network, TopologyHypothesis.builder().withTerminalConnected(line1.getTerminal1(), true).build(),
            () -> line1.getTerminal1().connect(), "reconnection of one side of " + line1.getId());
    }

    @Test
    void testIslandingInBusBreakerNetwork() {
        Network network = EurostagTutorialExample1Factory.create();
        Terminal generatorTerminal = network.getGenerator("GEN").getTerminal();
        Terminal loadTerminal = network.getLoad("LOAD").getTerminal();
        Line line1 = network.getLine("NHV1_NHV2_1");
        Line line2 = network.getLine("NHV1_NHV2_2");

        // one of the two parallel lines out: still one component
        HypotheticalTopology topology = HypotheticalTopology.compute(network, TopologyHypothesis.builder().withConnectableConnected(line1, false).build());
        assertEquals(1, topology.getConnectedComponentCount());
        assertFalse(topology.changesConnectedComponentCount());
        assertEquals(Set.of(line1), topology.getNewlyDisconnectedConnectables());

        // both lines out: the generator and the load are separated
        topology = HypotheticalTopology.compute(network,
            TopologyHypothesis.builder().withConnectableConnected(line1, false).withConnectableConnected(line2, false).build());
        assertEquals(2, topology.getConnectedComponentCount());
        assertTrue(topology.changesConnectedComponentCount());
        assertTrue(topology.isConnected(generatorTerminal));
        assertTrue(topology.isConnected(loadTerminal));
        assertNotEquals(topology.getConnectedComponentNum(generatorTerminal), topology.getConnectedComponentNum(loadTerminal));

        // both stay on their bus, but one of them leaves component 0; the lines have no bus any more
        TerminalChange generatorChange = topology.getTerminalChange(generatorTerminal);
        TerminalChange loadChange = topology.getTerminalChange(loadTerminal);
        assertEquals(BusChangeType.SAME_BUS, generatorChange.getBusChangeType());
        assertEquals(BusChangeType.SAME_BUS, loadChange.getBusChangeType());
        assertEquals(0, generatorChange.getConnectedComponentNumBefore());
        assertEquals(0, loadChange.getConnectedComponentNumBefore());
        assertTrue(generatorChange.isConnectedComponentNumChanged() != loadChange.isConnectedComponentNumChanged());
        TerminalChange lineChange = topology.getTerminalChange(line1.getTerminal1());
        assertEquals(BusChangeType.NO_BUS, lineChange.getBusChangeType());
        assertTrue(lineChange.getBusBefore().isPresent());
        assertEquals(-1, lineChange.getConnectedComponentNumAfter());
        assertTrue(lineChange.toString().contains("NO_BUS"));
    }

    @Test
    void testBusSplitInNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        boolean splitFound = false;
        for (Switch aSwitch : network.getSwitches()) {
            if (aSwitch.isOpen()) {
                continue;
            }
            VoltageLevel voltageLevel = aSwitch.getVoltageLevel();
            long busCountBefore = voltageLevel.getBusView().getBusStream().count();
            HypotheticalTopology topology = HypotheticalTopology.compute(network, TopologyHypothesis.builder().withSwitchOpen(aSwitch.getId(), true).build());
            List<HypotheticalBus> busesAfter = topology.getBuses(voltageLevel);
            if (busesAfter.size() > busCountBefore) {
                splitFound = true;
                // the largest part corresponds to the split bus, the other part is a new bus
                List<HypotheticalBus> newBuses = busesAfter.stream().filter(HypotheticalBus::isNew).toList();
                assertEquals(busesAfter.size() - busCountBefore, newBuses.size());
                for (HypotheticalBus newBus : newBuses) {
                    for (Terminal terminal : newBus.getConnectedTerminals()) {
                        TerminalChange change = topology.getTerminalChange(terminal);
                        assertEquals(BusChangeType.NEW_BUS, change.getBusChangeType());
                        assertTrue(change.getBusBefore().isPresent());
                        assertTrue(change.getExistingBusAfter().isEmpty());
                        // the terminals which stay on the split bus are at least as many
                        Bus splitBus = change.getBusBefore().orElseThrow();
                        HypotheticalBus remainingBus = busesAfter.stream()
                            .filter(bus -> bus.getCurrentBus().map(current -> current.getId().equals(splitBus.getId())).orElse(false))
                            .findFirst().orElseThrow();
                        assertTrue(remainingBus.getConnectedTerminals().size() >= newBus.getConnectedTerminals().size());
                        assertFalse(remainingBus.isUnchanged());
                    }
                }
            }
        }
        assertTrue(splitFound, "no switch splitting a bus in the test network");
    }

    @Test
    void testEachEquipmentDisconnectedInNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        Set<Connectable<?>> connectables = new HashSet<>();
        network.getVoltageLevelStream().forEach(voltageLevel -> voltageLevel.getConnectables().forEach(connectables::add));
        for (Connectable<?> connectable : connectables) {
            // the whole equipment: the same switches as a real disconnection are opened
            assertSameAsRealModification(network, TopologyHypothesis.builder().withConnectableConnected(connectable, false).build(),
                connectable::disconnect, "disconnection of " + connectable.getId());
            // each of its terminals
            for (Terminal terminal : connectable.getTerminals()) {
                assertSameAsRealModification(network, TopologyHypothesis.builder().withTerminalConnected(terminal, false).build(),
                    terminal::disconnect, "disconnection of a terminal of " + connectable.getId());
            }
        }
    }

    @Test
    void testDisconnectionAndReconnectionOfALineInNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        Line line = network.getLines().iterator().next();
        assertTrue(line.getTerminal1().isConnected());

        // the disconnection is translated into switches to open
        HypotheticalTopology topology = HypotheticalTopology.compute(network, TopologyHypothesis.builder().withConnectableConnected(line, false).build());
        assertFalse(topology.isConnected(line));
        assertFalse(topology.getSwitchPositions().isEmpty());
        assertTrue(topology.getSwitchPositions().values().stream().allMatch(open -> open));
        assertTrue(topology.getUnfeasibleConnectionChanges().isEmpty());
        assertTrue(topology.getNewlyDisconnectedConnectables().contains(line));
        assertEquals(BusChangeType.NO_BUS, topology.getTerminalChange(line.getTerminal1()).getBusChangeType());

        // the line is really disconnected, then its reconnection is evaluated and compared to a real one
        assertTrue(line.disconnect());
        assertFalse(line.getTerminal1().isConnected());
        TopologyHypothesis reconnection = TopologyHypothesis.builder().withConnectableConnected(line, true).build();
        assertSameAsRealModification(network, reconnection, line::connect, "reconnection of " + line.getId());
        topology = HypotheticalTopology.compute(network, reconnection);
        assertTrue(topology.isConnected(line));
        assertFalse(topology.getSwitchPositions().isEmpty());
        assertTrue(topology.getSwitchPositions().values().stream().noneMatch(open -> open));
        assertEquals(Set.of(line), topology.getNewlyConnectedConnectables());
        // one side only
        assertSameAsRealModification(network, TopologyHypothesis.builder().withTerminalConnected(line.getTerminal1(), true).build(),
            () -> line.getTerminal1().connect(), "reconnection of one side of " + line.getId());
    }

    @Test
    void testUnfeasibleDisconnectionInNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        Line line = network.getLines().iterator().next();
        // no switch may be operated: the disconnection is not possible and nothing changes, as for a real one
        TopologyHypothesis hypothesis = TopologyHypothesis.builder().withConnectableConnected(line, false, aSwitch -> false).build();
        assertSameAsRealModification(network, hypothesis, () -> line.disconnect(aSwitch -> false), "impossible disconnection of " + line.getId());
        HypotheticalTopology topology = HypotheticalTopology.compute(network, hypothesis);
        assertEquals(1, topology.getUnfeasibleConnectionChanges().size());
        assertTrue(topology.isConnected(line));
        assertTrue(topology.getTerminalChanges().isEmpty());
    }

    @Test
    void testUnknownSwitch() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        TopologyHypothesis hypothesis = TopologyHypothesis.builder().withSwitchOpen("unknown", true).build();
        assertThrows(IllegalArgumentException.class, () -> HypotheticalTopology.compute(network, hypothesis));
    }
}
