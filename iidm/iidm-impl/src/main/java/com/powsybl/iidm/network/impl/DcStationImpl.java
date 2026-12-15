/**
 * Copyright (c) 2026, SuperGrid Institute (https://www.supergrid-institute.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.impl;

import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.ref.Ref;
import com.powsybl.iidm.network.*;

import java.util.*;
import java.util.stream.Stream;

/**
 * @author Baptiste Perreyon {@literal <baptiste.perreyon at supergrid-institute.com>}
 */
public class DcStationImpl extends AbstractIdentifiable<DcStation> implements DcStation {

    private final Ref<NetworkImpl> networkRef;
    private final Ref<SubnetworkImpl> subnetworkRef;

    private final Set<DcNode> dcNodes = new LinkedHashSet<>();

    private boolean removed = false;

    DcStationImpl(String id, String name, boolean fictitious, Ref<NetworkImpl> networkRef, Ref<SubnetworkImpl> subnetworkRef) {
        super(id, name, fictitious);
        this.networkRef = networkRef;
        this.subnetworkRef = subnetworkRef;
    }

    Ref<SubnetworkImpl> getSubnetworkRef() {
        return subnetworkRef;
    }

    @Override
    public ContainerType getContainerType() {
        return ContainerType.DC_STATION;
    }

    @Override
    public NetworkImpl getNetwork() {
        if (removed) {
            throw new PowsyblException("Cannot access network of removed DC station " + id);
        }
        return networkRef.get();
    }

    protected Ref<NetworkImpl> getNetworkRef() {
        return networkRef;
    }

    @Override
    public Network getParentNetwork() {
        return Optional.ofNullable((Network) subnetworkRef.get()).orElse(getNetwork());
    }

    @Override
    protected String getTypeDescription() {
        return "DC Station";
    }

    void addDcNode(DcNode dcNode) {
        dcNodes.add(dcNode);
    }

    void removeDcNode(DcNode dcNode) {
        Objects.requireNonNull(dcNode);
        dcNodes.remove(dcNode);
    }

    @Override
    public DcNodeAdder newDcNode() {
        return new DcNodeAdderImpl(this);
    }

    @Override
    public Iterable<DcNode> getDcNodes() {
        return Collections.unmodifiableSet(dcNodes);
    }

    @Override
    public Stream<DcNode> getDcNodeStream() {
        return dcNodes.stream();
    }

    @Override
    public Iterable<DcSwitch> getDcSwitches() {
        return getDcSwitchStream().toList();
    }

    @Override
    public Stream<DcSwitch> getDcSwitchStream() {
        return getNetwork().getDcSwitchStream()
            .filter(sw -> dcNodes.contains(sw.getDcNode1()) && dcNodes.contains(sw.getDcNode2()));
    }

    @Override
    public Iterable<VoltageSourceConverter> getVoltageSourceConverters() {
        return getVoltageSourceConverterStream().toList();
    }

    @Override
    public Stream<VoltageSourceConverter> getVoltageSourceConverterStream() {
        return dcNodes.stream()
            .flatMap(DcNode::getVoltageSourceConverterStream)
            .filter(vsc -> dcNodes.contains(vsc.getDcTerminal1().getDcNode()) && dcNodes.contains(vsc.getDcTerminal2().getDcNode()))
            .distinct();
    }

    @Override
    public Iterable<LineCommutatedConverter> getLineCommutatedConverters() {
        return getLineCommutatedConverterStream().toList();
    }

    @Override
    public Stream<LineCommutatedConverter> getLineCommutatedConverterStream() {
        return dcNodes.stream()
            .flatMap(DcNode::getLineCommutatedConverterStream)
            .filter(lcc -> dcNodes.contains(lcc.getDcTerminal1().getDcNode()) && dcNodes.contains(lcc.getDcTerminal2().getDcNode()))
            .distinct();
    }

    @Override
    public Iterable<DcGround> getDcGrounds() {
        return getDcGroundStream().toList();
    }

    @Override
    public Stream<DcGround> getDcGroundStream() {
        return dcNodes.stream().flatMap(DcNode::getDcGroundStream).distinct();
    }

    @Override
    public void remove() {
        checkRemovability();

        NetworkImpl network = getNetwork();
        network.getListeners().notifyBeforeRemoval(this);

        // Remove all DC switches connected to a DC node of this station
        List<DcSwitch> networkDcSwitches = network.getDcSwitchStream().toList();
        for (DcSwitch dcSwitch : networkDcSwitches) {
            if (dcNodes.contains(dcSwitch.getDcNode1()) || dcNodes.contains(dcSwitch.getDcNode2())) {
                dcSwitch.remove();
            }
        }
        // Remove DC lines and DC grounds, then the DC node
        for (DcNode dcNode : new HashSet<>(dcNodes)) {
            for (DcConnectable<?> connectable : dcNode.getDcTerminals().stream().map(DcTerminal::getDcConnectable).toList()) {
                connectable.remove();
            }
            dcNode.remove();
        }

        // Remove this DC station from the network
        network.getIndex().remove(this);

        network.getListeners().notifyAfterRemoval(id);
        removed = true;
    }

    /**
     * Check if the DcStation is connected to another DcStation or to an AC VoltageLevel via a DcLine, a DcSwitch or an AcDcConverter
     */
    private void checkRemovability() {
        NetworkImpl network = getNetwork();
        for (DcNode dcNode : dcNodes) {
            // DC lines
            for (DcLine dcLine : dcNode.getDcLines()) {
                // Check if the DC line connects to another DC station
                DcStation station1 = dcLine.getDcTerminal1().getDcNode().getNullableDcStation();
                DcStation station2 = dcLine.getDcTerminal2().getDcNode().getNullableDcStation();
                checkRemovability(station1, station2);
            }

            // AC-DC converters : if there is any, they connect the DC station to an AC VoltageLevel : the DC station cannot be removed.
            if (dcNode.getVoltageSourceConverterStream().findAny().isPresent() || dcNode.getLineCommutatedConverterStream().findAny().isPresent()) {
                throw new PowsyblException("The DC station " + id + " is still connected to a voltage level");
            }
        }

        // DC switches are processed externally because they are not accessible from a DC node.
        for (DcSwitch dcSwitch : network.getDcSwitches()) {
            if (dcNodes.contains(dcSwitch.getDcNode1()) || dcNodes.contains(dcSwitch.getDcNode2())) {
                // The DC switch is connected to one of the node of the DC Station, check if it connects the station to another.
                DcStation station1 = dcSwitch.getDcNode1().getNullableDcStation();
                DcStation station2 = dcSwitch.getDcNode2().getNullableDcStation();
                checkRemovability(station1, station2);
            }
        }
    }

    /**
     * Check if the DC station is connected to another one by a DC line or a DC switch.
     *
     * @param station1 A DC station connected on the first side of a DC line or a DC switch.
     * @param station2 A DC station connected on the second side of a DC line or a DC switch.
     * @throws PowsyblException if the DC line or the DC switch connects the DC station to another one.
     */
    private void checkRemovability(DcStation station1, DcStation station2) {
        if (station1 != this || station2 != this) {
            throw new PowsyblException("The DC station " + id + " is still connected to another DC station");
        }
    }
}
