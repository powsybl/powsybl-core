/**
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.elements;

import com.powsybl.cgmes.conversion.Context;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.*;
import com.powsybl.triplestore.api.PropertyBag;

import java.util.*;

import static com.powsybl.cgmes.conversion.Conversion.*;
import static com.powsybl.cgmes.conversion.elements.AbstractConductingEquipmentConversion.getDefaultIsOpen;

/**
 * @author Luma Zamarreño {@literal <zamarrenolm at aia.es>}
 * @author José Antonio Marqués {@literal <marquesja at aia.es>}
 */
public final class TerminalConversion {

    private TerminalConversion() {
    }

    public static void create(Network network, PropertyBag cgmesTerminal, Context context) {
        String cgmesTerminalId = cgmesTerminal.getId(CgmesNames.TERMINAL);
        boolean connected = cgmesTerminal.asBoolean(CgmesNames.CONNECTED, true);
        if (createFictitiousSwitch(network, cgmesTerminalId, connected, context)) {
            create(network, cgmesTerminalId, context);
        }
    }

    private static boolean createFictitiousSwitch(Network network, String cgmesTerminalId, boolean connected, Context context) {
        // Terminal id shouldn't be null
        Objects.requireNonNull(cgmesTerminalId);

        // Only create if it's a disconnected terminal of a connectable that's not a busbar section.
        Identifiable<?> identifiable = network.getIdentifiable(cgmesTerminalId);
        if (connected || identifiable == null || identifiable.getType() == IdentifiableType.BUSBAR_SECTION) {
            return false;
        }

        // Check if a fictitious switch has already been created (from a previous update).
        if (network.getSwitchStream()
            .anyMatch(s -> "true".equals(s.getProperty(PROPERTY_IS_CREATED_FOR_DISCONNECTED_TERMINAL))
                && cgmesTerminalId.equals(s.getProperty(PROPERTY_TERMINAL)))) {
            return false;
        }

        // Check if configuration allows fictitious switch creation.
        return switch (context.config().getCreateFictitiousSwitchesForDisconnectedTerminalsMode()) {
            case NEVER -> false;
            case ALWAYS -> true;
            case ALWAYS_EXCEPT_SWITCHES -> identifiable.getType() != IdentifiableType.SWITCH;
        };
    }

    private static void create(Network network, String cgmesTerminalId, Context context) {
        Identifiable<?> identifiable = network.getIdentifiable(cgmesTerminalId);
        if (identifiable instanceof Switch sw) {
            if (sw.getVoltageLevel().getTopologyKind() == TopologyKind.NODE_BREAKER) {
                createSwitchForSwitch(sw, getNode(sw, cgmesTerminalId), cgmesTerminalId, context);
            }
        } else if (identifiable instanceof Connectable<?> connectable) {
            Terminal terminal = getTerminal(connectable, cgmesTerminalId);
            if (terminal != null && terminal.getVoltageLevel().getTopologyKind() == TopologyKind.NODE_BREAKER) {
                createSwitchForTerminal(terminal, cgmesTerminalId, context);
            }
        }
    }

    private static int getNode(Switch sw, String terminalId) {
        String aliasType = sw.getAliasType(terminalId).orElse("");
        if (ALIAS_TERMINAL1.equals(aliasType)) {
            return sw.getVoltageLevel().getNodeBreakerView().getNode1(sw.getId());
        } else if (ALIAS_TERMINAL2.equals(aliasType)) {
            return sw.getVoltageLevel().getNodeBreakerView().getNode2(sw.getId());
        } else {
            throw new PowsyblException("Unexpected terminal " + terminalId + " in the switch " + sw.getId());
        }
    }

    private static void createSwitchForSwitch(Switch sw, int node, String cgmesTerminalId, Context context) {
        int newNode = sw.getVoltageLevel().getNodeBreakerView().getMaximumNodeIndex() + 1;
        // better to create the new switch in the correct direction
        if (node == sw.getVoltageLevel().getNodeBreakerView().getNode1(sw.getId())) {
            createSwitch(sw.getVoltageLevel(), cgmesTerminalId, node, newNode, context);
        } else {
            createSwitch(sw.getVoltageLevel(), cgmesTerminalId, newNode, node, context);
        }
        moveSwitchNode(sw, node, newNode);
    }

    /**
     * Create the switch again with its node {@code node} replaced by {@code newNode}.
     */
    public static void moveSwitchNode(Switch sw, int node, int newNode) {
        int node1 = sw.getVoltageLevel().getNodeBreakerView().getNode1(sw.getId());
        int node2 = sw.getVoltageLevel().getNodeBreakerView().getNode2(sw.getId());
        VoltageLevel.NodeBreakerView.SwitchAdder adder = sw.getVoltageLevel().getNodeBreakerView().newSwitch()
                .setId(sw.getId())
                .setName(sw.getNameOrId())
                .setNode1(node1 == node ? newNode : node1)
                .setNode2(node2 == node ? newNode : node2)
                .setKind(sw.getKind())
                .setRetained(sw.isRetained())
                .setOpen(sw.isOpen())
                .setFictitious(sw.isFictitious());

        // Copy properties and aliases
        Map<String, String> properties = new HashMap<>();
        sw.getPropertyNames().forEach(propertyName -> properties.put(propertyName, sw.getProperty(propertyName)));
        Map<String, String> aliases = new HashMap<>();
        sw.getAliases().forEach(alias -> aliases.put(alias, sw.getAliasType(alias).orElse("")));

        // remove the current switch
        sw.getVoltageLevel().getNodeBreakerView().removeSwitch(sw.getId());

        // create the new switch and set properties and aliases
        Switch newSw = adder.add();
        properties.forEach(newSw::setProperty);
        aliases.forEach(newSw::addAlias);
    }

    private static void createSwitchForTerminal(Terminal terminal, String cgmesTerminalId, Context context) {
        int node = terminal.getNodeBreakerView().getNode();
        List<Integer> nodesInternalConnectedTo = terminal.getVoltageLevel().getNodeBreakerView().getNodesInternalConnectedTo(node);
        int numberOfSwitchesConnectedTo = terminal.getVoltageLevel().getNodeBreakerView().getSwitches(node).size();
        if (nodesInternalConnectedTo.size() == 1 && numberOfSwitchesConnectedTo == 0) {
            // There is no need anymore of the internal connection with the addition of the fictitious switch.
            int otherNode = nodesInternalConnectedTo.getFirst();
            createSwitch(terminal.getVoltageLevel(), cgmesTerminalId, node, otherNode, context);
            terminal.getVoltageLevel().getNodeBreakerView().removeInternalConnections(node, otherNode);
        } else {
            int newNode = terminal.getVoltageLevel().getNodeBreakerView().getMaximumNodeIndex() + 1;
            createSwitch(terminal.getVoltageLevel(), cgmesTerminalId, node, newNode, context);
            terminal.getNodeBreakerView().moveConnectable(newNode, terminal.getVoltageLevel().getId());
        }
    }

    // The terminal associated with the fictitious switch is recorded as a property because the alias must be unique.
    // In some cases, it may have already been recorded as an alias associated with other equipment
    private static void createSwitch(VoltageLevel voltageLevel, String cgmesTerminalId, int node1, int node2, Context context) {
        String switchId = fictitiousSwitchId(cgmesTerminalId);
        // The switch is closed for all variants but the current one.
        // 2 calls to setOpen() are needed.
        Switch sw = voltageLevel.getNodeBreakerView().newSwitch()
                .setFictitious(true)
                .setId(switchId)
                .setName(cgmesTerminalId)
                .setNode1(node1)
                .setNode2(node2)
                // This makes it closed for all variants.
                .setOpen(false)
                .setKind(SwitchKind.BREAKER)
                .setEnsureIdUnicity(context.config().isEnsureIdAliasUnicity())
                .add();
        // This makes it open for the current variant.
        sw.setOpen(true);
        sw.setProperty(PROPERTY_IS_CREATED_FOR_DISCONNECTED_TERMINAL, "true");
        sw.setProperty(PROPERTY_TERMINAL, cgmesTerminalId);
    }

    static Terminal getTerminal(Connectable<?> connectable, String terminalId) {
        String aliasType = connectable.getAliasType(terminalId).orElse("");
        return switch (aliasType) {
            case ALIAS_TERMINAL, ALIAS_TERMINAL1 -> connectable.getTerminals().get(0);
            case ALIAS_TERMINAL2 -> connectable.getTerminals().get(1);
            case ALIAS_TERMINAL3 -> connectable.getTerminals().get(2);
            case ALIAS_TERMINAL_BOUNDARY -> null;
            default -> throw new PowsyblException("Unexpected terminal " + terminalId + " in the connectable " + connectable.getId());
        };
    }

    /**
     * The id of the fictitious switch of a disconnected terminal.
     */
    public static String fictitiousSwitchId(String cgmesTerminalId) {
        return cgmesTerminalId + "_SW_fict";
    }

    public static void update(Switch sw, Context context) {
        boolean isOpen = getIsTerminalOpen(sw, context).orElse(getDefaultIsOpen(sw, context));
        sw.setOpen(isOpen);
    }

    private static Optional<Boolean> getIsTerminalOpen(Switch sw, Context context) {
        return getIsTerminalConnected(sw, context).map(connected -> !connected);
    }

    private static Optional<Boolean> getIsTerminalConnected(Switch sw, Context context) {
        String cgmesTerminalId = sw.getProperty(PROPERTY_TERMINAL);
        return cgmesTerminalId != null
                ? Optional.ofNullable(context.cgmesTerminal(cgmesTerminalId)).flatMap(cgmesTerminal -> cgmesTerminal.asBoolean(CgmesNames.CONNECTED))
                : Optional.empty();
    }
}
