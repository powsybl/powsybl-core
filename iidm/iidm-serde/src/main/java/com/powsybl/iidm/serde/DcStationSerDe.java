/**
 * Copyright (c) 2026, SuperGrid Institute (https://www.supergrid-institute.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.serde;

import com.powsybl.iidm.network.DcNode;
import com.powsybl.iidm.network.DcStation;
import com.powsybl.iidm.network.DcStationAdder;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.util.IidmSerDeUtil;

import java.util.Objects;

/**
 * @author Baptiste Perreyon {@literal <baptiste.perreyon at supergrid-institute.com>}
 */
public class DcStationSerDe extends AbstractSimpleIdentifiableSerDe<DcStation, DcStationAdder, Network> {

    static final DcStationSerDe INSTANCE = new DcStationSerDe();
    static final String ROOT_ELEMENT_NAME = "dcStation";
    static final String ARRAY_ELEMENT_NAME = "dcStations";

    @Override
    protected String getRootElementName() {
        return ROOT_ELEMENT_NAME;
    }

    @Override
    protected DcStationAdder createAdder(Network network) {
        return network.newDcStation();
    }

    @Override
    protected void writeRootElementAttributes(DcStation dcStation, Network n, NetworkSerializerContext context) {
        // Nothing to write
    }

    @Override
    protected void writeSubElements(DcStation dcStation, Network n, NetworkSerializerContext context) {
        context.getWriter().writeStartNodes();
        for (DcNode dcNode : IidmSerDeUtil.sorted(dcStation.getNetwork(), dcStation.getDcNodes(), context.getOptions())) {
            DcNodeSerDe.INSTANCE.write(dcNode, dcStation, context);
        }
        context.getWriter().writeEndNodes();
    }

    @Override
    protected DcStation readRootElementAttributes(DcStationAdder adder, Network n, NetworkDeserializerContext context) {
        return adder.add();
    }

    @Override
    protected void readSubElements(DcStation dcStation, NetworkDeserializerContext context) {
        context.getReader().readChildNodes(elementName -> {
            if (Objects.equals(elementName, DcNodeSerDe.ROOT_ELEMENT_NAME)) {
                DcNodeSerDe.INSTANCE.read(dcStation, context);
            } else {
                readSubElement(elementName, dcStation, context);
            }
        });
    }
}
