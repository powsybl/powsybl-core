/**
 * Copyright (c) 2018, RTE (https://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.tck;

import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.test.*;
import com.powsybl.iidm.network.util.Networks;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Chamseddine BENHAMED {@literal <chamseddine.benhamed at rte-france.com>}
 */
public abstract class AbstractNetworksTest {

    @Test
    public void printBalanceSummaryTest() throws IOException {
        try (Writer writer = new StringWriter()) {
            Network network = EurostagTutorialExample1Factory.createWithMultipleConnectedComponents();
            Networks.printBalanceSummary("", network, writer);
            assertEquals("Active balance at step '':" + System.lineSeparator() +
                            "+-----------------------+--------------------------------+----------------------------------+\n" +
                            "|                       | Main CC connected/disconnected | Others CC connected/disconnected |\n" +
                            "+-----------------------+--------------------------------+----------------------------------+\n" +
                            "| Bus count             |               4                |                3                 |\n" +
                            "| Load count            | 1           | 0                | 1           | 1                  |\n" +
                            "| Load (MW)             | 600.0       | 0.0              | 600.0       | 600.0              |\n" +
                            "| Generator count       | 1           | 0                | 1           | 1                  |\n" +
                            "| Max generation (MW)   | 9999.99     | 0.0              | 9999.99     | 9999.99            |\n" +
                            "| Generation (MW)       | 607.0       | 0.0              | 607.0       | 607.0              |\n" +
                            "| Shunt at nom V (MVar) | 0.0 0.0 (0) | 0.0 0.0 (0)      | 0.0 0.0 (0) | 0.00576 0.0 (1)    |\n" +
                            "+-----------------------+-------------+------------------+-------------+--------------------+" + System.lineSeparator() +
                            "Connected loads in other CC: [LOAD2]" + System.lineSeparator() +
                            "Disconnected loads in other CC: [LOAD3]" + System.lineSeparator() +
                            "Connected generators in other CC: [GEN2]" + System.lineSeparator() +
                            "Disconnected generators in other CC: [GEN3]" + System.lineSeparator() +
                            "Disconnected shunts in other CC: [SHUNT]" + System.lineSeparator(),
                    writer.toString());
        }
    }

    @Test
    public void applySolvedValuesTest() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        ShuntCompensator shuntCompensator = network.getShuntCompensator("SHUNT");
        shuntCompensator.setSolvedSectionCount(0);
        TwoWindingsTransformer twt = network.getTwoWindingsTransformer("TWT");
        twt.getPhaseTapChanger().setSolvedTapPosition(13);
        twt.getRatioTapChanger().setSolvedTapPosition(2);
        // Modify p and q of load so that it is different to P0 and Q0
        Load load = network.getLoad("LD1");
        load.getTerminal().setP(81).setQ(11);
        // Modify p, q and v of generator so that it is different to the targets
        Generator generator = network.getGenerator("GH1");
        generator.getTerminal().setP(-86).setQ(-512);
        generator.getTerminal().getBusView().getBus().setV(401);

        assertNotEquals(shuntCompensator.getSolvedSectionCount(), shuntCompensator.getSectionCount());
        assertNotEquals(twt.getPhaseTapChanger().getSolvedTapPosition(), twt.getPhaseTapChanger().getTapPosition());
        assertNotEquals(twt.getRatioTapChanger().getSolvedTapPosition(), twt.getRatioTapChanger().getTapPosition());
        assertNotEquals(load.getTerminal().getP(), load.getP0());
        assertNotEquals(load.getTerminal().getQ(), load.getQ0());
        assertNotEquals(-generator.getTerminal().getP(), generator.getTargetP());
        assertNotEquals(-generator.getTerminal().getQ(), generator.getLocalTargetQ());
        assertNotEquals(generator.getTerminal().getBusBreakerView().getBus().getV(), generator.getLocalTargetV());

        Networks.applySolvedValues(network);
        assertEquals(shuntCompensator.getSolvedSectionCount(), shuntCompensator.getSectionCount());
        assertEquals(twt.getPhaseTapChanger().getSolvedTapPosition(), twt.getPhaseTapChanger().getTapPosition());
        assertEquals(twt.getRatioTapChanger().getSolvedTapPosition(), twt.getRatioTapChanger().getTapPosition());
        assertEquals(load.getTerminal().getP(), load.getP0());
        assertEquals(load.getTerminal().getQ(), load.getQ0());
        assertEquals(-generator.getTerminal().getP(), generator.getTargetP());
        assertEquals(-generator.getTerminal().getQ(), generator.getLocalTargetQ());
        assertEquals(generator.getTerminal().getBusBreakerView().getBus().getV(), generator.getLocalTargetV());
    }

    @Test
    public void applySolvedValuesBattery() {
        Network network = BatteryNetworkFactory.create();
        Battery battery = network.getBattery("BAT");
        assertNotEquals(battery.getTerminal().getP(), battery.getTargetP());
        assertNotEquals(battery.getTerminal().getQ(), battery.getLocalTargetQ());

        Networks.applySolvedValues(network);
        assertEquals(-battery.getTerminal().getP(), battery.getTargetP());
        assertEquals(-battery.getTerminal().getQ(), battery.getLocalTargetQ());
    }

    @Test
    public void applySolvedValuesBoundaryLine() {
        Network network = BoundaryLineNetworkFactory.createWithGeneration();
        BoundaryLine dl = network.getBoundaryLine("BL");
        dl.getTerminal().setP(441).setQ(30);
        dl.getTerminal().getBusView().getBus().setV(100);
        assertNotEquals(-dl.getTerminal().getP(), dl.getGeneration().getTargetP());
        assertNotEquals(dl.getTerminal().getBusView().getBus().getV(), dl.getGeneration().getLocalTargetV());

        Networks.applySolvedValues(network);
        assertEquals(-dl.getTerminal().getP(), dl.getGeneration().getTargetP());
        assertEquals(dl.getTerminal().getBusView().getBus().getV(), dl.getGeneration().getLocalTargetV());

        dl.getGeneration().setLocalTargetQ(35);
        dl.getGeneration().removeVoltageRegulation();
        assertNotEquals(-dl.getTerminal().getQ(), dl.getGeneration().getLocalTargetQ());

        Networks.applySolvedValues(network);
        assertEquals(-dl.getTerminal().getQ(), dl.getGeneration().getLocalTargetQ());
    }

    @Test
    public void unsetSolvedValues() {
        Network network = EurostagTutorialExample1Factory.createWithLFResults();
        Networks.unsetSolvedValues(network);

        Line line = network.getLine("NHV1_NHV2_1");
        assertEquals(Double.NaN, line.getTerminal1().getP());
        assertEquals(Double.NaN, line.getTerminal2().getP());
        assertEquals(Double.NaN, line.getTerminal1().getQ());
        assertEquals(Double.NaN, line.getTerminal2().getQ());

        Bus bus = network.getBusView().getBus("VLHV1_0");
        assertEquals(Double.NaN, bus.getV());
        assertEquals(Double.NaN, bus.getAngle());

        TwoWindingsTransformer twt = network.getTwoWindingsTransformer("NHV2_NLOAD");
        assertNull(twt.getRatioTapChanger().getSolvedTapPosition());
    }

    @Test
    public void unsetSolvedValuesOfNodeBreakerNetwork() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        BusbarSection busbarSection = network.getBusbarSection("S1VL1_BBS");
        assertFalse(Double.isNaN(busbarSection.getV()));

        Networks.unsetSolvedValues(network);

        assertEquals(Double.NaN, busbarSection.getV());
        assertEquals(Double.NaN, busbarSection.getAngle());

        Line line = network.getLine("LINE_S2S3");
        assertEquals(Double.NaN, line.getTerminal1().getP());
        assertEquals(Double.NaN, line.getTerminal2().getP());
        assertEquals(Double.NaN, line.getTerminal1().getQ());
        assertEquals(Double.NaN, line.getTerminal2().getQ());

        Load load = network.getLoad("LD1");
        assertEquals(Double.NaN, load.getTerminal().getP());
        assertEquals(Double.NaN, load.getTerminal().getQ());
    }

    @Test
    public void unsetSolvedValuesOfIsolatedBusbarSection() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        BusbarSection busbarSection = network.getVoltageLevel("S1VL1").getNodeBreakerView().newBusbarSection()
                .setId("ISOLATED_BBS")
                .setNode(100)
                .add();
        // no switch connects the busbar section, so it has a bus in the bus/breaker view only
        assertNull(busbarSection.getTerminal().getBusView().getBus());
        busbarSection.getTerminal().getBusBreakerView().getBus().setV(225).setAngle(2);
        assertEquals(225, busbarSection.getV());
        assertEquals(2, busbarSection.getAngle());

        Networks.unsetSolvedValues(network);

        assertEquals(Double.NaN, busbarSection.getV());
        assertEquals(Double.NaN, busbarSection.getAngle());
    }

    @Test
    public void unsetSolvedValuesOfIsolatedBus() {
        Network network = EurostagTutorialExample1Factory.createWithLFResults();
        VoltageLevel voltageLevel = network.getVoltageLevel("VLGEN");
        Bus bus = voltageLevel.getBusBreakerView().newBus()
                .setId("ISOLATED_BUS")
                .add();
        bus.setV(24).setAngle(2);
        // no equipment is connected to the bus, so the bus view has no bus for it
        assertNull(voltageLevel.getBusView().getMergedBus("ISOLATED_BUS"));

        Networks.unsetSolvedValues(network);

        assertEquals(Double.NaN, bus.getV());
        assertEquals(Double.NaN, bus.getAngle());
    }

    @Test
    public void unsetDcSolvedValues() {
        Network network = DcDetailedNetworkFactory.createLccMonopoleGroundReturn();

        DcLine line = network.getDcLine("dcLine1");
        line.getDcTerminal1().setP(10);
        line.getDcTerminal1().setI(20);
        LineCommutatedConverter lcc = network.getLineCommutatedConverter("LccFr");
        lcc.getDcTerminal1().setP(30);
        lcc.getTerminal1().setP(40);
        network.getDcBus("dcNodeFrPos_dcBus").setV(100);

        Networks.unsetSolvedValues(network);
        assertEquals(Double.NaN, line.getDcTerminal1().getP());
        assertEquals(Double.NaN, line.getDcTerminal1().getI());
        assertEquals(Double.NaN, lcc.getDcTerminal1().getP());
        assertEquals(Double.NaN, lcc.getTerminal1().getP());
        assertEquals(Double.NaN, network.getDcBus("dcNodeFrPos_dcBus").getV());
    }

}
