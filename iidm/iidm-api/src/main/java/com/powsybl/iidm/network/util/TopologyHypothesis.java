/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.util;

import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.Terminal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * A set of topological changes which are not applied on the network: positions of switches, and connections or
 * disconnections of terminals or equipments. Everything which is not given keeps its current state.
 * <p>
 * A connection or a disconnection is described as an intention, exactly as {@link Terminal#connect(Predicate)} and
 * {@link Terminal#disconnect(Predicate)} are: whatever the kind of topology of the voltage levels, the way to
 * achieve it (a mere attribute of the terminal, or switches to operate) is found by
 * {@link HypotheticalTopology} when the hypothesis is evaluated on a network.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class TopologyHypothesis {

    /**
     * The connection or disconnection of a group of terminals, which is done for all of them or for none of them
     * (as the connection of all the terminals of an equipment).
     *
     * @param terminals        the terminals to connect or disconnect
     * @param connect          true for a connection, false for a disconnection
     * @param operableSwitches the switches which may be operated, with the meaning of the predicate of
     *                         {@link Terminal#connect(Predicate)} for a connection and of
     *                         {@link Terminal#disconnect(Predicate)} for a disconnection
     */
    public record ConnectionChange(List<Terminal> terminals, boolean connect, Predicate<Switch> operableSwitches) {
        public ConnectionChange {
            terminals = List.copyOf(terminals);
            Objects.requireNonNull(operableSwitches);
        }
    }

    private static final TopologyHypothesis EMPTY = new TopologyHypothesis(Map.of(), List.of());

    private final Map<String, Boolean> switchOpen;
    private final List<ConnectionChange> connectionChanges;

    private TopologyHypothesis(Map<String, Boolean> switchOpen, List<ConnectionChange> connectionChanges) {
        this.switchOpen = switchOpen;
        this.connectionChanges = connectionChanges;
    }

    /**
     * The hypothesis which changes nothing
     */
    public static TopologyHypothesis empty() {
        return EMPTY;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private final Map<String, Boolean> switchOpen = new LinkedHashMap<>();
        private final List<ConnectionChange> connectionChanges = new ArrayList<>();

        private Builder() {
        }

        /**
         * The switch is open or closed. A position given this way prevails over the switches operated to connect or
         * disconnect terminals.
         */
        public Builder withSwitchOpen(String switchId, boolean open) {
            switchOpen.put(Objects.requireNonNull(switchId), open);
            return this;
        }

        /**
         * The terminal is connected or disconnected, as {@link Terminal#connect()} or {@link Terminal#disconnect()}
         * would do
         */
        public Builder withTerminalConnected(Terminal terminal, boolean connected) {
            return withTerminalConnected(terminal, connected, getDefaultOperableSwitches(connected));
        }

        /**
         * The terminal is connected or disconnected, as {@link Terminal#connect(Predicate)} or
         * {@link Terminal#disconnect(Predicate)} would do
         */
        public Builder withTerminalConnected(Terminal terminal, boolean connected, Predicate<Switch> operableSwitches) {
            return withTerminalsConnected(List.of(Objects.requireNonNull(terminal)), connected, operableSwitches);
        }

        /**
         * The terminals are all connected or all disconnected, or none of them if it is not possible for one of them
         */
        public Builder withTerminalsConnected(List<? extends Terminal> terminals, boolean connected, Predicate<Switch> operableSwitches) {
            connectionChanges.add(new ConnectionChange(new ArrayList<>(terminals), connected, operableSwitches));
            return this;
        }

        /**
         * All the terminals of the equipment are connected or disconnected, as {@link Connectable#connect()} or
         * {@link Connectable#disconnect()} would do
         */
        public Builder withConnectableConnected(Connectable<?> connectable, boolean connected) {
            return withConnectableConnected(connectable, connected, getDefaultOperableSwitches(connected));
        }

        /**
         * All the terminals of the equipment are connected or disconnected, as {@link Connectable#connect(Predicate)}
         * or {@link Connectable#disconnect(Predicate)} would do
         */
        public Builder withConnectableConnected(Connectable<?> connectable, boolean connected, Predicate<Switch> operableSwitches) {
            return withTerminalsConnected(Objects.requireNonNull(connectable).getTerminals(), connected, operableSwitches);
        }

        private static Predicate<Switch> getDefaultOperableSwitches(boolean connected) {
            return connected ? SwitchPredicates.IS_NONFICTIONAL_BREAKER : SwitchPredicates.IS_NONFICTIONAL_CLOSED_BREAKER;
        }

        public TopologyHypothesis build() {
            return new TopologyHypothesis(Map.copyOf(switchOpen), List.copyOf(connectionChanges));
        }
    }

    /**
     * The positions of the switches given explicitly (switch id -> open)
     */
    public Map<String, Boolean> getSwitchOpen() {
        return switchOpen;
    }

    /**
     * The connections and disconnections of terminals, in the order they have been given
     */
    public List<ConnectionChange> getConnectionChanges() {
        return connectionChanges;
    }

    public boolean isEmpty() {
        return switchOpen.isEmpty() && connectionChanges.isEmpty();
    }
}
