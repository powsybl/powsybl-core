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
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.VariantManagerConstants;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import com.powsybl.iidm.network.util.HypotheticalConnectivity;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that the hypothetical topology gives the same answers as the network on which the modifications are really
 * applied (on another variant).
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class HypotheticalConnectivityTest {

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

    private static Map<String, Boolean> getSwitchPositions(Network network) {
        Map<String, Boolean> positions = new HashMap<>();
        network.getSwitchStream().forEach(sw -> positions.put(sw.getId(), sw.isOpen()));
        return positions;
    }

    private static Set<String> getBusIds(Network network) {
        Set<String> busIds = new HashSet<>();
        network.getBusView().getBusStream().forEach(bus -> busIds.add(bus.getId()));
        return busIds;
    }

    /**
     * Compares the hypothetical connectivity computed on the initial variant to the bus view of a variant on which the
     * switch positions are really applied.
     */
    private static void assertSameAsRealModification(Network network, Map<String, Boolean> switchOpen) {
        Map<String, Boolean> initialPositions = getSwitchPositions(network);
        Set<String> initialBusIds = getBusIds(network);
        List<Terminal> terminals = getTerminals(network);

        // what-if computation, on the initial variant
        HypotheticalConnectivity connectivity = HypotheticalConnectivity.compute(network, switchOpen, Set.of());
        Map<VoltageLevel, List<List<Terminal>>> hypotheticalBuses = new HashMap<>();
        for (String switchId : switchOpen.keySet()) {
            VoltageLevel voltageLevel = network.getSwitch(switchId).getVoltageLevel();
            hypotheticalBuses.put(voltageLevel, voltageLevel.computeBusViewTopology(sw -> switchOpen.getOrDefault(sw.getId(), sw.isOpen())));
        }

        // the network has not been modified
        assertEquals(initialPositions, getSwitchPositions(network));
        assertEquals(initialBusIds, getBusIds(network));

        // real modification, on another variant
        network.getVariantManager().cloneVariant(VariantManagerConstants.INITIAL_VARIANT_ID, REAL_VARIANT);
        network.getVariantManager().setWorkingVariant(REAL_VARIANT);
        try {
            switchOpen.forEach((switchId, open) -> network.getSwitch(switchId).setOpen(open));

            // same buses in the voltage levels of the switches
            hypotheticalBuses.forEach((voltageLevel, buses) -> {
                Set<Set<Terminal>> expectedBuses = new HashSet<>();
                for (Bus bus : voltageLevel.getBusView().getBuses()) {
                    Set<Terminal> busTerminals = new HashSet<>();
                    bus.getConnectedTerminals().forEach(busTerminals::add);
                    expectedBuses.add(busTerminals);
                }
                Set<Set<Terminal>> actualBuses = new HashSet<>();
                buses.forEach(bus -> actualBuses.add(new HashSet<>(bus)));
                assertEquals(expectedBuses, actualBuses, "buses of " + voltageLevel.getId() + " with " + switchOpen);
            });

            // same connection of the terminals and same connected components (the numbering of components of the
            // same size may differ: the partitions are compared)
            assertEquals(network.getBusView().getConnectedComponents().size(), connectivity.getConnectedComponentCount(), "number of components with " + switchOpen);
            Map<Integer, Integer> realToHypotheticalComponent = new HashMap<>();
            Map<Integer, Integer> hypotheticalToRealComponent = new HashMap<>();
            for (Terminal terminal : terminals) {
                Bus bus = terminal.getBusView().getBus();
                assertEquals(bus != null, connectivity.isConnected(terminal), "connection of a terminal of " + terminal.getConnectable().getId() + " with " + switchOpen);
                if (bus != null) {
                    int realComponent = bus.getConnectedComponent().getNum();
                    int hypotheticalComponent = connectivity.getConnectedComponentNum(terminal);
                    assertEquals(hypotheticalComponent, realToHypotheticalComponent.computeIfAbsent(realComponent, k -> hypotheticalComponent));
                    assertEquals(realComponent, hypotheticalToRealComponent.computeIfAbsent(hypotheticalComponent, k -> realComponent));
                    assertEquals(bus.getConnectedComponent().getSize(), connectivity.getConnectedComponentSize(hypotheticalComponent));
                    assertEquals(bus.isInMainConnectedComponent(), connectivity.isInMainConnectedComponent(terminal));
                } else {
                    assertEquals(-1, connectivity.getConnectedComponentNum(terminal));
                }
            }
        } finally {
            network.getVariantManager().setWorkingVariant(VariantManagerConstants.INITIAL_VARIANT_ID);
            network.getVariantManager().removeVariant(REAL_VARIANT);
        }
    }

    @Test
    void testNoModification() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        assertSameAsRealModification(network, Map.of());
    }

    @Test
    void testEachSwitchToggledInNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        for (Switch aSwitch : network.getSwitches()) {
            assertSameAsRealModification(network, Map.of(aSwitch.getId(), !aSwitch.isOpen()));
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
                assertSameAsRealModification(network, Map.of(switch1.getId(), !switch1.isOpen(), switch2.getId(), !switch2.isOpen()));
            }
        }
    }

    @Test
    void testDisconnectedEquipmentsInBusBreakerNetwork() {
        Network network = EurostagTutorialExample1Factory.create();
        Terminal generatorTerminal = network.getGenerator("GEN").getTerminal();
        Terminal loadTerminal = network.getLoad("LOAD").getTerminal();

        HypotheticalConnectivity connectivity = HypotheticalConnectivity.compute(network, Map.of(), Set.of());
        assertEquals(1, connectivity.getConnectedComponentCount());
        assertEquals(connectivity.getConnectedComponentNum(generatorTerminal), connectivity.getConnectedComponentNum(loadTerminal));

        // one of the two parallel lines out: still one component
        connectivity = HypotheticalConnectivity.compute(network, Map.of(), Set.of("NHV1_NHV2_1"));
        assertEquals(1, connectivity.getConnectedComponentCount());

        // both lines out: the generator and the load are separated, as when the lines are really disconnected
        connectivity = HypotheticalConnectivity.compute(network, Map.of(), Set.of("NHV1_NHV2_1", "NHV1_NHV2_2"));
        assertEquals(2, connectivity.getConnectedComponentCount());
        assertTrue(connectivity.isConnected(generatorTerminal));
        assertTrue(connectivity.isConnected(loadTerminal));
        assertNotEquals(connectivity.getConnectedComponentNum(generatorTerminal), connectivity.getConnectedComponentNum(loadTerminal));
        assertFalse(connectivity.isInMainConnectedComponent(generatorTerminal) && connectivity.isInMainConnectedComponent(loadTerminal));

        network.getLine("NHV1_NHV2_1").disconnect();
        network.getLine("NHV1_NHV2_2").disconnect();
        assertEquals(network.getBusView().getConnectedComponents().size(), connectivity.getConnectedComponentCount());
    }

    @Test
    void testUnknownSwitch() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        Map<String, Boolean> switchOpen = Map.of("unknown", true);
        Set<String> noDisconnectedEquipment = Set.of();
        assertThrows(IllegalArgumentException.class, () -> HypotheticalConnectivity.compute(network, switchOpen, noDisconnectedEquipment));
    }
}
