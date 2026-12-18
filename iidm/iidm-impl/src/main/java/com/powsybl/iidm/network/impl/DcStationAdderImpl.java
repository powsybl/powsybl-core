/**
 * Copyright (c) 2026, SuperGrid Institute (https://www.supergrid-institute.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.impl;

import com.powsybl.commons.ref.Ref;
import com.powsybl.iidm.network.DcStation;
import com.powsybl.iidm.network.DcStationAdder;

/**
 * @author Baptiste Perreyon {@literal <baptiste.perreyon at supergrid-institute.com>}
 */
public class DcStationAdderImpl extends AbstractIdentifiableAdder<DcStationAdderImpl> implements DcStationAdder {

    private final Ref<NetworkImpl> networkRef;
    private final Ref<SubnetworkImpl> subnetworkRef;

    DcStationAdderImpl(Ref<NetworkImpl> networkRef, Ref<SubnetworkImpl> subnetworkRef) {
        this.networkRef = networkRef;
        this.subnetworkRef = subnetworkRef;
    }

    @Override
    public DcStation add() {
        String id = checkAndGetUniqueId();
        DcStationImpl dcStation = new DcStationImpl(id, getName(), isFictitious(), networkRef, subnetworkRef);
        getNetwork().getIndex().checkAndAdd(dcStation);
        getNetwork().getListeners().notifyCreation(dcStation);
        return dcStation;
    }

    @Override
    protected NetworkImpl getNetwork() {
        return networkRef.get();
    }

    @Override
    protected String getTypeDescription() {
        return "DC Station";
    }
}
