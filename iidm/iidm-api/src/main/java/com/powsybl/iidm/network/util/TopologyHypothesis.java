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

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A set of topological changes which are not applied on the network: positions of switches and connection status of
 * terminals. Everything which is not given keeps its current value.
 * <p>
 * The connection status of a terminal means, in a bus/breaker voltage level, the value {@link Terminal#isConnected()}
 * would have. In a node/breaker voltage level, a terminal given as disconnected is considered as detached from its
 * node, whatever the positions of the switches (a real disconnection would open switches, which have to be given to be
 * taken into account); giving a terminal as connected has no effect there, as the connection only results from the
 * positions of the switches.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class TopologyHypothesis {

    private static final TopologyHypothesis EMPTY = new TopologyHypothesis(Map.of(), Map.of());

    private final Map<String, Boolean> switchOpen;
    private final Map<Terminal, Boolean> terminalConnected;

    private TopologyHypothesis(Map<String, Boolean> switchOpen, Map<Terminal, Boolean> terminalConnected) {
        this.switchOpen = switchOpen;
        this.terminalConnected = terminalConnected;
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

        private final Map<String, Boolean> switchOpen = new HashMap<>();
        private final Map<Terminal, Boolean> terminalConnected = new IdentityHashMap<>();

        private Builder() {
        }

        public Builder withSwitchOpen(String switchId, boolean open) {
            switchOpen.put(Objects.requireNonNull(switchId), open);
            return this;
        }

        public Builder withTerminalConnected(Terminal terminal, boolean connected) {
            terminalConnected.put(Objects.requireNonNull(terminal), connected);
            return this;
        }

        /**
         * All the terminals of the equipment are connected or disconnected
         */
        public Builder withConnectableConnected(Connectable<?> connectable, boolean connected) {
            Objects.requireNonNull(connectable).getTerminals().forEach(terminal -> withTerminalConnected(terminal, connected));
            return this;
        }

        public TopologyHypothesis build() {
            return new TopologyHypothesis(Map.copyOf(switchOpen), Collections.unmodifiableMap(new IdentityHashMap<>(terminalConnected)));
        }
    }

    /**
     * Whether the switch is open in this hypothesis
     */
    public boolean isOpen(Switch aSwitch) {
        Boolean open = switchOpen.get(aSwitch.getId());
        return open != null ? open : aSwitch.isOpen();
    }

    /**
     * Whether the terminal is connected in this hypothesis
     *
     * @param currentValue the value when the hypothesis says nothing about this terminal
     */
    public boolean isConnected(Terminal terminal, boolean currentValue) {
        Boolean connected = terminalConnected.get(terminal);
        return connected != null ? connected : currentValue;
    }

    /**
     * Ids of the switches whose position is given
     */
    public Set<String> getSwitchIds() {
        return switchOpen.keySet();
    }

    /**
     * Terminals whose connection status is given
     */
    public Set<Terminal> getTerminals() {
        return terminalConnected.keySet();
    }

    public boolean isEmpty() {
        return switchOpen.isEmpty() && terminalConnected.isEmpty();
    }
}
