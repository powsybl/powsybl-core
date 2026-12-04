/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.util;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Connectable;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Bus view topology that a network would have under a {@link TopologyHypothesis} (other positions of switches,
 * connections and disconnections of terminals or equipments), computed <b>without modifying the network</b>.
 * <p>
 * The caller does not have to care about the kind of topology of the voltage levels: a connection or a disconnection
 * is translated here into an attribute of the terminal or into the switches a real connection would operate.
 * <p>
 * It describes everything which otherwise requires to apply the changes on the network (or on a variant of it) and to
 * read it back:
 * <ul>
 *     <li>the buses of the bus view, with the terminals connected to each of them;</li>
 *     <li>for each terminal, whether it would be connected, and to which bus;</li>
 *     <li>the connected components: their number, their size, their buses, the component of each bus and terminal,
 *     and the main one; the synchronous component of each bus and terminal;</li>
 *     <li>what would change compared to the current topology, terminal by terminal (i.e. for each side of each
 *     equipment): the bus it is connected to now, and whether it would stay on this bus, move to another existing
 *     bus, be on a new bus or on no bus at all; its connected component number now and afterwards. See
 *     {@link TerminalChange};</li>
 *     <li>the terminals and the equipments which would get connected or disconnected, and the voltage levels whose
 *     buses have been computed again.</li>
 * </ul>
 * The bus view topology is computed again only in the voltage levels targeted by the hypothesis; the calculated buses
 * of the working variant are used for the other ones. The connected components are then computed on the whole
 * network, as {@code Network.getBusView().getConnectedComponents()} does.
 * <p>
 * Limits of this first version: the detailed DC model (DC nodes, DC lines, AC/DC converters) is not taken into
 * account, and the whole connected components computation is done at each call.
 * <p>
 * The buses of the hypothetical bus view are not IIDM buses: they are described relatively to the buses of the working
 * variant (see {@link HypotheticalBus#getCurrentBus()}).
 * <p>
 * This object is a snapshot: it depends on the working variant at the time of the computation, and must not be used
 * once the network topology has been modified.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class HypotheticalTopology {

    /**
     * A bus of the hypothetical bus view
     */
    public final class HypotheticalBus {

        private final int num;
        private final VoltageLevel voltageLevel;
        // terminals of the bus when it has been computed again (null otherwise)
        private final List<Terminal> terminals;
        // bus of the working variant this bus corresponds to (null for a new bus)
        private Bus currentBus;
        private boolean unchanged;

        private HypotheticalBus(int num, VoltageLevel voltageLevel, List<Terminal> terminals, Bus currentBus) {
            this.num = num;
            this.voltageLevel = voltageLevel;
            this.terminals = terminals;
            this.currentBus = currentBus;
            this.unchanged = currentBus != null;
        }

        /**
         * Number of the bus in this hypothetical topology, from 0 to the number of buses - 1
         */
        public int getNum() {
            return num;
        }

        public VoltageLevel getVoltageLevel() {
            return voltageLevel;
        }

        /**
         * Terminals connected to this bus
         */
        public List<Terminal> getConnectedTerminals() {
            if (terminals != null) {
                return terminals;
            }
            List<Terminal> connectedTerminals = new ArrayList<>();
            currentBus.getConnectedTerminals().forEach(connectedTerminals::add);
            return connectedTerminals;
        }

        /**
         * The bus of the working variant this bus corresponds to, empty if it is a new bus.
         * <p>
         * In a voltage level whose topology has not been computed again, it is the very same bus. In a voltage level
         * targeted by the hypothesis, it is the current bus sharing the most terminals with this one (each current
         * bus corresponding to at most one hypothetical bus): when a bus is split, its largest part corresponds to it
         * and the other parts are new buses; when two buses are merged, the result corresponds to the one bringing
         * the most terminals.
         */
        public Optional<Bus> getCurrentBus() {
            return Optional.ofNullable(currentBus);
        }

        /**
         * Whether this bus corresponds to a bus of the working variant and connects exactly the same terminals
         */
        public boolean isUnchanged() {
            return unchanged;
        }

        /**
         * Whether this bus corresponds to no bus of the working variant
         */
        public boolean isNew() {
            return currentBus == null;
        }

        /**
         * Number of the connected component of this bus, 0 being the largest one
         */
        public int getConnectedComponentNum() {
            return componentNumber[num];
        }

        public boolean isInMainConnectedComponent() {
            return componentNumber[num] == 0;
        }

        /**
         * Number of the synchronous component of this bus, 0 being the largest one
         */
        public int getSynchronousComponentNum() {
            return synchronousComponentNumber[num];
        }

        public boolean isInMainSynchronousComponent() {
            return synchronousComponentNumber[num] == 0;
        }

        @Override
        public String toString() {
            return "HypotheticalBus(" + voltageLevel.getId() + ", " + num + ")";
        }
    }

    private final List<HypotheticalBus> buses = new ArrayList<>();
    private final Map<VoltageLevel, List<HypotheticalBus>> recomputedBuses = new IdentityHashMap<>();
    // in the voltage levels computed again: terminal -> bus
    private final Map<Terminal, HypotheticalBus> terminalToBus = new IdentityHashMap<>();
    // in the other voltage levels: id of the bus of the working variant -> bus
    private final Map<String, HypotheticalBus> currentBusIdToBus = new HashMap<>();
    private final List<Terminal> newlyConnectedTerminals = new ArrayList<>();
    private final List<Terminal> newlyDisconnectedTerminals = new ArrayList<>();
    // the hypothesis once translated: positions of switches (switch id -> open) and connection status of terminals
    private final Map<String, Boolean> switchOpen = new LinkedHashMap<>();
    private final Map<Terminal, Boolean> terminalConnected = new IdentityHashMap<>();
    private final List<TopologyHypothesis.ConnectionChange> unfeasibleConnectionChanges = new ArrayList<>();
    private final Network network;
    private int[] componentNumber;
    private int[] componentSize;
    private int[] synchronousComponentNumber;

    private HypotheticalTopology(Network network) {
        this.network = network;
    }

    /**
     * @param network    the network, which is not modified
     * @param hypothesis the topological changes to consider
     */
    public static HypotheticalTopology compute(Network network, TopologyHypothesis hypothesis) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(hypothesis);
        HypotheticalTopology topology = new HypotheticalTopology(network);

        // 1. translation of the hypothesis into positions of switches and connection status of terminals
        topology.resolve(hypothesis);

        // 2. voltage levels whose bus view topology has to be computed again
        Set<VoltageLevel> voltageLevelsToRecompute = Collections.newSetFromMap(new IdentityHashMap<>());
        for (String switchId : topology.switchOpen.keySet()) {
            Switch aSwitch = network.getSwitch(switchId);
            if (aSwitch == null) {
                throw new IllegalArgumentException("Switch '" + switchId + "' not found");
            }
            voltageLevelsToRecompute.add(aSwitch.getVoltageLevel());
        }
        topology.terminalConnected.keySet().forEach(terminal -> voltageLevelsToRecompute.add(terminal.getVoltageLevel()));

        // 3. buses: hypothetical ones in these voltage levels, current ones elsewhere
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            if (voltageLevelsToRecompute.contains(voltageLevel)) {
                List<HypotheticalBus> voltageLevelBuses = new ArrayList<>();
                List<List<Terminal>> busesTerminals = voltageLevel.computeBusViewTopology(
                    aSwitch -> topology.switchOpen.getOrDefault(aSwitch.getId(), aSwitch.isOpen()),
                    terminal -> topology.terminalConnected.getOrDefault(terminal, terminal.isConnected()));
                for (List<Terminal> busTerminals : busesTerminals) {
                    HypotheticalBus bus = topology.new HypotheticalBus(topology.buses.size(), voltageLevel, Collections.unmodifiableList(busTerminals), null);
                    topology.buses.add(bus);
                    voltageLevelBuses.add(bus);
                    busTerminals.forEach(terminal -> topology.terminalToBus.put(terminal, bus));
                }
                topology.recomputedBuses.put(voltageLevel, voltageLevelBuses);
                topology.findCorrespondingCurrentBuses(voltageLevelBuses);
                topology.findConnectionChanges(voltageLevel);
            } else {
                for (Bus currentBus : voltageLevel.getBusView().getBuses()) {
                    HypotheticalBus bus = topology.new HypotheticalBus(topology.buses.size(), voltageLevel, null, currentBus);
                    topology.buses.add(bus);
                    topology.currentBusIdToBus.put(currentBus.getId(), bus);
                }
            }
        }

        // 4. links between buses, as the components managers of the network build them: the AC links for the
        // synchronous components, to which the HVDC lines are added for the connected components
        TIntArrayList[] adjacencyList = new TIntArrayList[topology.buses.size()];
        for (int i = 0; i < adjacencyList.length; i++) {
            adjacencyList[i] = new TIntArrayList(3);
        }
        for (Line line : network.getLines()) {
            topology.addLink(line.getTerminal1(), line.getTerminal2(), adjacencyList);
        }
        for (TieLine tieLine : network.getTieLines()) {
            topology.addLink(tieLine.getBoundaryLine1().getTerminal(), tieLine.getBoundaryLine2().getTerminal(), adjacencyList);
        }
        for (TwoWindingsTransformer transformer : network.getTwoWindingsTransformers()) {
            topology.addLink(transformer.getTerminal1(), transformer.getTerminal2(), adjacencyList);
        }
        for (ThreeWindingsTransformer transformer : network.getThreeWindingsTransformers()) {
            Terminal terminal1 = transformer.getLeg1().getTerminal();
            Terminal terminal2 = transformer.getLeg2().getTerminal();
            Terminal terminal3 = transformer.getLeg3().getTerminal();
            topology.addLink(terminal1, terminal2, adjacencyList);
            topology.addLink(terminal1, terminal3, adjacencyList);
            topology.addLink(terminal2, terminal3, adjacencyList);
        }

        // 5. synchronous components, then connected components (both numbered by decreasing size, as the ones of
        // the network)
        topology.synchronousComponentNumber = GraphUtil.computeConnectedComponents(adjacencyList).getComponentNumber();
        for (HvdcLine hvdcLine : network.getHvdcLines()) {
            topology.addLink(hvdcLine.getConverterStation1().getTerminal(), hvdcLine.getConverterStation2().getTerminal(), adjacencyList);
        }
        GraphUtil.ConnectedComponentsComputationResult result = GraphUtil.computeConnectedComponents(adjacencyList);
        topology.componentNumber = result.getComponentNumber();
        topology.componentSize = result.getComponentSize();
        return topology;
    }

    /**
     * Translates the hypothesis into positions of switches and connection status of terminals, with the same rules
     * as the real connections and disconnections: a group of terminals is connected (or disconnected) only if it is
     * possible for each of its terminals which is not already in the requested state; where the connection of a
     * terminal results from the positions of switches, the switches to operate are the ones a real connection (or
     * disconnection) would operate on the working variant.
     */
    private void resolve(TopologyHypothesis hypothesis) {
        for (TopologyHypothesis.ConnectionChange change : hypothesis.getConnectionChanges()) {
            Set<Switch> switchesToOperate = new LinkedHashSet<>();
            List<Terminal> terminalsToChange = new ArrayList<>();
            boolean feasible = true;
            for (Terminal terminal : change.terminals()) {
                if (terminal.isConnected() == change.connect()) {
                    continue;
                }
                terminalsToChange.add(terminal);
                feasible = change.connect()
                    ? terminal.getConnectingSwitches(change.operableSwitches(), switchesToOperate)
                    : terminal.getDisconnectingSwitches(change.operableSwitches(), switchesToOperate);
                if (!feasible) {
                    break;
                }
            }
            if (feasible) {
                terminalsToChange.forEach(terminal -> terminalConnected.put(terminal, change.connect()));
                switchesToOperate.forEach(aSwitch -> switchOpen.put(aSwitch.getId(), !change.connect()));
            } else {
                unfeasibleConnectionChanges.add(change);
            }
        }
        // the positions given explicitly prevail
        switchOpen.putAll(hypothesis.getSwitchOpen());
    }

    /**
     * Finds, for the buses of a voltage level computed again, the buses of the working variant they correspond to:
     * the pairs (hypothetical bus, current bus) are taken by decreasing number of shared terminals, each bus being
     * used at most once.
     */
    private void findCorrespondingCurrentBuses(List<HypotheticalBus> voltageLevelBuses) {
        record Overlap(HypotheticalBus bus, Bus currentBus, int sharedTerminalCount) {
        }

        List<Overlap> overlaps = new ArrayList<>();
        for (HypotheticalBus bus : voltageLevelBuses) {
            Map<String, Integer> sharedTerminalCounts = new HashMap<>();
            Map<String, Bus> currentBuses = new HashMap<>();
            for (Terminal terminal : bus.terminals) {
                Bus currentBus = terminal.getBusView().getBus();
                if (currentBus != null) {
                    sharedTerminalCounts.merge(currentBus.getId(), 1, Integer::sum);
                    currentBuses.put(currentBus.getId(), currentBus);
                }
            }
            sharedTerminalCounts.forEach((currentBusId, count) -> overlaps.add(new Overlap(bus, currentBuses.get(currentBusId), count)));
        }
        // deterministic order: number of shared terminals, then bus number, then current bus id
        overlaps.sort((o1, o2) -> {
            int c = Integer.compare(o2.sharedTerminalCount, o1.sharedTerminalCount);
            if (c == 0) {
                c = Integer.compare(o1.bus.num, o2.bus.num);
            }
            return c != 0 ? c : o1.currentBus.getId().compareTo(o2.currentBus.getId());
        });
        Set<String> usedCurrentBusIds = new HashSet<>();
        for (Overlap overlap : overlaps) {
            if (overlap.bus.currentBus == null && usedCurrentBusIds.add(overlap.currentBus.getId())) {
                overlap.bus.currentBus = overlap.currentBus;
                overlap.bus.unchanged = overlap.sharedTerminalCount == overlap.bus.terminals.size()
                    && overlap.sharedTerminalCount == overlap.currentBus.getConnectedTerminalCount();
            }
        }
    }

    /**
     * Compares the connection of the terminals of a voltage level computed again to their current one
     */
    private void findConnectionChanges(VoltageLevel voltageLevel) {
        for (Connectable<?> connectable : voltageLevel.getConnectables()) {
            for (Terminal terminal : connectable.getTerminals()) {
                if (terminal.getVoltageLevel() == voltageLevel) {
                    boolean connectedNow = terminal.getBusView().getBus() != null;
                    boolean connectedThen = terminalToBus.containsKey(terminal);
                    if (connectedThen && !connectedNow) {
                        newlyConnectedTerminals.add(terminal);
                    } else if (!connectedThen && connectedNow) {
                        newlyDisconnectedTerminals.add(terminal);
                    }
                }
            }
        }
    }

    private void addLink(Terminal terminal1, Terminal terminal2, TIntArrayList[] adjacencyList) {
        HypotheticalBus bus1 = getBus(terminal1).orElse(null);
        HypotheticalBus bus2 = getBus(terminal2).orElse(null);
        if (bus1 != null && bus2 != null) {
            adjacencyList[bus1.num].add(bus2.num);
            adjacencyList[bus2.num].add(bus1.num);
        }
    }

    // ----- translation of the hypothesis

    /**
     * The positions of all the switches which differ from the working variant or have been given explicitly (switch
     * id -> open): the ones of the hypothesis, and the ones which would be operated to connect or disconnect
     * terminals where their connection results from the positions of switches.
     */
    public Map<String, Boolean> getSwitchPositions() {
        return Collections.unmodifiableMap(switchOpen);
    }

    /**
     * The connections and disconnections of the hypothesis which are not possible (no switch to operate), and have
     * therefore been ignored, as a real connection or disconnection would have failed.
     */
    public List<TopologyHypothesis.ConnectionChange> getUnfeasibleConnectionChanges() {
        return Collections.unmodifiableList(unfeasibleConnectionChanges);
    }

    // ----- buses

    /**
     * All the buses of the hypothetical bus view
     */
    public List<HypotheticalBus> getBuses() {
        return Collections.unmodifiableList(buses);
    }

    /**
     * The buses of a voltage level
     */
    public List<HypotheticalBus> getBuses(VoltageLevel voltageLevel) {
        List<HypotheticalBus> voltageLevelBuses = recomputedBuses.get(Objects.requireNonNull(voltageLevel));
        if (voltageLevelBuses != null) {
            return Collections.unmodifiableList(voltageLevelBuses);
        }
        List<HypotheticalBus> currentBuses = new ArrayList<>();
        voltageLevel.getBusView().getBuses().forEach(bus -> currentBuses.add(currentBusIdToBus.get(bus.getId())));
        return currentBuses;
    }

    /**
     * The voltage levels whose bus view topology has been computed again, i.e. the ones targeted by the hypothesis.
     * The buses of the other voltage levels are the ones of the working variant.
     */
    public Set<VoltageLevel> getRecomputedVoltageLevels() {
        return Collections.unmodifiableSet(recomputedBuses.keySet());
    }

    // ----- terminals

    /**
     * The bus the terminal would be connected to, empty if it would not be connected to the bus view
     */
    public Optional<HypotheticalBus> getBus(Terminal terminal) {
        Objects.requireNonNull(terminal);
        if (recomputedBuses.containsKey(terminal.getVoltageLevel())) {
            return Optional.ofNullable(terminalToBus.get(terminal));
        }
        Bus currentBus = terminal.getBusView().getBus();
        return currentBus != null ? Optional.of(currentBusIdToBus.get(currentBus.getId())) : Optional.empty();
    }

    /**
     * Whether the terminal would be connected to a bus of the bus view
     */
    public boolean isConnected(Terminal terminal) {
        return getBus(terminal).isPresent();
    }

    /**
     * Whether all the terminals of the equipment would be connected to a bus of the bus view
     */
    public boolean isConnected(Connectable<?> connectable) {
        return Objects.requireNonNull(connectable).getTerminals().stream().allMatch(this::isConnected);
    }

    // ----- connected components

    /**
     * Number of connected components of the hypothetical bus view
     */
    public int getConnectedComponentCount() {
        return componentSize.length;
    }

    /**
     * Number of buses of a connected component
     */
    public int getConnectedComponentSize(int connectedComponentNum) {
        return componentSize[connectedComponentNum];
    }

    /**
     * Buses of a connected component
     */
    public List<HypotheticalBus> getConnectedComponentBuses(int connectedComponentNum) {
        return buses.stream().filter(bus -> componentNumber[bus.num] == connectedComponentNum).toList();
    }

    /**
     * Number of the connected component the terminal would be in (0 being the largest one), -1 if it would not be
     * connected to the bus view
     */
    public int getConnectedComponentNum(Terminal terminal) {
        return getBus(terminal).map(HypotheticalBus::getConnectedComponentNum).orElse(-1);
    }

    /**
     * Whether the terminal would be in the largest connected component
     */
    public boolean isInMainConnectedComponent(Terminal terminal) {
        return getConnectedComponentNum(terminal) == 0;
    }

    // ----- synchronous components

    /**
     * Number of the synchronous component the terminal would be in (0 being the largest one), -1 if it would not be
     * connected to the bus view. Unlike the connected components, the synchronous components are not linked by the
     * HVDC lines.
     */
    public int getSynchronousComponentNum(Terminal terminal) {
        return getBus(terminal).map(HypotheticalBus::getSynchronousComponentNum).orElse(-1);
    }

    /**
     * Whether the terminal would be in the largest synchronous component
     */
    public boolean isInMainSynchronousComponent(Terminal terminal) {
        return getSynchronousComponentNum(terminal) == 0;
    }

    // ----- changes compared to the current topology

    /**
     * What happens to the bus of a terminal
     */
    public enum BusChangeType {
        /**
         * The terminal would stay on its bus (or would stay without bus)
         */
        SAME_BUS,
        /**
         * The terminal would be on a bus corresponding to another bus of the working variant than its own
         */
        OTHER_EXISTING_BUS,
        /**
         * The terminal would be on a bus which corresponds to no bus of the working variant
         */
        NEW_BUS,
        /**
         * The terminal, connected to a bus in the working variant, would not be connected to any bus
         */
        NO_BUS
    }

    /**
     * What the hypothesis changes for a terminal, i.e. for a side of an equipment: its bus and its connected
     * component number, in the working variant (before) and under the hypothesis (after).
     */
    public final class TerminalChange {

        private final Terminal terminal;
        private final Bus busBefore;
        private final HypotheticalBus busAfter;
        private final BusChangeType busChangeType;
        private final int connectedComponentNumBefore;
        private final int connectedComponentNumAfter;

        // everything is read at construction time, so that the change remains valid afterwards
        private TerminalChange(Terminal terminal) {
            this.terminal = terminal;
            this.busBefore = terminal.getBusView().getBus();
            this.busAfter = getBus(terminal).orElse(null);
            if (busAfter == null) {
                busChangeType = busBefore == null ? BusChangeType.SAME_BUS : BusChangeType.NO_BUS;
            } else if (busAfter.currentBus == null) {
                busChangeType = BusChangeType.NEW_BUS;
            } else {
                busChangeType = busBefore != null && busBefore.getId().equals(busAfter.currentBus.getId()) ? BusChangeType.SAME_BUS : BusChangeType.OTHER_EXISTING_BUS;
            }
            connectedComponentNumBefore = busBefore != null && busBefore.getConnectedComponent() != null ? busBefore.getConnectedComponent().getNum() : -1;
            connectedComponentNumAfter = busAfter != null ? busAfter.getConnectedComponentNum() : -1;
        }

        public Terminal getTerminal() {
            return terminal;
        }

        /**
         * The bus of the working variant the terminal is connected to, empty if it is not connected
         */
        public Optional<Bus> getBusBefore() {
            return Optional.ofNullable(busBefore);
        }

        /**
         * The bus the terminal would be connected to, empty if it would not be connected
         */
        public Optional<HypotheticalBus> getBusAfter() {
            return Optional.ofNullable(busAfter);
        }

        /**
         * The bus of the working variant which the bus the terminal would be connected to corresponds to; empty if
         * the terminal would be on a new bus or on no bus.
         */
        public Optional<Bus> getExistingBusAfter() {
            return busAfter != null ? busAfter.getCurrentBus() : Optional.empty();
        }

        public BusChangeType getBusChangeType() {
            return busChangeType;
        }

        /**
         * Number of the connected component of the terminal in the working variant, -1 if it is not connected
         */
        public int getConnectedComponentNumBefore() {
            return connectedComponentNumBefore;
        }

        /**
         * Number of the connected component the terminal would be in, -1 if it would not be connected. As in the
         * network, the components are numbered by decreasing size: the number of a component may change although
         * the component itself does not.
         */
        public int getConnectedComponentNumAfter() {
            return connectedComponentNumAfter;
        }

        public boolean isBusChanged() {
            return busChangeType != BusChangeType.SAME_BUS;
        }

        public boolean isConnectedComponentNumChanged() {
            return connectedComponentNumBefore != connectedComponentNumAfter;
        }

        @Override
        public String toString() {
            return "TerminalChange(" + terminal.getConnectable().getId() + " in " + terminal.getVoltageLevel().getId()
                + ", bus: " + (busBefore != null ? busBefore.getId() : "none") + " -> " + busChangeType
                + getExistingBusAfter().map(bus -> " " + bus.getId()).orElse("")
                + ", component: " + connectedComponentNumBefore + " -> " + connectedComponentNumAfter + ")";
        }
    }

    /**
     * What the hypothesis changes for a terminal (which may be nothing)
     */
    public TerminalChange getTerminalChange(Terminal terminal) {
        return new TerminalChange(Objects.requireNonNull(terminal));
    }

    /**
     * The changes of all the terminals of the network whose bus or connected component number would change. The
     * whole network is scanned: the number of a connected component may change far from the voltage levels targeted
     * by the hypothesis.
     */
    public List<TerminalChange> getTerminalChanges() {
        List<TerminalChange> changes = new ArrayList<>();
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            for (Connectable<?> connectable : voltageLevel.getConnectables()) {
                for (Terminal terminal : connectable.getTerminals()) {
                    if (terminal.getVoltageLevel() == voltageLevel) {
                        TerminalChange change = new TerminalChange(terminal);
                        if (change.isBusChanged() || change.isConnectedComponentNumChanged()) {
                            changes.add(change);
                        }
                    }
                }
            }
        }
        return changes;
    }

    /**
     * Terminals which are not connected to the bus view in the working variant, and would be
     */
    public List<Terminal> getNewlyConnectedTerminals() {
        return Collections.unmodifiableList(newlyConnectedTerminals);
    }

    /**
     * Terminals which are connected to the bus view in the working variant, and would not be any more
     */
    public List<Terminal> getNewlyDisconnectedTerminals() {
        return Collections.unmodifiableList(newlyDisconnectedTerminals);
    }

    /**
     * Equipments with at least one terminal which would get connected to the bus view
     */
    public Set<Connectable<?>> getNewlyConnectedConnectables() {
        Set<Connectable<?>> connectables = new LinkedHashSet<>();
        newlyConnectedTerminals.forEach(terminal -> connectables.add(terminal.getConnectable()));
        return connectables;
    }

    /**
     * Equipments with at least one terminal which would get disconnected from the bus view
     */
    public Set<Connectable<?>> getNewlyDisconnectedConnectables() {
        Set<Connectable<?>> connectables = new LinkedHashSet<>();
        newlyDisconnectedTerminals.forEach(terminal -> connectables.add(terminal.getConnectable()));
        return connectables;
    }

    /**
     * Whether the hypothesis would change the number of connected components compared to the working variant
     */
    public boolean changesConnectedComponentCount() {
        return getConnectedComponentCount() != network.getBusView().getConnectedComponents().size();
    }
}
