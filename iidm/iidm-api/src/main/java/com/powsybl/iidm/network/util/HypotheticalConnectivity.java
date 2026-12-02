/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.util;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.HvdcLine;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.ThreeWindingsTransformer;
import com.powsybl.iidm.network.TieLine;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.math.graph.GraphUtil;
import gnu.trove.list.array.TIntArrayList;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Connectivity that a network would have if some switches were in other positions and some equipments were
 * disconnected, computed <b>without modifying the network</b>.
 * <p>
 * It answers, for the bus view, the questions which otherwise require to apply the modifications on the network
 * (or on a variant of it): would a terminal be connected? how many connected components would there be? would two
 * terminals be in the same connected component?
 * <p>
 * The bus view topology is computed again only in the voltage levels of the switches whose position is given; the
 * calculated buses of the working variant are used for the other ones. The connected components are then computed
 * on the whole network, as {@code Network.getBusView().getConnectedComponents()} does.
 * <p>
 * Limits of this first version: the detailed DC model (DC nodes, DC lines, AC/DC converters) is not taken into
 * account, and a disconnected equipment is only removed from the links between buses (the validity of the buses it
 * is connected to is not evaluated again).
 * <p>
 * Depends on the working variant at the time of the computation.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class HypotheticalConnectivity {

    private static final int NOT_CONNECTED = -1;

    // hypothetical buses of the voltage levels computed again: terminal -> bus number
    private final Map<Terminal, Integer> terminalToBusNum;
    private final Set<VoltageLevel> recomputedVoltageLevels;
    // buses of the working variant, for the other voltage levels: bus id -> bus number
    private final Map<String, Integer> busIdToBusNum;
    private final int[] componentNumber;
    private final int[] componentSize;

    private HypotheticalConnectivity(Map<Terminal, Integer> terminalToBusNum, Set<VoltageLevel> recomputedVoltageLevels,
                                     Map<String, Integer> busIdToBusNum, int[] componentNumber, int[] componentSize) {
        this.terminalToBusNum = terminalToBusNum;
        this.recomputedVoltageLevels = recomputedVoltageLevels;
        this.busIdToBusNum = busIdToBusNum;
        this.componentNumber = componentNumber;
        this.componentSize = componentSize;
    }

    /**
     * @param network                 the network, which is not modified
     * @param switchOpen              hypothetical positions of some switches (switch id -> open). The other switches
     *                                keep their position.
     * @param disconnectedEquipments  ids of the lines, tie lines, transformers and HVDC lines considered as out of
     *                                service
     */
    public static HypotheticalConnectivity compute(Network network, Map<String, Boolean> switchOpen, Set<String> disconnectedEquipments) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(switchOpen);
        Objects.requireNonNull(disconnectedEquipments);

        // 1. buses: hypothetical ones in the voltage levels of the given switches, current ones elsewhere
        Set<VoltageLevel> recomputedVoltageLevels = new HashSet<>();
        for (String switchId : switchOpen.keySet()) {
            Switch aSwitch = network.getSwitch(switchId);
            if (aSwitch == null) {
                throw new IllegalArgumentException("Switch '" + switchId + "' not found");
            }
            recomputedVoltageLevels.add(aSwitch.getVoltageLevel());
        }
        Map<Terminal, Integer> terminalToBusNum = new IdentityHashMap<>();
        Map<String, Integer> busIdToBusNum = new HashMap<>();
        int busCount = 0;
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            if (recomputedVoltageLevels.contains(voltageLevel)) {
                List<List<Terminal>> buses = voltageLevel.computeBusViewTopology(sw -> switchOpen.getOrDefault(sw.getId(), sw.isOpen()));
                for (List<Terminal> busTerminals : buses) {
                    for (Terminal terminal : busTerminals) {
                        terminalToBusNum.put(terminal, busCount);
                    }
                    busCount++;
                }
            } else {
                for (Bus bus : voltageLevel.getBusView().getBuses()) {
                    busIdToBusNum.put(bus.getId(), busCount++);
                }
            }
        }

        // 2. links between buses, as the connected components manager of the network builds them
        HypotheticalConnectivity connectivity = new HypotheticalConnectivity(terminalToBusNum, recomputedVoltageLevels, busIdToBusNum, null, null);
        TIntArrayList[] adjacencyList = new TIntArrayList[busCount];
        for (int i = 0; i < busCount; i++) {
            adjacencyList[i] = new TIntArrayList(3);
        }
        for (Line line : network.getLines()) {
            if (!disconnectedEquipments.contains(line.getId())) {
                connectivity.addLink(line.getTerminal1(), line.getTerminal2(), adjacencyList);
            }
        }
        for (TieLine tieLine : network.getTieLines()) {
            if (!disconnectedEquipments.contains(tieLine.getId())) {
                connectivity.addLink(tieLine.getBoundaryLine1().getTerminal(), tieLine.getBoundaryLine2().getTerminal(), adjacencyList);
            }
        }
        for (TwoWindingsTransformer transformer : network.getTwoWindingsTransformers()) {
            if (!disconnectedEquipments.contains(transformer.getId())) {
                connectivity.addLink(transformer.getTerminal1(), transformer.getTerminal2(), adjacencyList);
            }
        }
        for (ThreeWindingsTransformer transformer : network.getThreeWindingsTransformers()) {
            if (!disconnectedEquipments.contains(transformer.getId())) {
                Terminal terminal1 = transformer.getLeg1().getTerminal();
                Terminal terminal2 = transformer.getLeg2().getTerminal();
                Terminal terminal3 = transformer.getLeg3().getTerminal();
                connectivity.addLink(terminal1, terminal2, adjacencyList);
                connectivity.addLink(terminal1, terminal3, adjacencyList);
                connectivity.addLink(terminal2, terminal3, adjacencyList);
            }
        }
        for (HvdcLine hvdcLine : network.getHvdcLines()) {
            if (!disconnectedEquipments.contains(hvdcLine.getId())) {
                connectivity.addLink(hvdcLine.getConverterStation1().getTerminal(), hvdcLine.getConverterStation2().getTerminal(), adjacencyList);
            }
        }

        // 3. connected components (numbered by decreasing size, as the ones of the network)
        GraphUtil.ConnectedComponentsComputationResult result = GraphUtil.computeConnectedComponents(adjacencyList);
        return new HypotheticalConnectivity(terminalToBusNum, recomputedVoltageLevels, busIdToBusNum, result.getComponentNumber(), result.getComponentSize());
    }

    private void addLink(Terminal terminal1, Terminal terminal2, TIntArrayList[] adjacencyList) {
        int busNum1 = getBusNum(terminal1);
        int busNum2 = getBusNum(terminal2);
        if (busNum1 != NOT_CONNECTED && busNum2 != NOT_CONNECTED) {
            adjacencyList[busNum1].add(busNum2);
            adjacencyList[busNum2].add(busNum1);
        }
    }

    private int getBusNum(Terminal terminal) {
        if (recomputedVoltageLevels.contains(terminal.getVoltageLevel())) {
            return terminalToBusNum.getOrDefault(terminal, NOT_CONNECTED);
        }
        Bus bus = terminal.getBusView().getBus();
        return bus != null ? busIdToBusNum.get(bus.getId()) : NOT_CONNECTED;
    }

    /**
     * Whether the terminal would be connected to a bus of the bus view
     */
    public boolean isConnected(Terminal terminal) {
        return getBusNum(Objects.requireNonNull(terminal)) != NOT_CONNECTED;
    }

    /**
     * Number of the connected component the terminal would be in (0 being the largest one), -1 if it would not be
     * connected to a bus of the bus view
     */
    public int getConnectedComponentNum(Terminal terminal) {
        int busNum = getBusNum(Objects.requireNonNull(terminal));
        return busNum != NOT_CONNECTED ? componentNumber[busNum] : NOT_CONNECTED;
    }

    /**
     * Whether the terminal would be in the largest connected component
     */
    public boolean isInMainConnectedComponent(Terminal terminal) {
        return getConnectedComponentNum(terminal) == 0;
    }

    /**
     * Number of connected components that the bus view would have
     */
    public int getConnectedComponentCount() {
        return componentSize.length;
    }

    /**
     * Number of buses of the given connected component
     */
    public int getConnectedComponentSize(int connectedComponentNum) {
        return componentSize[connectedComponentNum];
    }
}
