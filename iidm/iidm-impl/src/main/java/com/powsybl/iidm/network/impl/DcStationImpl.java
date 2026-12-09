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

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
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
            throw new PowsyblException("Cannot access network of removed substation " + id);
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
        return getDcSwitchStream().collect(Collectors.toSet());
    }

    @Override
    public Stream<DcSwitch> getDcSwitchStream() {
        return getNetwork().getDcSwitchStream()
            .filter(sw -> dcNodes.contains(sw.getDcNode1()) && dcNodes.contains(sw.getDcNode2()))
            .distinct();
    }

    @Override
    public Iterable<VoltageSourceConverter> getVoltageSourceConverters() {
        return getVoltageSourceConverterStream().collect(Collectors.toSet());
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
        return getLineCommutatedConverterStream().collect(Collectors.toSet());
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
        return getDcGroundStream().collect(Collectors.toSet());
    }

    @Override
    public Stream<DcGround> getDcGroundStream() {
        return dcNodes.stream().flatMap(DcNode::getDcGroundStream).distinct();
    }
}
