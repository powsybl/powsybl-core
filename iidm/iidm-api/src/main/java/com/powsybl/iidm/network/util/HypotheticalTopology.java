/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.util;

import com.powsybl.commons.extensions.Extension;
import com.powsybl.iidm.network.*;
import com.powsybl.math.graph.GraphUtil;
import gnu.trove.list.array.TIntArrayList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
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
import java.util.function.Predicate;
import java.util.stream.Stream;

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
     * A bus of the hypothetical view. It is an IIDM bus: it can be given to any code working on the buses of a
     * network. Its state (voltage, angle) is the one of the bus of the working variant it corresponds to: setting it
     * sets the state of this bus, and has no effect on a new bus. Everything else is read-only.
     */
    public final class HypotheticalBus implements Bus {

        private final int num;
        private final VoltageLevel voltageLevel;
        private final String id;
        private final String name;
        // terminals of the bus when it has been computed again (null otherwise)
        private final List<Terminal> terminals;
        // bus of the working variant this bus corresponds to (null for a new bus)
        private Bus currentBus;
        private boolean unchanged;

        private HypotheticalBus(int num, VoltageLevel voltageLevel, String id, String name, List<Terminal> terminals, Bus currentBus) {
            this.num = num;
            this.voltageLevel = voltageLevel;
            this.id = id;
            this.name = name;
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

        /**
         * The id the bus would have if the hypothesis were applied on the network
         */
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Optional<String> getOptionalName() {
            return Optional.ofNullable(name);
        }

        @Override
        public String getNameOrId() {
            return name != null ? name : id;
        }

        @Override
        public Network getNetwork() {
            return network;
        }

        @Override
        public VoltageLevel getVoltageLevel() {
            return voltageLevel;
        }

        /**
         * Terminals connected to this bus
         */
        @Override
        public List<Terminal> getConnectedTerminals() {
            if (terminals != null) {
                return terminals;
            }
            List<Terminal> connectedTerminals = new ArrayList<>();
            currentBus.getConnectedTerminals().forEach(connectedTerminals::add);
            return connectedTerminals;
        }

        @Override
        public Stream<Terminal> getConnectedTerminalStream() {
            return getConnectedTerminals().stream();
        }

        @Override
        public int getConnectedTerminalCount() {
            return getConnectedTerminals().size();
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

        @Override
        public boolean isInMainConnectedComponent() {
            return componentNumber[num] == 0;
        }

        /**
         * Number of the synchronous component of this bus, 0 being the largest one
         */
        public int getSynchronousComponentNum() {
            return synchronousComponentNumber[num];
        }

        @Override
        public boolean isInMainSynchronousComponent() {
            return synchronousComponentNumber[num] == 0;
        }

        /**
         * The connected component of this bus; null, as for a bus of a network, if it is a bus of a bus/breaker view
         * which is not in the bus view
         */
        @Override
        public Component getConnectedComponent() {
            return componentNumber[num] >= 0 ? new HypotheticalComponent(componentNumber, componentSize, componentNumber[num]) : null;
        }

        @Override
        public Component getSynchronousComponent() {
            return synchronousComponentNumber[num] >= 0 ? new HypotheticalComponent(synchronousComponentNumber, synchronousComponentSize, synchronousComponentNumber[num]) : null;
        }

        // ----- state: the one of the corresponding bus of the working variant

        @Override
        public double getV() {
            return currentBus != null ? currentBus.getV() : Double.NaN;
        }

        @Override
        public double getAngle() {
            return currentBus != null ? currentBus.getAngle() : Double.NaN;
        }

        @Override
        public Bus setV(double v) {
            if (currentBus != null) {
                currentBus.setV(v);
            }
            return this;
        }

        @Override
        public Bus setAngle(double angle) {
            if (currentBus != null) {
                currentBus.setAngle(angle);
            }
            return this;
        }

        @Override
        public double getP() {
            return getConnectedTerminals().stream().mapToDouble(Terminal::getP).filter(p -> !Double.isNaN(p)).sum();
        }

        @Override
        public double getQ() {
            return getConnectedTerminals().stream().mapToDouble(Terminal::getQ).filter(q -> !Double.isNaN(q)).sum();
        }

        @Override
        public double getFictitiousP0() {
            return currentBus != null ? currentBus.getFictitiousP0() : 0.0;
        }

        @Override
        public double getFictitiousQ0() {
            return currentBus != null ? currentBus.getFictitiousQ0() : 0.0;
        }

        // ----- connected equipments

        private <C> List<C> getConnectables(Class<C> type) {
            List<C> connectables = new ArrayList<>();
            for (Terminal terminal : getConnectedTerminals()) {
                if (type.isInstance(terminal.getConnectable())) {
                    connectables.add(type.cast(terminal.getConnectable()));
                }
            }
            return connectables;
        }

        @Override
        public Iterable<Line> getLines() {
            return getConnectables(Line.class);
        }

        @Override
        public Stream<Line> getLineStream() {
            return getConnectables(Line.class).stream();
        }

        @Override
        public Iterable<TwoWindingsTransformer> getTwoWindingsTransformers() {
            return getConnectables(TwoWindingsTransformer.class);
        }

        @Override
        public Stream<TwoWindingsTransformer> getTwoWindingsTransformerStream() {
            return getConnectables(TwoWindingsTransformer.class).stream();
        }

        @Override
        public Iterable<ThreeWindingsTransformer> getThreeWindingsTransformers() {
            return getConnectables(ThreeWindingsTransformer.class);
        }

        @Override
        public Stream<ThreeWindingsTransformer> getThreeWindingsTransformerStream() {
            return getConnectables(ThreeWindingsTransformer.class).stream();
        }

        @Override
        public Iterable<Generator> getGenerators() {
            return getConnectables(Generator.class);
        }

        @Override
        public Stream<Generator> getGeneratorStream() {
            return getConnectables(Generator.class).stream();
        }

        @Override
        public Iterable<Battery> getBatteries() {
            return getConnectables(Battery.class);
        }

        @Override
        public Stream<Battery> getBatteryStream() {
            return getConnectables(Battery.class).stream();
        }

        @Override
        public Iterable<Load> getLoads() {
            return getConnectables(Load.class);
        }

        @Override
        public Stream<Load> getLoadStream() {
            return getConnectables(Load.class).stream();
        }

        @Override
        public Iterable<ShuntCompensator> getShuntCompensators() {
            return getConnectables(ShuntCompensator.class);
        }

        @Override
        public Stream<ShuntCompensator> getShuntCompensatorStream() {
            return getConnectables(ShuntCompensator.class).stream();
        }

        @Override
        public Iterable<BoundaryLine> getBoundaryLines(BoundaryLineFilter boundaryLineFilter) {
            return getBoundaryLineStream(boundaryLineFilter).toList();
        }

        @Override
        public Stream<BoundaryLine> getBoundaryLineStream(BoundaryLineFilter boundaryLineFilter) {
            return getConnectables(BoundaryLine.class).stream().filter(boundaryLineFilter.getPredicate());
        }

        @Override
        public Iterable<StaticVarCompensator> getStaticVarCompensators() {
            return getConnectables(StaticVarCompensator.class);
        }

        @Override
        public Stream<StaticVarCompensator> getStaticVarCompensatorStream() {
            return getConnectables(StaticVarCompensator.class).stream();
        }

        @Override
        public Iterable<LccConverterStation> getLccConverterStations() {
            return getConnectables(LccConverterStation.class);
        }

        @Override
        public Stream<LccConverterStation> getLccConverterStationStream() {
            return getConnectables(LccConverterStation.class).stream();
        }

        @Override
        public Iterable<VscConverterStation> getVscConverterStations() {
            return getConnectables(VscConverterStation.class);
        }

        @Override
        public Stream<VscConverterStation> getVscConverterStationStream() {
            return getConnectables(VscConverterStation.class).stream();
        }

        @Override
        public void visitConnectedEquipments(TopologyVisitor visitor) {
            Objects.requireNonNull(visitor);
            for (Terminal terminal : getConnectedTerminals()) {
                visit(terminal, visitor);
            }
        }

        /**
         * Only the connected equipments are visited: which equipments could be connected to a hypothetical bus is not
         * computed.
         */
        @Override
        public void visitConnectedOrConnectableEquipments(TopologyVisitor visitor) {
            visitConnectedEquipments(visitor);
        }

        // ----- properties: none

        @Override
        public boolean hasProperty() {
            return false;
        }

        @Override
        public boolean hasProperty(String key) {
            return false;
        }

        @Override
        public String getProperty(String key) {
            return null;
        }

        @Override
        public String getProperty(String key, String defaultValue) {
            return defaultValue;
        }

        @Override
        public String setProperty(String key, String value) {
            throw new UnsupportedOperationException("A hypothetical bus cannot be modified");
        }

        @Override
        public boolean removeProperty(String key) {
            return false;
        }

        @Override
        public Set<String> getPropertyNames() {
            return Collections.emptySet();
        }

        // ----- extensions: none

        @Override
        public <E extends Extension<Bus>> void addExtension(Class<? super E> type, E extension) {
            throw new UnsupportedOperationException("A hypothetical bus cannot be modified");
        }

        @Override
        public <E extends Extension<Bus>> E getExtension(Class<? super E> type) {
            return null;
        }

        @Override
        public <E extends Extension<Bus>> E getExtensionByName(String name) {
            return null;
        }

        @Override
        public <E extends Extension<Bus>> boolean removeExtension(Class<E> type) {
            return false;
        }

        @Override
        public <E extends Extension<Bus>> Collection<E> getExtensions() {
            return Collections.emptyList();
        }

        @Override
        public String toString() {
            return "HypotheticalBus(" + id + ")";
        }
    }

    /**
     * A connected or synchronous component of the hypothetical view
     */
    private final class HypotheticalComponent implements Component {

        private final int[] busComponentNumber;
        private final int[] sizes;
        private final int componentNum;

        private HypotheticalComponent(int[] busComponentNumber, int[] sizes, int componentNum) {
            this.busComponentNumber = busComponentNumber;
            this.sizes = sizes;
            this.componentNum = componentNum;
        }

        @Override
        public int getNum() {
            return componentNum;
        }

        /**
         * As in a network, the number of buses of the bus view in the component
         */
        @Override
        public int getSize() {
            return sizes[componentNum];
        }

        @Override
        public Iterable<Bus> getBuses() {
            return getBusStream().toList();
        }

        @Override
        public Stream<Bus> getBusStream() {
            return buses.stream().filter(bus -> busComponentNumber[bus.num] == componentNum).map(Bus.class::cast);
        }

        @Override
        public Iterable<DcBus> getDcBuses() {
            return Collections.emptyList();
        }

        @Override
        public Stream<DcBus> getDcBusStream() {
            return Stream.empty();
        }
    }

    private static void visit(Terminal terminal, TopologyVisitor visitor) {
        Connectable<?> connectable = terminal.getConnectable();
        switch (connectable.getType()) {
            case BUSBAR_SECTION -> visitor.visitBusbarSection((BusbarSection) connectable);
            case LINE -> {
                Line line = (Line) connectable;
                visitor.visitLine(line, line.getTerminal1() == terminal ? TwoSides.ONE : TwoSides.TWO);
            }
            case GENERATOR -> visitor.visitGenerator((Generator) connectable);
            case BATTERY -> visitor.visitBattery((Battery) connectable);
            case SHUNT_COMPENSATOR -> visitor.visitShuntCompensator((ShuntCompensator) connectable);
            case TWO_WINDINGS_TRANSFORMER -> {
                TwoWindingsTransformer transformer = (TwoWindingsTransformer) connectable;
                visitor.visitTwoWindingsTransformer(transformer, transformer.getTerminal1() == terminal ? TwoSides.ONE : TwoSides.TWO);
            }
            case THREE_WINDINGS_TRANSFORMER -> {
                ThreeWindingsTransformer transformer = (ThreeWindingsTransformer) connectable;
                ThreeSides side;
                if (transformer.getLeg1().getTerminal() == terminal) {
                    side = ThreeSides.ONE;
                } else if (transformer.getLeg2().getTerminal() == terminal) {
                    side = ThreeSides.TWO;
                } else {
                    side = ThreeSides.THREE;
                }
                visitor.visitThreeWindingsTransformer(transformer, side);
            }
            case LOAD -> visitor.visitLoad((Load) connectable);
            case BOUNDARY_LINE -> visitor.visitBoundaryLine((BoundaryLine) connectable);
            case STATIC_VAR_COMPENSATOR -> visitor.visitStaticVarCompensator((StaticVarCompensator) connectable);
            case HVDC_CONVERTER_STATION -> visitor.visitHvdcConverterStation((HvdcConverterStation<?>) connectable);
            case GROUND -> visitor.visitGround((Ground) connectable);
            case LINE_COMMUTATED_CONVERTER, VOLTAGE_SOURCE_CONVERTER -> {
                AcDcConverter<?> converter = (AcDcConverter<?>) connectable;
                visitor.visitAcDcConverter(converter, converter.getTerminalNumber(terminal));
            }
            default -> throw new IllegalStateException("Unexpected equipment type: " + connectable.getType());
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
    // the switches of the view (see VoltageLevel.HypotheticalViewData): switch id -> buses at its two ends
    private final Map<String, HypotheticalBus[]> switchBuses = new LinkedHashMap<>();
    private final Network network;
    // whether this is a bus/breaker view (a bus view otherwise), and the switches which are retained in it
    private final boolean busBreakerView;
    private final Predicate<Switch> isRetained;
    private int[] componentNumber;
    private int[] componentSize;
    private int[] synchronousComponentNumber;
    private int[] synchronousComponentSize;
    // for a bus/breaker view: the bus view under the same hypothesis, computed when needed
    private HypotheticalTopology busViewTopology;
    private TopologyHypothesis hypothesis;

    private HypotheticalTopology(Network network, boolean busBreakerView, Predicate<Switch> isRetained) {
        this.network = network;
        this.busBreakerView = busBreakerView;
        this.isRetained = isRetained;
    }

    /**
     * The bus of the working variant a terminal is connected to, in the kind of view of this topology
     */
    private Bus getCurrentBus(Terminal terminal) {
        return busBreakerView ? terminal.getBusBreakerView().getBus() : terminal.getBusView().getBus();
    }

    /**
     * Computes the hypothetical bus view.
     *
     * @param network    the network, which is not modified
     * @param hypothesis the topological changes to consider
     */
    public static HypotheticalTopology compute(Network network, TopologyHypothesis hypothesis) {
        return compute(network, hypothesis, false, aSwitch -> false);
    }

    /**
     * Computes the hypothetical bus/breaker view: the buses are the ones of the bus/breaker view, and the switches
     * which are not merged into the buses are given with the buses at their ends (see {@link #getSwitchIds()}).
     * <p>
     * In the voltage levels with a node/breaker topology, the switches of the view are the ones selected by
     * {@code isRetained} (the retained attribute of the switches is not read). In the voltage levels with a
     * bus/breaker topology, they are all the switches.
     *
     * @param network    the network, which is not modified
     * @param hypothesis the topological changes to consider
     * @param isRetained tells whether a switch is considered as retained
     */
    public static HypotheticalTopology computeBusBreakerView(Network network, TopologyHypothesis hypothesis, Predicate<Switch> isRetained) {
        return compute(network, hypothesis, true, Objects.requireNonNull(isRetained), null);
    }

    /**
     * Same as {@link #computeBusBreakerView(Network, TopologyHypothesis, Predicate)}, the retained switches being
     * given by their ids. As the retained switches are known without testing every switch, the voltage levels which
     * have none and which the hypothesis does not change are not computed again for this view: their bus/breaker view
     * without any retained switch only depends on the network, which keeps it as long as its topology does not change.
     *
     * @param network           the network, which is not modified
     * @param hypothesis        the topological changes to consider
     * @param retainedSwitchIds ids of the switches considered as retained
     */
    public static HypotheticalTopology computeBusBreakerView(Network network, TopologyHypothesis hypothesis, Set<String> retainedSwitchIds) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(retainedSwitchIds);
        Set<VoltageLevel> voltageLevelsWithRetainedSwitches = Collections.newSetFromMap(new IdentityHashMap<>());
        for (String switchId : retainedSwitchIds) {
            Switch aSwitch = network.getSwitch(switchId);
            if (aSwitch != null) {
                voltageLevelsWithRetainedSwitches.add(aSwitch.getVoltageLevel());
            }
        }
        return compute(network, hypothesis, true, aSwitch -> retainedSwitchIds.contains(aSwitch.getId()), voltageLevelsWithRetainedSwitches);
    }

    private static HypotheticalTopology compute(Network network, TopologyHypothesis hypothesis, boolean busBreakerView, Predicate<Switch> isRetained) {
        return compute(network, hypothesis, busBreakerView, isRetained, null);
    }

    /**
     * @param voltageLevelsWithRetainedSwitches for a bus/breaker view, the voltage levels which have retained switches,
     *                                          null if they are not known
     */
    private static HypotheticalTopology compute(Network network, TopologyHypothesis hypothesis, boolean busBreakerView, Predicate<Switch> isRetained,
                                                Set<VoltageLevel> voltageLevelsWithRetainedSwitches) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(hypothesis);
        HypotheticalTopology topology = new HypotheticalTopology(network, busBreakerView, isRetained);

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

        // the buses and the links of the bus view of the network, which the network may keep
        BaseBusGraph baseBusGraph = busBreakerView ? null : BaseBusGraph.of(network);
        int[] baseBusToNum = null;
        boolean[] recomputed = null;
        if (baseBusGraph != null) {
            baseBusToNum = new int[baseBusGraph.buses.length];
            recomputed = new boolean[baseBusGraph.voltageLevels.length];
        }
        int voltageLevelIndex = -1;

        // 3. buses: hypothetical ones in these voltage levels, current ones elsewhere
        for (VoltageLevel voltageLevel : baseBusGraph != null ? Arrays.asList(baseBusGraph.voltageLevels) : network.getVoltageLevels()) {
            voltageLevelIndex++;
            // in a bus/breaker view, the retained switches are not the ones of the network: every voltage level is
            // computed again
            if (busBreakerView || voltageLevelsToRecompute.contains(voltageLevel)) {
                if (baseBusGraph != null) {
                    recomputed[voltageLevelIndex] = true;
                    Arrays.fill(baseBusToNum, baseBusGraph.firstBus[voltageLevelIndex], baseBusGraph.firstBus[voltageLevelIndex + 1], -1);
                }
                List<HypotheticalBus> voltageLevelBuses = new ArrayList<>();
                // a voltage level without retained switch and which the hypothesis does not change has the
                // bus/breaker view the network keeps for it
                boolean unchanged = voltageLevelsWithRetainedSwitches != null
                    && !voltageLevelsWithRetainedSwitches.contains(voltageLevel)
                    && !voltageLevelsToRecompute.contains(voltageLevel);
                VoltageLevel.HypotheticalViewData viewData = unchanged
                    ? voltageLevel.getBusBreakerViewWithoutRetainedSwitch()
                    : voltageLevel.computeHypotheticalView(busBreakerView,
                        aSwitch -> topology.switchOpen.getOrDefault(aSwitch.getId(), aSwitch.isOpen()),
                        isRetained,
                        terminal -> topology.terminalConnected.getOrDefault(terminal, terminal.isConnected()));
                for (VoltageLevel.HypotheticalBusData busData : viewData.buses()) {
                    HypotheticalBus bus = topology.new HypotheticalBus(topology.buses.size(), voltageLevel, busData.id(), busData.name(),
                        Collections.unmodifiableList(busData.terminals()), null);
                    topology.buses.add(bus);
                    voltageLevelBuses.add(bus);
                    busData.terminals().forEach(terminal -> topology.terminalToBus.put(terminal, bus));
                }
                viewData.switchBuses().forEach((switchId, busIndexes) -> topology.switchBuses.put(switchId, new HypotheticalBus[] {
                    busIndexes[0] >= 0 ? voltageLevelBuses.get(busIndexes[0]) : null,
                    busIndexes[1] >= 0 ? voltageLevelBuses.get(busIndexes[1]) : null}));
                topology.recomputedBuses.put(voltageLevel, voltageLevelBuses);
                topology.findCorrespondingCurrentBuses(voltageLevelBuses);
                // in the voltage levels the hypothesis does not change, which are only computed again for the retained
                // switches of a bus/breaker view, the terminals are connected as they are now
                if (voltageLevelsToRecompute.contains(voltageLevel)) {
                    topology.findConnectionChanges(voltageLevel);
                }
            } else if (baseBusGraph != null) {
                for (int i = baseBusGraph.firstBus[voltageLevelIndex]; i < baseBusGraph.firstBus[voltageLevelIndex + 1]; i++) {
                    Bus currentBus = baseBusGraph.buses[i];
                    baseBusToNum[i] = topology.buses.size();
                    HypotheticalBus bus = topology.new HypotheticalBus(topology.buses.size(), voltageLevel, baseBusGraph.busIds[i], baseBusGraph.busNames[i],
                        null, currentBus);
                    topology.buses.add(bus);
                    topology.currentBusIdToBus.put(baseBusGraph.busIds[i], bus);
                }
            } else {
                for (Bus currentBus : voltageLevel.getBusView().getBuses()) {
                    HypotheticalBus bus = topology.new HypotheticalBus(topology.buses.size(), voltageLevel, currentBus.getId(), currentBus.getOptionalName().orElse(null),
                        null, currentBus);
                    topology.buses.add(bus);
                    topology.currentBusIdToBus.put(currentBus.getId(), bus);
                }
            }
        }

        if (busBreakerView) {
            // 4-5. the components are the ones of the bus view under the same hypothesis, as in a network
            topology.hypothesis = hypothesis;
            if (topology.changesNothing()) {
                // the hypothesis changes nothing (the switches are only retained): the bus view is the one of the
                // network, and so are the components
                topology.takeComponentsFromNetwork();
            } else {
                topology.takeComponentsFrom(topology.getBusViewTopology());
            }
            return topology;
        }

        // 4. links between buses, as the components managers of the network build them: the AC links for the
        // synchronous components, to which the HVDC lines are added for the connected components
        TIntArrayList[] adjacencyList = new TIntArrayList[topology.buses.size()];
        for (int i = 0; i < adjacencyList.length; i++) {
            adjacencyList[i] = new TIntArrayList(3);
        }
        for (int i = 0; i < baseBusGraph.acLinkCount; i++) {
            topology.addLink(baseBusGraph, i, baseBusToNum, recomputed, adjacencyList);
        }

        // 5. synchronous components, then connected components (both numbered by decreasing size, as the ones of
        // the network)
        GraphUtil.ConnectedComponentsComputationResult synchronousResult = GraphUtil.computeConnectedComponents(adjacencyList);
        topology.synchronousComponentNumber = synchronousResult.getComponentNumber();
        topology.synchronousComponentSize = synchronousResult.getComponentSize();
        for (int i = baseBusGraph.acLinkCount; i < baseBusGraph.terminals1.length; i++) {
            topology.addLink(baseBusGraph, i, baseBusToNum, recomputed, adjacencyList);
        }
        GraphUtil.ConnectedComponentsComputationResult result = GraphUtil.computeConnectedComponents(adjacencyList);
        topology.componentNumber = result.getComponentNumber();
        topology.componentSize = result.getComponentSize();
        return topology;
    }

    /**
     * Gives to the buses of this bus/breaker view the components of the bus view: a bus of the bus/breaker view is in
     * the component of the bus of the bus view its terminals are connected to, or which it is linked to through the
     * closed switches of the view. It has no component if there is no such bus (as in a network).
     */
    private void takeComponentsFrom(HypotheticalTopology busViewTopology) {
        componentSize = busViewTopology.componentSize;
        synchronousComponentSize = busViewTopology.synchronousComponentSize;
        componentNumber = new int[buses.size()];
        synchronousComponentNumber = new int[buses.size()];
        for (HypotheticalBus bus : buses) {
            componentNumber[bus.num] = -1;
            synchronousComponentNumber[bus.num] = -1;
            for (Terminal terminal : bus.terminals) {
                Optional<HypotheticalBus> busViewBus = busViewTopology.getBus(terminal);
                if (busViewBus.isPresent()) {
                    componentNumber[bus.num] = busViewBus.get().getConnectedComponentNum();
                    synchronousComponentNumber[bus.num] = busViewBus.get().getSynchronousComponentNum();
                    break;
                }
            }
        }
        propagateComponentsThroughClosedSwitches();
    }

    /**
     * Whether the hypothesis changes neither the position of a switch nor the connection of a terminal
     */
    private boolean changesNothing() {
        for (Map.Entry<String, Boolean> e : switchOpen.entrySet()) {
            if (network.getSwitch(e.getKey()).isOpen() != e.getValue()) {
                return false;
            }
        }
        for (Map.Entry<Terminal, Boolean> e : terminalConnected.entrySet()) {
            if (e.getKey().isConnected() != e.getValue()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Gives to the buses of this bus/breaker view the components of the bus view of the network, when the hypothesis
     * changes nothing.
     */
    private void takeComponentsFromNetwork() {
        componentSize = getSizes(network.getBusView().getConnectedComponents());
        synchronousComponentSize = getSizes(network.getBusView().getSynchronousComponents());
        componentNumber = new int[buses.size()];
        synchronousComponentNumber = new int[buses.size()];
        for (HypotheticalBus bus : buses) {
            componentNumber[bus.num] = -1;
            synchronousComponentNumber[bus.num] = -1;
            for (Terminal terminal : bus.terminals) {
                Bus busViewBus = terminal.getBusView().getBus();
                if (busViewBus != null && busViewBus.getConnectedComponent() != null && busViewBus.getSynchronousComponent() != null) {
                    componentNumber[bus.num] = busViewBus.getConnectedComponent().getNum();
                    synchronousComponentNumber[bus.num] = busViewBus.getSynchronousComponent().getNum();
                    break;
                }
            }
        }
        propagateComponentsThroughClosedSwitches();
    }

    private static int[] getSizes(Collection<Component> components) {
        int[] sizes = new int[components.size()];
        for (Component component : components) {
            sizes[component.getNum()] = component.getSize();
        }
        return sizes;
    }

    private void propagateComponentsThroughClosedSwitches() {
        // buses without any terminal of their own on the bus view: they are in the component of the buses they are
        // merged with in the bus view, i.e. the ones linked to them by closed switches
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Map.Entry<String, HypotheticalBus[]> e : switchBuses.entrySet()) {
                HypotheticalBus bus1 = e.getValue()[0];
                HypotheticalBus bus2 = e.getValue()[1];
                if (bus1 == null || bus2 == null || switchOpen.getOrDefault(e.getKey(), network.getSwitch(e.getKey()).isOpen())) {
                    continue;
                }
                if (componentNumber[bus1.num] < 0 && componentNumber[bus2.num] >= 0) {
                    componentNumber[bus1.num] = componentNumber[bus2.num];
                    synchronousComponentNumber[bus1.num] = synchronousComponentNumber[bus2.num];
                    changed = true;
                } else if (componentNumber[bus2.num] < 0 && componentNumber[bus1.num] >= 0) {
                    componentNumber[bus2.num] = componentNumber[bus1.num];
                    synchronousComponentNumber[bus2.num] = synchronousComponentNumber[bus1.num];
                    changed = true;
                }
            }
        }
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
                Bus currentBus = getCurrentBus(terminal);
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
                    boolean connectedNow = getCurrentBus(terminal) != null;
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

    /**
     * The buses and the links of the bus view of the working variant of a network: the hypothetical topologies take
     * from it everything the hypothesis does not change, instead of asking the network for the bus of each end of
     * each branch. The network keeps it as long as its topology does not change.
     */
    private static final class BaseBusGraph {

        private final VoltageLevel[] voltageLevels;
        // buses of the bus view, voltage level by voltage level: the ones of voltage level i are from firstBus[i]
        // (included) to firstBus[i + 1] (excluded)
        private final int[] firstBus;
        private final Bus[] buses;
        private final String[] busIds;
        private final String[] busNames;
        // links between buses, the AC ones first (lines, tie lines, transformers) then the HVDC lines: terminals,
        // indexes of their buses (-1 if none) and of their voltage levels
        private final int acLinkCount;
        private final Terminal[] terminals1;
        private final Terminal[] terminals2;
        private final int[] buses1;
        private final int[] buses2;
        private final int[] voltageLevels1;
        private final int[] voltageLevels2;
        // to check that no element has been added or removed since
        private final int[] elementCounts;

        static BaseBusGraph of(Network network) {
            BaseBusGraph graph = network.getTopologyAttachment(BaseBusGraph.class, () -> new BaseBusGraph(network));
            return Arrays.equals(graph.elementCounts, countElements(network)) ? graph : new BaseBusGraph(network);
        }

        private static int[] countElements(Network network) {
            return new int[] {network.getVoltageLevelCount(), network.getLineCount(), network.getTieLineCount(),
                network.getTwoWindingsTransformerCount(), network.getThreeWindingsTransformerCount(), network.getHvdcLineCount()};
        }

        private BaseBusGraph(Network network) {
            elementCounts = countElements(network);
            List<VoltageLevel> voltageLevelList = new ArrayList<>();
            network.getVoltageLevels().forEach(voltageLevelList::add);
            voltageLevels = voltageLevelList.toArray(new VoltageLevel[0]);
            firstBus = new int[voltageLevels.length + 1];
            Map<String, Integer> voltageLevelIndexes = new HashMap<>();
            Map<String, Integer> busIndexes = new HashMap<>();
            List<Bus> busList = new ArrayList<>();
            for (int i = 0; i < voltageLevels.length; i++) {
                voltageLevelIndexes.put(voltageLevels[i].getId(), i);
                firstBus[i] = busList.size();
                for (Bus bus : voltageLevels[i].getBusView().getBuses()) {
                    busIndexes.put(bus.getId(), busList.size());
                    busList.add(bus);
                }
            }
            firstBus[voltageLevels.length] = busList.size();
            buses = busList.toArray(new Bus[0]);
            busIds = new String[buses.length];
            busNames = new String[buses.length];
            for (int i = 0; i < buses.length; i++) {
                busIds[i] = buses[i].getId();
                busNames[i] = buses[i].getOptionalName().orElse(null);
            }

            // same order as the links have always been added in: it gives the numbers of the components
            List<Terminal[]> links = new ArrayList<>();
            for (Line line : network.getLines()) {
                links.add(new Terminal[] {line.getTerminal1(), line.getTerminal2()});
            }
            for (TieLine tieLine : network.getTieLines()) {
                links.add(new Terminal[] {tieLine.getBoundaryLine1().getTerminal(), tieLine.getBoundaryLine2().getTerminal()});
            }
            for (TwoWindingsTransformer transformer : network.getTwoWindingsTransformers()) {
                links.add(new Terminal[] {transformer.getTerminal1(), transformer.getTerminal2()});
            }
            for (ThreeWindingsTransformer transformer : network.getThreeWindingsTransformers()) {
                Terminal terminal1 = transformer.getLeg1().getTerminal();
                Terminal terminal2 = transformer.getLeg2().getTerminal();
                Terminal terminal3 = transformer.getLeg3().getTerminal();
                links.add(new Terminal[] {terminal1, terminal2});
                links.add(new Terminal[] {terminal1, terminal3});
                links.add(new Terminal[] {terminal2, terminal3});
            }
            acLinkCount = links.size();
            for (HvdcLine hvdcLine : network.getHvdcLines()) {
                links.add(new Terminal[] {hvdcLine.getConverterStation1().getTerminal(), hvdcLine.getConverterStation2().getTerminal()});
            }
            terminals1 = new Terminal[links.size()];
            terminals2 = new Terminal[links.size()];
            buses1 = new int[links.size()];
            buses2 = new int[links.size()];
            voltageLevels1 = new int[links.size()];
            voltageLevels2 = new int[links.size()];
            for (int i = 0; i < terminals1.length; i++) {
                terminals1[i] = links.get(i)[0];
                terminals2[i] = links.get(i)[1];
                buses1[i] = getBusIndex(terminals1[i], busIndexes);
                buses2[i] = getBusIndex(terminals2[i], busIndexes);
                voltageLevels1[i] = voltageLevelIndexes.get(terminals1[i].getVoltageLevel().getId());
                voltageLevels2[i] = voltageLevelIndexes.get(terminals2[i].getVoltageLevel().getId());
            }
        }

        private static int getBusIndex(Terminal terminal, Map<String, Integer> busIndexes) {
            Bus bus = terminal.getBusView().getBus();
            return bus != null ? busIndexes.get(bus.getId()) : -1;
        }
    }

    /**
     * Adds a link of the base bus graph: where the hypothesis changes nothing, its ends are on the buses they are on
     * in the network.
     */
    private void addLink(BaseBusGraph baseBusGraph, int link, int[] baseBusToNum, boolean[] recomputed, TIntArrayList[] adjacencyList) {
        if (recomputed[baseBusGraph.voltageLevels1[link]] || recomputed[baseBusGraph.voltageLevels2[link]]) {
            addLink(baseBusGraph.terminals1[link], baseBusGraph.terminals2[link], adjacencyList);
            return;
        }
        int bus1 = baseBusGraph.buses1[link];
        int bus2 = baseBusGraph.buses2[link];
        if (bus1 >= 0 && bus2 >= 0) {
            int num1 = baseBusToNum[bus1];
            int num2 = baseBusToNum[bus2];
            adjacencyList[num1].add(num2);
            adjacencyList[num2].add(num1);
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

    // ----- switches

    /**
     * Whether this is a bus/breaker view (a bus view otherwise)
     */
    public boolean isBusBreakerView() {
        return busBreakerView;
    }

    /**
     * The hypothetical bus view under the same hypothesis: this topology itself if it is a bus view
     */
    public HypotheticalTopology getBusViewTopology() {
        if (!busBreakerView) {
            return this;
        }
        if (busViewTopology == null) {
            busViewTopology = compute(network, hypothesis);
        }
        return busViewTopology;
    }

    public Network getNetwork() {
        return network;
    }

    /**
     * The switches of the view, i.e. the ones which are not merged into the buses: none in a bus view; in a
     * bus/breaker view, the retained switches of the voltage levels with a node/breaker topology and all the switches
     * of the ones with a bus/breaker topology.
     */
    public Set<String> getSwitchIds() {
        return Collections.unmodifiableSet(switchBuses.keySet());
    }

    /**
     * The bus at the first end of a switch of the view, empty if there is none
     */
    public Optional<HypotheticalBus> getSwitchBus1(String switchId) {
        return Optional.ofNullable(getSwitchBuses(switchId)[0]);
    }

    /**
     * The bus at the second end of a switch of the view, empty if there is none
     */
    public Optional<HypotheticalBus> getSwitchBus2(String switchId) {
        return Optional.ofNullable(getSwitchBuses(switchId)[1]);
    }

    private HypotheticalBus[] getSwitchBuses(String switchId) {
        HypotheticalBus[] switchEnds = switchBuses.get(Objects.requireNonNull(switchId));
        if (switchEnds == null) {
            throw new IllegalArgumentException("Switch '" + switchId + "' is not in the view");
        }
        return switchEnds;
    }

    /**
     * Whether the switch would be open
     */
    public boolean isOpen(Switch aSwitch) {
        return switchOpen.getOrDefault(aSwitch.getId(), aSwitch.isOpen());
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
        Bus currentBus = getCurrentBus(terminal);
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
            this.busBefore = getCurrentBus(terminal);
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
