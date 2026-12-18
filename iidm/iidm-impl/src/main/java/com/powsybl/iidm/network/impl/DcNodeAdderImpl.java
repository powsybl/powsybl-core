/**
 * Copyright (c) 2025, Coreso SA (https://www.coreso.eu/) and TSCNET Services GmbH (https://www.tscnet.eu/)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.impl;

import com.powsybl.commons.ref.Ref;
import com.powsybl.iidm.network.DcNode;
import com.powsybl.iidm.network.DcNodeAdder;
import com.powsybl.iidm.network.ValidationUtil;

import java.util.Optional;

/**
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public class DcNodeAdderImpl extends AbstractIdentifiableAdder<DcNodeAdderImpl> implements DcNodeAdder {

    private final Ref<NetworkImpl> networkRef;
    private final Ref<SubnetworkImpl> subnetworkRef;
    private final DcStationImpl dcStation;
    private double nominalV = Double.NaN;
    private double lowVoltageLimit = Double.NaN;
    private double highVoltageLimit = Double.NaN;

    DcNodeAdderImpl(Ref<NetworkImpl> ref, Ref<SubnetworkImpl> subnetworkRef) {
        this.networkRef = ref;
        this.dcStation = null;
        this.subnetworkRef = subnetworkRef;
    }

    DcNodeAdderImpl(DcStationImpl dcStation) {
        this.dcStation = dcStation;
        this.networkRef = dcStation.getNetworkRef();
        this.subnetworkRef = dcStation.getSubnetworkRef();
    }

    @Override
    public DcNodeAdder setNominalV(double nominalV) {
        this.nominalV = nominalV;
        return this;
    }

    @Override
    public DcNodeAdder setLowVoltageLimit(double lowVoltageLimit) {
        this.lowVoltageLimit = lowVoltageLimit;
        return this;
    }

    @Override
    public DcNodeAdder setHighVoltageLimit(double highVoltageLimit) {
        this.highVoltageLimit = highVoltageLimit;
        return this;
    }

    @Override
    public DcNode add() {
        String id = checkAndGetUniqueId();
        ValidationUtil.checkNominalV(this, nominalV);
        ValidationUtil.checkVoltageLimits(this, lowVoltageLimit, highVoltageLimit);

        DcNodeImpl dcNode = new DcNodeImpl(networkRef, subnetworkRef, dcStation, id, getName(), isFictitious(), nominalV, lowVoltageLimit, highVoltageLimit);
        NetworkImpl network = networkRef.get();
        network.getIndex().checkAndAdd(dcNode);
        network.getListeners().notifyCreation(dcNode);
        getParentNetwork().getDcTopologyModel().addDcNodeToTopology(dcNode);
        if (dcStation != null) {
            dcStation.addDcNode(dcNode);
        }
        return dcNode;
    }

    @Override
    protected NetworkImpl getNetwork() {
        return networkRef.get();
    }

    @Override
    protected String getTypeDescription() {
        return "DC Node";
    }

    private AbstractNetwork getParentNetwork() {
        return Optional.ofNullable((AbstractNetwork) subnetworkRef.get()).orElse(getNetwork());
    }
}
