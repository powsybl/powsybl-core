/**
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.ucte.converter;

import com.google.auto.service.AutoService;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.*;
import com.powsybl.ucte.converter.util.UcteExporterReports;
import com.powsybl.ucte.network.UcteCountryCode;
import com.powsybl.ucte.network.UcteElementId;
import com.powsybl.ucte.network.UcteNodeCode;
import com.powsybl.ucte.network.UcteVoltageLevelCode;
import com.powsybl.ucte.network.util.UcteNetworkUtil;

import java.util.*;

/**
 * @author Clément LECLERC {@literal <clement.leclerc@rte-france.com>}
 */
@AutoService(NamingStrategy.class)
public class CounterNamingStrategy extends AbstractNamingStrategy {

    private int voltageLevelCounter;

    @Override
    public String getName() {
        return "Counter";
    }

    private ExportedVoltageLevels exportedVoltageLevels = ExportedVoltageLevels.all();

    @Override
    public ExportedVoltageLevels getExportedVoltageLevels() {
        return exportedVoltageLevels;
    }

    @Override
    public void initializeNetwork(Network network, ReportNode reportNode) {
        exportedVoltageLevels = ExportedVoltageLevels.compute(network, UcteExporterReports.namingStrategySetup(reportNode));
        voltageLevelCounter = 0;
        network.getVoltageLevelStream()
                .filter(exportedVoltageLevels::isExported)
                .forEach(this::processVoltageLevel);

        network.getBranchStream().forEach(this::generateUcteElementId);
        network.getBoundaryLineStream().forEach(this::generateUcteElementId);
    }

    private void processVoltageLevel(VoltageLevel voltageLevel) {
        Iterator<Bus> buslist = voltageLevel.getBusBreakerView().getBuses().iterator();
        for (int i = 0; buslist.hasNext(); i++) {
            Bus bus = buslist.next();
            char orderCode = UcteNetworkUtil.getOrderCode(i);
            generateUcteNodeId(bus.getId(), voltageLevel, orderCode);
        }

        voltageLevel.getBusBreakerView().getSwitches()
                .forEach(this::generateUcteElementId);
        voltageLevelCounter++;
    }

    private UcteNodeCode generateUcteNodeId(String busId, VoltageLevel voltageLevel, char orderCode) {
        if (UcteNodeCode.isUcteNodeId(busId)) {
            return changeOrderCode(busId, orderCode);
        }
        return createNewUcteNodeId(busId, voltageLevel, orderCode);
    }

    private UcteNodeCode changeOrderCode(String busId, char orderCode) {
        UcteNodeCode newNodeCode = UcteNodeCode.parseUcteNodeCode(busId).orElseThrow();
        newNodeCode.setBusbar(orderCode);
        ucteNodeIds.put(busId, newNodeCode);
        return newNodeCode;
    }

    private UcteNodeCode createNewUcteNodeId(String busId, VoltageLevel voltageLevel, char orderCode) {
        String newNodeId = String.format("%05d", voltageLevelCounter);
        char countryCode = exportedVoltageLevels.getCountry(voltageLevel).getUcteCode();
        char voltageLevelCode = UcteVoltageLevelCode.voltageLevelCodeFromVoltage(voltageLevel.getNominalV());

        UcteNodeCode ucteNodeCode = new UcteNodeCode(
                UcteCountryCode.fromUcteCode(countryCode),
                newNodeId,
                UcteVoltageLevelCode.voltageLevelCodeFromChar(voltageLevelCode),
                orderCode);

        ucteNodeIds.put(busId, ucteNodeCode);
        return ucteNodeCode;
    }

    private UcteElementId generateUcteElementId(String id, UcteNodeCode node1, UcteNodeCode node2) {
        if (ucteElementIds.containsKey(id)) {
            return ucteElementIds.get(id);
        }

        UcteElementId uniqueElementId = UcteNetworkUtil.ORDER_CODES.stream()
                .map(orderCode -> new UcteElementId(node1, node2, orderCode))
                .filter(elementId -> !ucteElementIds.containsValue(elementId))
                .findFirst()
                .orElseThrow(() -> new UcteException("Unable to generate unique element ID"));

        ucteElementIds.put(id, uniqueElementId);
        return uniqueElementId;
    }

    private UcteElementId generateUcteElementId(Branch<?> branch) {
        if (ucteElementIds.containsKey(branch.getId())) {
            return ucteElementIds.get(branch.getId());
        }
        UcteNodeCode node1 = ucteNodeIds.get(branch.getTerminal1().getBusBreakerView().getConnectableBus().getId());
        UcteNodeCode node2 = ucteNodeIds.get(branch.getTerminal2().getBusBreakerView().getConnectableBus().getId());

        return generateUcteElementId(branch.getId(), node1, node2);
    }

    private UcteElementId generateUcteElementId(BoundaryLine boundaryLine) {
        if (ucteElementIds.containsKey(boundaryLine.getId())) {
            return ucteElementIds.get(boundaryLine.getId());
        }

        UcteNodeCode code1;
        UcteNodeCode code2;

        code1 = getUcteNodeCode(boundaryLine.getTerminal().getBusBreakerView().getConnectableBus());

        if (boundaryLine.getPairingKey() != null && UcteNodeCode.isUcteNodeId(boundaryLine.getPairingKey())) {
            code2 = UcteNodeCode.parseUcteNodeCode(boundaryLine.getPairingKey()).orElseThrow();
            ucteNodeIds.put(boundaryLine.getPairingKey(), code2);
        } else {
            code2 = generateUcteNodeId(boundaryLine.getId(), boundaryLine.getTerminal().getVoltageLevel(), UcteNetworkUtil.getOrderCode(0));
        }
        return generateUcteElementId(boundaryLine.getId(), code1, code2);
    }

    private UcteElementId generateUcteElementId(Switch sw) {
        if (ucteElementIds.containsKey(sw.getId())) {
            return ucteElementIds.get(sw.getId());
        }

        VoltageLevel.BusBreakerView view = sw.getVoltageLevel().getBusBreakerView();
        Bus bus1 = view.getBus1(sw.getId());
        Bus bus2 = view.getBus2(sw.getId());

        UcteNodeCode u1 = getUcteNodeCode(bus1.getId());
        UcteNodeCode u2 = getUcteNodeCode(bus2.getId());

        return generateUcteElementId(sw.getId(), u1, u2);
    }

}
