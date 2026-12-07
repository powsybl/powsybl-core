/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.impl;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Component;
import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.DefaultTopologyVisitor;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.TopologyKind;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import com.powsybl.iidm.network.util.HypotheticalTopology;
import com.powsybl.iidm.network.util.TopologyHypothesis;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The hypothetical bus/breaker view is compared to the bus/breaker view of a variant on which the hypothesis is
 * really applied: the retained attribute of the switches is set, the switches are operated and the branches are
 * connected.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class HypotheticalBusBreakerViewTest {

    private static final String REAL_VARIANT = "real";

    private static String terminalKey(Terminal terminal) {
        return terminal.getConnectable().getId() + "/" + terminal.getConnectable().getTerminals().indexOf(terminal);
    }

    private static List<Terminal> getTerminals(VoltageLevel voltageLevel) {
        List<Terminal> terminals = new ArrayList<>();
        for (Connectable<?> connectable : voltageLevel.getConnectables()) {
            for (Terminal terminal : connectable.getTerminals()) {
                if (terminal.getVoltageLevel() == voltageLevel) {
                    terminals.add(terminal);
                }
            }
        }
        return terminals;
    }

    private static String describe(Bus bus) {
        Set<String> terminals = new TreeSet<>();
        bus.getConnectedTerminals().forEach(terminal -> terminals.add(terminalKey(terminal)));
        // what a visitor sees must be consistent with the terminals
        List<String> visited = new ArrayList<>();
        bus.visitConnectedEquipments(new DefaultTopologyVisitor() {
            @Override
            public void visitLine(Line line, TwoSides side) {
                visited.add(line.getId() + side);
            }

            @Override
            public void visitGenerator(Generator generator) {
                visited.add(generator.getId());
            }

            @Override
            public void visitLoad(Load load) {
                visited.add(load.getId());
            }
        });
        visited.sort(null);
        Component connectedComponent = bus.getConnectedComponent();
        Component synchronousComponent = bus.getSynchronousComponent();
        return bus.getId() + " " + terminals + " visited=" + visited
            + " cc=" + (connectedComponent != null ? connectedComponent.getNum() + "/" + connectedComponent.getSize() : "none")
            + " sc=" + (synchronousComponent != null ? synchronousComponent.getNum() + "/" + synchronousComponent.getSize() : "none")
            + " main=" + (connectedComponent != null && bus.isInMainConnectedComponent());
    }

    private static Set<String> describeReal(Network network) {
        Set<String> description = new TreeSet<>();
        for (Bus bus : network.getBusBreakerView().getBuses()) {
            description.add("BUS " + describe(bus));
        }
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            for (Switch aSwitch : voltageLevel.getBusBreakerView().getSwitches()) {
                Bus bus1 = voltageLevel.getBusBreakerView().getBus1(aSwitch.getId());
                Bus bus2 = voltageLevel.getBusBreakerView().getBus2(aSwitch.getId());
                description.add("SWITCH " + aSwitch.getId() + " " + (bus1 != null ? bus1.getId() : "none") + " " + (bus2 != null ? bus2.getId() : "none") + " open=" + aSwitch.isOpen());
            }
        }
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            for (Terminal terminal : getTerminals(voltageLevel)) {
                Bus bus = terminal.getBusBreakerView().getBus();
                description.add("TERMINAL " + terminalKey(terminal) + " " + (bus != null ? bus.getId() : "none"));
            }
        }
        return description;
    }

    private static Set<String> describeHypothetical(Network network, HypotheticalTopology topology) {
        Set<String> description = new TreeSet<>();
        for (Bus bus : topology.getBuses()) {
            description.add("BUS " + describe(bus));
        }
        for (String switchId : topology.getSwitchIds()) {
            Optional<HypotheticalTopology.HypotheticalBus> bus1 = topology.getSwitchBus1(switchId);
            Optional<HypotheticalTopology.HypotheticalBus> bus2 = topology.getSwitchBus2(switchId);
            description.add("SWITCH " + switchId + " " + bus1.map(Bus::getId).orElse("none") + " " + bus2.map(Bus::getId).orElse("none")
                + " open=" + topology.isOpen(network.getSwitch(switchId)));
        }
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            for (Terminal terminal : getTerminals(voltageLevel)) {
                description.add("TERMINAL " + terminalKey(terminal) + " " + topology.getBus(terminal).map(Bus::getId).orElse("none"));
            }
        }
        return description;
    }

    /**
     * @param retainedSwitchIds the retained switches of the voltage levels with a node/breaker topology
     */
    private static void assertSameAsRealModification(Network network, TopologyHypothesis hypothesis, Set<String> retainedSwitchIds, Consumer<Network> realModification) {
        String initialVariant = network.getVariantManager().getWorkingVariantId();
        HypotheticalTopology topology = HypotheticalTopology.computeBusBreakerView(network, hypothesis, aSwitch -> retainedSwitchIds.contains(aSwitch.getId()));
        assertTrue(topology.isBusBreakerView());
        Set<String> hypothetical = describeHypothetical(network, topology);

        network.getVariantManager().cloneVariant(initialVariant, REAL_VARIANT);
        network.getVariantManager().setWorkingVariant(REAL_VARIANT);
        try {
            network.getSwitchStream()
                .filter(aSwitch -> aSwitch.getVoltageLevel().getTopologyKind() == TopologyKind.NODE_BREAKER)
                .forEach(aSwitch -> aSwitch.setRetained(retainedSwitchIds.contains(aSwitch.getId())));
            realModification.accept(network);
            Set<String> real = describeReal(network);
            assertEquals(String.join("\n", real), String.join("\n", hypothetical));
        } finally {
            network.getVariantManager().setWorkingVariant(initialVariant);
            network.getVariantManager().removeVariant(REAL_VARIANT);
        }
    }

    @Test
    void testNodeBreakerNetworkWithoutRetainedSwitch() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        assertSameAsRealModification(network, TopologyHypothesis.empty(), Set.of(), n -> { });
    }

    @Test
    void testNodeBreakerNetworkWithTheSwitchesOfTheNetworkRetained() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        Set<String> retained = new TreeSet<>();
        network.getSwitchStream().filter(Switch::isRetained).forEach(aSwitch -> retained.add(aSwitch.getId()));
        assertSameAsRealModification(network, TopologyHypothesis.empty(), retained, n -> { });
    }

    @Test
    void testEachSwitchRetainedAndToggledInNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        for (Switch aSwitch : network.getSwitches()) {
            String switchId = aSwitch.getId();
            boolean open = !aSwitch.isOpen();
            // retained only
            assertSameAsRealModification(network, TopologyHypothesis.empty(), Set.of(switchId), n -> { });
            // retained and operated
            assertSameAsRealModification(network, TopologyHypothesis.builder().withSwitchOpen(switchId, open).build(), Set.of(switchId),
                n -> n.getSwitch(switchId).setOpen(open));
            // operated without being retained
            assertSameAsRealModification(network, TopologyHypothesis.builder().withSwitchOpen(switchId, open).build(), Set.of(),
                n -> n.getSwitch(switchId).setOpen(open));
        }
    }

    @Test
    void testLineReconnectedInNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        for (Line line : network.getLines()) {
            line.disconnect();
            assertFalse(line.getTerminal1().isConnected());
            assertSameAsRealModification(network, TopologyHypothesis.builder().withConnectableConnected(line, true).build(), Set.of(),
                n -> n.getLine(line.getId()).connect());
            line.connect();
        }
    }

    @Test
    void testBusBreakerNetwork() {
        Network network = EurostagTutorialExample1Factory.create();
        assertSameAsRealModification(network, TopologyHypothesis.empty(), Set.of(), n -> { });
        // a line is disconnected, then considered as reconnected
        Line line = network.getLine("NHV1_NHV2_1");
        assertSameAsRealModification(network, TopologyHypothesis.builder().withConnectableConnected(line, false).build(), Set.of(),
            n -> n.getLine("NHV1_NHV2_1").disconnect());
        line.disconnect();
        assertSameAsRealModification(network, TopologyHypothesis.empty(), Set.of(), n -> { });
        assertSameAsRealModification(network, TopologyHypothesis.builder().withConnectableConnected(line, true).build(), Set.of(),
            n -> n.getLine("NHV1_NHV2_1").connect());
        // both lines lost: two components
        Line line2 = network.getLine("NHV1_NHV2_2");
        assertSameAsRealModification(network, TopologyHypothesis.builder().withConnectableConnected(line2, false).build(), Set.of(),
            n -> n.getLine("NHV1_NHV2_2").disconnect());
    }

    @Test
    void testBusBreakerNetworkWithSwitches() {
        Network network = EurostagTutorialExample1Factory.create();
        // a second configured bus linked by a switch, with a load moved onto it
        VoltageLevel voltageLevel = network.getVoltageLevel("VLLOAD");
        voltageLevel.getBusBreakerView().newBus().setId("NLOAD2").add();
        voltageLevel.getBusBreakerView().newSwitch().setId("COUPLER").setBus1("NLOAD").setBus2("NLOAD2").setOpen(false).add();
        voltageLevel.newLoad().setId("LOAD2").setBus("NLOAD2").setP0(10).setQ0(1).add();
        assertSameAsRealModification(network, TopologyHypothesis.empty(), Set.of(), n -> { });
        assertSameAsRealModification(network, TopologyHypothesis.builder().withSwitchOpen("COUPLER", true).build(), Set.of(),
            n -> n.getSwitch("COUPLER").setOpen(true));
        network.getSwitch("COUPLER").setOpen(true);
        assertSameAsRealModification(network, TopologyHypothesis.builder().withSwitchOpen("COUPLER", false).build(), Set.of(),
            n -> n.getSwitch("COUPLER").setOpen(false));
    }

    @Test
    void testHypotheticalBus() {
        Network network = EurostagTutorialExample1Factory.create();
        HypotheticalTopology topology = HypotheticalTopology.computeBusBreakerView(network, TopologyHypothesis.empty(), aSwitch -> false);
        Bus bus = topology.getBus(network.getLoad("LOAD").getTerminal()).orElseThrow();
        assertEquals("NLOAD", bus.getId());
        assertEquals(network.getBusBreakerView().getBus("NLOAD").getV(), bus.getV(), 0.0);
        // the state is the one of the corresponding bus of the network
        bus.setV(151.0);
        assertEquals(151.0, network.getBusBreakerView().getBus("NLOAD").getV(), 0.0);
        assertThrows(UnsupportedOperationException.class, () -> bus.setProperty("key", "value"));
        assertFalse(topology.getBusViewTopology().isBusBreakerView());
        assertEquals(List.of(network.getLoad("LOAD")), bus.getLoadStream().toList());
        assertThrows(IllegalArgumentException.class, () -> topology.getSwitchBus1("unknown"));
    }
}
