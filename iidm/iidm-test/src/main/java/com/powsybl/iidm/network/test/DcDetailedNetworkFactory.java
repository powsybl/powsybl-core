/**
 * Copyright (c) 2025, Coreso SA (https://www.coreso.eu/) and TSCNET Services GmbH (https://www.tscnet.eu/)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network.test;

import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.regulation.RegulationMode;

import java.util.*;

/**
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public final class DcDetailedNetworkFactory {

    public static final String X_NODE_DC_1_FR = "xNodeDc1fr";
    public static final String X_NODE_DC_2_FR = "xNodeDc2fr";
    public static final String X_NODE_DC_1_GB = "xNodeDc1gb";
    public static final String X_NODE_DC_2_GB = "xNodeDc2gb";
    public static final String DC_NODE_FR_POS = "dcNodeFrPos";
    public static final String DC_NODE_FR_NEG = "dcNodeFrNeg";
    public static final String DC_NODE_FR_MID = "dcNodeFrMid"; // middle polarity
    public static final String DC_NODE_GB_POS = "dcNodeGbPos";
    public static final String DC_NODE_GB_NEG = "dcNodeGbNeg";
    public static final String DC_NODE_GB_MID = "dcNodeGbMid"; // middle polarity
    public static final String DC_GROUND_FR = "dcGroundFr";
    public static final String DC_GROUND_GB = "dcGroundGb";
    public static final String SUFFIX_NONE = "";
    public static final String SUFFIX_1 = "-1";
    public static final String SUFFIX_2 = "-2";
    public static final String SUFFIX_400 = "-400";
    public static final String SUFFIX_400_I = "-400-I";
    public static final String SUFFIX_150 = "-150";
    public static final String SUFFIX_150_1 = SUFFIX_150 + SUFFIX_1;
    public static final String SUFFIX_150_2 = SUFFIX_150 + SUFFIX_2;
    public static final String DC_NODE_POS_A1 = "dcNodePosA1";
    public static final String DC_NODE_POS_A2 = "dcNodePosA2";
    public static final String DC_NODE_POS_B1 = "dcNodePosB1";
    public static final String DC_NODE_POS_B2 = "dcNodePosB2";
    public static final String DC_NODE_NEG_A1 = "dcNodeNegA1";
    public static final String DC_NODE_NEG_A2 = "dcNodeNegA2";
    public static final String DC_NODE_NEG_B1 = "dcNodeNegB1";
    public static final String DC_NODE_NEG_B2 = "dcNodeNegB2";
    public static final String DC_LINE1 = "dcLine1";
    public static final String DC_LINE2 = "dcLine2";

    private DcDetailedNetworkFactory() {
    }

    public static String getVoltageLevelId(Country country, String xNode, String suffix) {
        return getId("VLDC-", country, xNode, suffix);
    }

    public static String getBusId(Country country, String xNode, String suffix) {
        return getId("BUSDC-", country, xNode, suffix);
    }

    public static String getTransformerId(Country country, String xNode, String suffix) {
        return getId("TRDC-", country, xNode, suffix);
    }

    public static String getLineId(Country country, String xNode, String suffix) {
        return getId("LINEDC-", country, xNode, suffix);
    }

    private static String getId(String type, Country country, String xNode, String suffix) {
        return type + country.name() + "-" + xNode + suffix;
    }

    /**
     * Creates a simple one bus AC (sub)network with boundary lines.
     * <br/>
     * Example with FR and one xNode where FR exports 200 MW:
     * <pre>
     *     var net = createSimpleAcNetworkWithBoundaryLines(networkFactory, Country.FR, Map.of("xNode1", 200.));
     * </pre>
     *
     * <pre>
     *  targetP = 2000 MW / maxP = 4000 MW
     *  GEN-FR
     *    |
     *  (BUS-FR)-----(DLAC-FR-xNode1)  P0 = 200 MW
     *    |
     *  LOAD-FR
     *  P0 = 2000 MW - 200 MW = 1800 MW
     * </pre>
     */
    private static Network createSimpleAcNetworkWithBoundaryLines(NetworkFactory networkFactory, Country country, Map<String, Double> xNodes) {
        Objects.requireNonNull(networkFactory);
        Network network = networkFactory.createNetwork(country.name(), "test");
        Substation s = network.newSubstation()
                .setId("S-" + country.name())
                .setCountry(country)
                .add();
        VoltageLevel vl = s.newVoltageLevel()
                .setId("VL-" + country.name())
                .setNominalV(400.0)
                .setLowVoltageLimit(380.0)
                .setHighVoltageLimit(420.0)
                .setTopologyKind(TopologyKind.BUS_BREAKER)
                .add();
        Bus b = vl.getBusBreakerView().newBus()
                .setId("BUS-" + country.name())
                .add();
        vl.newGenerator()
                .setId("GEN-" + country.name())
                .setMinP(0.0)
                .setMaxP(4000.0)
                .newVoltageRegulation().withMode(RegulationMode.VOLTAGE).add()
                .setLocalTargetV(400.0)
                .setTargetP(2000.0)
                .setLocalTargetQ(0.0)
                .setBus(b.getId())
                .add();
        Load load = vl.newLoad()
                .setId("LOAD-" + country.name())
                .setP0(2000.0)
                .setQ0(0.0)
                .setBus(b.getId())
                .add();
        new TreeMap<>(xNodes).forEach((xNode, v) -> {
            load.setP0(load.getP0() - v);
            vl.newBoundaryLine()
                    .setId("DLAC-" + country.name() + "-" + xNode)
                    .setBus(b.getId())
                    .setR(0.3)
                    .setX(3.0)
                    .setB(0.0)
                    .setG(0.0)
                    .setP0(v)
                    .setQ0(0.0)
                    .setPairingKey(xNode)
                    .add();
        });
        return network;
    }

    enum Mode {
        ONE_T2WT,
        TWO_T2WT,
        T3WT
    }

    private static void addDcAcElements(Network network, Country country, String xNode, double exchange, Mode mode) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(country);
        Objects.requireNonNull(xNode);
        Objects.requireNonNull(mode);
        Substation s = network.newSubstation()
                .setId("SDC-" + country.name() + "-" + xNode)
                .add();
        VoltageLevel vldc400 = s.newVoltageLevel()
                .setId(getVoltageLevelId(country, xNode, SUFFIX_400))
                .setNominalV(400.0)
                .setLowVoltageLimit(380.0)
                .setHighVoltageLimit(420.0)
                .setTopologyKind(TopologyKind.BUS_BREAKER)
                .add();
        Bus bDc400 = vldc400.getBusBreakerView().newBus()
                .setId(getBusId(country, xNode, SUFFIX_400))
                .add();
        vldc400.newBoundaryLine()
                .setId("DLDC-" + country.name() + "-" + xNode)
                .setBus(bDc400.getId())
                .setR(0.3)
                .setX(3.0)
                .setB(0.0)
                .setG(0.0)
                .setP0(exchange)
                .setQ0(0.0)
                .setPairingKey(xNode)
                .add();
        VoltageLevel vldc150 = s.newVoltageLevel()
                .setId(getVoltageLevelId(country, xNode, SUFFIX_150))
                .setNominalV(150.0)
                .setLowVoltageLimit(120.0)
                .setHighVoltageLimit(180.0)
                .setTopologyKind(TopologyKind.BUS_BREAKER)
                .add();
        if (mode == Mode.ONE_T2WT) {
            Bus bDc1501 = vldc150.getBusBreakerView().newBus()
                    .setId(getBusId(country, xNode, SUFFIX_150))
                    .add();
            s.newTwoWindingsTransformer()
                    .setId(getTransformerId(country, xNode, SUFFIX_NONE))
                    .setVoltageLevel1(vldc400.getId())
                    .setBus1(bDc400.getId())
                    .setConnectableBus1(bDc400.getId())
                    .setRatedU1(400.0)
                    .setVoltageLevel2(vldc150.getId())
                    .setBus2(bDc1501.getId())
                    .setConnectableBus2(bDc1501.getId())
                    .setRatedU2(150)
                    .setR(0.1)
                    .setX(5.0)
                    .setG(0.0)
                    .setB(0.0)
                    .add();
        } else if (mode == Mode.TWO_T2WT) {
            Bus bDc1501 = vldc150.getBusBreakerView().newBus()
                    .setId(getBusId(country, xNode, SUFFIX_150_1))
                    .add();
            Bus bDc1502 = vldc150.getBusBreakerView().newBus()
                    .setId(getBusId(country, xNode, SUFFIX_150_2))
                    .add();
            Bus bDc400i = vldc400.getBusBreakerView().newBus()
                    .setId(getBusId(country, xNode, SUFFIX_400_I))
                    .add();
            network.newLine()
                    .setId(getLineId(country, xNode, SUFFIX_400_I))
                    .setVoltageLevel1(vldc400.getId())
                    .setBus1(bDc400.getId())
                    .setConnectableBus1(bDc400.getId())
                    .setVoltageLevel2(vldc400.getId())
                    .setBus2(bDc400i.getId())
                    .setConnectableBus2(bDc400i.getId())
                    .setR(0.3)
                    .setX(3.0)
                    .setG1(0.0)
                    .setB1(0.0)
                    .setG2(0.0)
                    .setB2(0.0)
                    .add();
            s.newTwoWindingsTransformer()
                    .setId(getTransformerId(country, xNode, SUFFIX_1))
                    .setVoltageLevel1(vldc400.getId())
                    .setBus1(bDc400i.getId())
                    .setConnectableBus1(bDc400i.getId())
                    .setRatedU1(400.0)
                    .setVoltageLevel2(vldc150.getId())
                    .setBus2(bDc1501.getId())
                    .setConnectableBus2(bDc1501.getId())
                    .setRatedU2(150)
                    .setR(0.1)
                    .setX(5.0)
                    .setG(0.0)
                    .setB(0.0)
                    .add();
            s.newTwoWindingsTransformer()
                    .setId(getTransformerId(country, xNode, SUFFIX_2))
                    .setVoltageLevel1(vldc400.getId())
                    .setBus1(bDc400i.getId())
                    .setConnectableBus1(bDc400i.getId())
                    .setRatedU1(400.0)
                    .setVoltageLevel2(vldc150.getId())
                    .setBus2(bDc1502.getId())
                    .setConnectableBus2(bDc1502.getId())
                    .setRatedU2(150)
                    .setR(0.1)
                    .setX(5.0)
                    .setG(0.0)
                    .setB(0.0)
                    .add();

        } else if (mode == Mode.T3WT) {
            Bus bDc1501 = vldc150.getBusBreakerView().newBus()
                    .setId(getBusId(country, xNode, SUFFIX_150_1))
                    .add();
            Bus bDc1502 = vldc150.getBusBreakerView().newBus()
                    .setId(getBusId(country, xNode, SUFFIX_150_2))
                    .add();
            s.newThreeWindingsTransformer()
                    .setId(getTransformerId(country, xNode, SUFFIX_NONE))
                    .setRatedU0(400.0)
                    .newLeg1()
                    .setR(0.1)
                    .setX(0.0)
                    .setG(0.0)
                    .setB(0.0)
                    .setRatedU(400.0)
                    .setVoltageLevel(vldc400.getId())
                    .setBus(bDc400.getId())
                    .add()
                    .newLeg2()
                    .setR(0.1)
                    .setX(5.0)
                    .setG(0.0)
                    .setB(0.0)
                    .setRatedU(150.0)
                    .setVoltageLevel(vldc150.getId())
                    .setBus(bDc1501.getId())
                    .add()
                    .newLeg3()
                    .setR(0.1)
                    .setX(5.0)
                    .setG(0.0)
                    .setB(0.0)
                    .setRatedU(150.0)
                    .setVoltageLevel(vldc150.getId())
                    .setBus(bDc1502.getId())
                    .add()
                    .add();
        }
    }

    private static Network createLccMonopoleBase(NetworkFactory networkFactory, String dcNetworkId) {
        Objects.requireNonNull(networkFactory);
        Objects.requireNonNull(dcNetworkId);

        Network dcNetwork = networkFactory.createNetwork(dcNetworkId, "test");
        Network fr = createSimpleAcNetworkWithBoundaryLines(networkFactory, Country.FR, Map.of(X_NODE_DC_1_FR, 200.));
        Network gb = createSimpleAcNetworkWithBoundaryLines(networkFactory, Country.GB, Map.of(X_NODE_DC_1_GB, -200.));
        addDcAcElements(dcNetwork, Country.FR, X_NODE_DC_1_FR, -200., Mode.TWO_T2WT);
        addDcAcElements(dcNetwork, Country.GB, X_NODE_DC_1_GB, 200., Mode.T3WT);

        DcNode dcNodeFrPos = dcNetwork.newDcNode()
                .setId(DC_NODE_FR_POS)
                .setNominalV(500.)
                .add();
        DcNode dcNodeFrNeg = dcNetwork.newDcNode()
                .setId(DC_NODE_FR_NEG)
                .setNominalV(1.)
                .add();
        DcNode dcNodeGbPos = dcNetwork.newDcNode()
                .setId(DC_NODE_GB_POS)
                .setNominalV(500.)
                .add();
        DcNode dcNodeGbNeg = dcNetwork.newDcNode()
                .setId(DC_NODE_GB_NEG)
                .setNominalV(1.)
                .add();
        dcNetwork.newDcGround()
                .setId(DC_GROUND_FR)
                .setDcNode(dcNodeFrNeg.getId())
                .setConnected(true)
                .setR(0.0)
                .add();
        dcNetwork.newDcGround()
                .setId(DC_GROUND_GB)
                .setDcNode(dcNodeGbNeg.getId())
                .setConnected(true)
                .setR(0.0)
                .add();
        dcNetwork.newDcLine()
                .setId(DC_LINE1)
                .setDcNode1(dcNodeFrPos.getId())
                .setConnected1(true)
                .setDcNode2(dcNodeGbPos.getId())
                .setConnected2(true)
                .setR(5.0)
                .add();
        dcNetwork.getVoltageLevel(getVoltageLevelId(Country.FR, X_NODE_DC_1_FR, SUFFIX_150)).newLineCommutatedConverter()
                .setId("LccFr")
                .setBus1(getBusId(Country.FR, X_NODE_DC_1_FR, SUFFIX_150_1))
                .setBus2(getBusId(Country.FR, X_NODE_DC_1_FR, SUFFIX_150_2))
                .setDcNode1(dcNodeFrNeg.getId())
                .setDcNode2(dcNodeFrPos.getId())
                .setControlMode(AcDcConverter.ControlMode.V_DC)
                .setPccTerminal(dcNetwork.getLine(getLineId(Country.FR, X_NODE_DC_1_FR, SUFFIX_400_I)).getTerminal1())
                .setTargetVdc(500.)
                .setTargetP(200.)
                .add();
        dcNetwork.getVoltageLevel(getVoltageLevelId(Country.GB, X_NODE_DC_1_GB, SUFFIX_150)).newLineCommutatedConverter()
                .setId("LccGb")
                .setBus1(getBusId(Country.GB, X_NODE_DC_1_GB, SUFFIX_150_1))
                .setBus2(getBusId(Country.GB, X_NODE_DC_1_GB, SUFFIX_150_2))
                .setDcNode1(dcNodeGbNeg.getId())
                .setDcNode2(dcNodeGbPos.getId())
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setPccTerminal(dcNetwork.getThreeWindingsTransformer(getTransformerId(Country.GB, X_NODE_DC_1_GB, SUFFIX_NONE)).getLeg1().getTerminal())
                .setTargetVdc(500.)
                .setTargetP(-200.)
                .add();
        return Network.merge(dcNetwork, fr, gb);
    }

    public static Network createLccMonopoleGroundReturn() {
        return createLccMonopoleGroundReturn(NetworkFactory.findDefault());
    }

    public static Network createLccMonopoleGroundReturn(NetworkFactory networkFactory) {
        return createLccMonopoleBase(networkFactory, "LccMonopoleGroundReturn");
    }

    public static Network createLccMonopoleMetallicReturn() {
        return createLccMonopoleMetallicReturn(NetworkFactory.findDefault());
    }

    public static Network createLccMonopoleMetallicReturn(NetworkFactory networkFactory) {
        Network network = createLccMonopoleBase(networkFactory, "LccMonopoleMetallicReturn");
        network.getDcGround(DC_GROUND_GB).getDcTerminal().setConnected(false);
        network.getSubnetwork("LccMonopoleMetallicReturn")
                .newDcLine()
                .setId(DC_LINE2)
                .setDcNode1(DC_NODE_FR_NEG)
                .setConnected1(true)
                .setDcNode2(DC_NODE_GB_NEG)
                .setConnected2(true)
                .setR(5.0)
                .add();
        return network;
    }

    public static Network createLccBipoleGroundReturn() {
        return createLccBipoleGroundReturn(NetworkFactory.findDefault());
    }

    public static Network createLccBipoleGroundReturn(NetworkFactory networkFactory) {
        return createLccBipoleBase(networkFactory, "LccBipoleGroundReturn");
    }

    public static Network createLccBipoleGroundReturnNegativePoleOutage() {
        return createLccBipoleGroundReturnNegativePoleOutage(NetworkFactory.findDefault());
    }

    public static Network createLccBipoleGroundReturnNegativePoleOutage(NetworkFactory networkFactory) {
        Network network = createLccBipoleBase(networkFactory, "LccBipoleGroundReturnNegativePoleOutage");

        // disconnect converters on negative polarity
        LineCommutatedConverter lccFrNeg = network.getLineCommutatedConverter("LccFrNeg");
        lccFrNeg.getDcTerminals().forEach(t -> t.setConnected(false));
        lccFrNeg.getTerminals().forEach(Terminal::disconnect);
        LineCommutatedConverter lccGbNeg = network.getLineCommutatedConverter("LccGbNeg");
        lccGbNeg.getDcTerminals().forEach(t -> t.setConnected(false));
        lccGbNeg.getTerminals().forEach(Terminal::disconnect);

        // close bypass switches
        network.getDcSwitch("dcSwitchFrNegBypass").setOpen(false);
        network.getDcSwitch("dcSwitchGbNegBypass").setOpen(false);

        return network;
    }

    public static Network createLccBipoleGroundReturnWithDcLineSegments() {
        return createLccBipoleGroundReturnWithDcLineSegments(NetworkFactory.findDefault());
    }

    public static Network createLccBipoleGroundReturnWithDcLineSegments(NetworkFactory networkFactory) {
        //
        // Each pole looks like this, two lines in parallel with multiple segments
        // to model e.g. overhead/underground/submarine portions.
        // Here showing only one pole:
        //
        //   FR                       2 ohm             4 ohm              2 ohm                      GB
        // converter -- switchA -- dcLine segment -- dcLine segment -- dcLine segment -- switchA -- converter
        //           \                                                                           /
        //            - switchB -- dcLine segment -- dcLine segment -- dcLine segment -- switchB
        //                            2 ohm             4 ohm              2 ohm
        //
        // when everything connected equivalent to one 5 ohm DcLine

        Network network = createLccBipoleBase(networkFactory, "LccBipoleGroundReturnWithDcLineSegments");
        Network dcNetwork = network.getSubnetwork("LccBipoleGroundReturnWithDcLineSegments");

        // remove exiting dcLines
        dcNetwork.getDcLine(DC_LINE1).remove();
        dcNetwork.getDcLine(DC_LINE2).remove();

        // add extra DcNodes
        List.of(DC_NODE_FR_POS + "A", DC_NODE_FR_POS + "B", DC_NODE_FR_NEG + "A", DC_NODE_FR_NEG + "B",
                DC_NODE_GB_POS + "A", DC_NODE_GB_POS + "B", DC_NODE_GB_NEG + "A", DC_NODE_GB_NEG + "B",
                DC_NODE_POS_A1, DC_NODE_POS_A2, DC_NODE_POS_B1, DC_NODE_POS_B2,
                DC_NODE_NEG_A1, DC_NODE_NEG_A2, DC_NODE_NEG_B1, DC_NODE_NEG_B2).forEach(dcNodeId -> dcNetwork.newDcNode()
                        .setId(dcNodeId)
                        .setNominalV(500.)
                        .add());
        // add DC switches
        dcNetwork.newDcSwitch()
                .setId("dcSwitchFrPosA")
                .setOpen(false)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(DC_NODE_FR_POS)
                .setDcNode2(DC_NODE_FR_POS + "A")
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitchFrPosB")
                .setOpen(false)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(DC_NODE_FR_POS)
                .setDcNode2(DC_NODE_FR_POS + "B")
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitchFrNegA")
                .setOpen(false)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(DC_NODE_FR_NEG)
                .setDcNode2(DC_NODE_FR_NEG + "A")
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitchFrNegB")
                .setOpen(false)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(DC_NODE_FR_NEG)
                .setDcNode2(DC_NODE_FR_NEG + "B")
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitchGbPosA")
                .setOpen(false)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(DC_NODE_GB_POS)
                .setDcNode2(DC_NODE_GB_POS + "A")
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitchGbPosB")
                .setOpen(false)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(DC_NODE_GB_POS)
                .setDcNode2(DC_NODE_GB_POS + "B")
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitchGbNegA")
                .setOpen(false)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(DC_NODE_GB_NEG)
                .setDcNode2(DC_NODE_GB_NEG + "A")
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitchGbNegB")
                .setOpen(false)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(DC_NODE_GB_NEG)
                .setDcNode2(DC_NODE_GB_NEG + "B")
                .add();

        // add DcLine Segments
        dcNetwork.newDcLine()
                .setId("dcLineSegmentFrPosA")
                .setR(2.)
                .setDcNode1(DC_NODE_FR_POS + "A")
                .setDcNode2(DC_NODE_POS_A1)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentPosA")
                .setR(4.)
                .setDcNode1(DC_NODE_POS_A1)
                .setDcNode2(DC_NODE_POS_A2)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentGbPosA")
                .setR(2.)
                .setDcNode1(DC_NODE_POS_A2)
                .setDcNode2(DC_NODE_GB_POS + "A")
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentFrPosB")
                .setR(2.)
                .setDcNode1(DC_NODE_FR_POS + "B")
                .setDcNode2(DC_NODE_POS_B1)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentPosB")
                .setR(4.)
                .setDcNode1(DC_NODE_POS_B1)
                .setDcNode2(DC_NODE_POS_B2)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentGbPosB")
                .setR(2.)
                .setDcNode1(DC_NODE_POS_B2)
                .setDcNode2(DC_NODE_GB_POS + "B")
                .add();

        dcNetwork.newDcLine()
                .setId("dcLineSegmentFrNegA")
                .setR(2.)
                .setDcNode1(DC_NODE_FR_NEG + "A")
                .setDcNode2(DC_NODE_NEG_A1)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentNegA")
                .setR(4.)
                .setDcNode1(DC_NODE_NEG_A1)
                .setDcNode2(DC_NODE_NEG_A2)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentGbNegA")
                .setR(2.)
                .setDcNode1(DC_NODE_NEG_A2)
                .setDcNode2(DC_NODE_GB_NEG + "A")
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentFrNegB")
                .setR(2.)
                .setDcNode1(DC_NODE_FR_NEG + "B")
                .setDcNode2(DC_NODE_NEG_B1)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentNegB")
                .setR(4.)
                .setDcNode1(DC_NODE_NEG_B1)
                .setDcNode2(DC_NODE_NEG_B2)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineSegmentGbNegB")
                .setR(2.)
                .setDcNode1(DC_NODE_NEG_B2)
                .setDcNode2(DC_NODE_GB_NEG + "B")
                .add();

        return network;
    }

    private static Network createLccBipoleBase(NetworkFactory networkFactory, String dcNetworkId) {
        Objects.requireNonNull(networkFactory);
        Objects.requireNonNull(dcNetworkId);

        Network dcNetwork = networkFactory.createNetwork(dcNetworkId, "test");
        Network fr = createSimpleAcNetworkWithBoundaryLines(networkFactory, Country.FR, Map.of(X_NODE_DC_1_FR, 200., X_NODE_DC_2_FR, 200.));
        Network gb = createSimpleAcNetworkWithBoundaryLines(networkFactory, Country.GB, Map.of(X_NODE_DC_1_GB, -200., X_NODE_DC_2_GB, -200.));
        addDcAcElements(dcNetwork, Country.FR, X_NODE_DC_1_FR, -200., Mode.TWO_T2WT);
        addDcAcElements(dcNetwork, Country.FR, X_NODE_DC_2_FR, -200., Mode.TWO_T2WT);
        addDcAcElements(dcNetwork, Country.GB, X_NODE_DC_1_GB, 200., Mode.T3WT);
        addDcAcElements(dcNetwork, Country.GB, X_NODE_DC_2_GB, 200., Mode.T3WT);

        DcNode dcNodeFrPos = dcNetwork.newDcNode()
                .setId(DC_NODE_FR_POS)
                .setNominalV(500.)
                .add();
        DcNode dcNodeFrNeg = dcNetwork.newDcNode()
                .setId(DC_NODE_FR_NEG)
                .setNominalV(500.)
                .add();
        DcNode dcNodeFrMid = dcNetwork.newDcNode()
                .setId(DC_NODE_FR_MID)
                .setNominalV(1.)
                .add();

        DcNode dcNodeGbPos = dcNetwork.newDcNode()
                .setId(DC_NODE_GB_POS)
                .setNominalV(500.)
                .add();
        DcNode dcNodeGbNeg = dcNetwork.newDcNode()
                .setId(DC_NODE_GB_NEG)
                .setNominalV(500.)
                .add();
        DcNode dcNodeGbMid = dcNetwork.newDcNode()
                .setId(DC_NODE_GB_MID)
                .setNominalV(1.)
                .add();

        dcNetwork.newDcGround()
                .setId(DC_GROUND_FR)
                .setDcNode(dcNodeFrMid.getId())
                .setConnected(true)
                .setR(0.0)
                .add();
        dcNetwork.newDcGround()
                .setId(DC_GROUND_GB)
                .setDcNode(dcNodeGbMid.getId())
                .setConnected(false)
                .setR(0.0)
                .add();

        dcNetwork.newDcSwitch()
                .setId("dcSwitchFrPosBypass")
                .setOpen(true)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(dcNodeFrPos.getId())
                .setDcNode2(dcNodeFrMid.getId())
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitchFrNegBypass")
                .setOpen(true)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(dcNodeFrNeg.getId())
                .setDcNode2(dcNodeFrMid.getId())
                .add();

        dcNetwork.newDcSwitch()
                .setId("dcSwitchGbPosBypass")
                .setOpen(true)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(dcNodeGbPos.getId())
                .setDcNode2(dcNodeGbMid.getId())
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitchGbNegBypass")
                .setOpen(true)
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setDcNode1(dcNodeGbNeg.getId())
                .setDcNode2(dcNodeGbMid.getId())
                .add();

        dcNetwork.newDcLine()
                .setId(DC_LINE1)
                .setDcNode1(dcNodeFrPos.getId())
                .setConnected1(true)
                .setDcNode2(dcNodeGbPos.getId())
                .setConnected2(true)
                .setR(5.0)
                .add();
        dcNetwork.newDcLine()
                .setId(DC_LINE2)
                .setDcNode1(dcNodeFrNeg.getId())
                .setConnected1(true)
                .setDcNode2(dcNodeGbNeg.getId())
                .setConnected2(true)
                .setR(5.0)
                .add();
        dcNetwork.getVoltageLevel(getVoltageLevelId(Country.FR, X_NODE_DC_1_FR, SUFFIX_150)).newLineCommutatedConverter()
                .setId("LccFrPos")
                .setBus1(getBusId(Country.FR, X_NODE_DC_1_FR, SUFFIX_150_1))
                .setBus2(getBusId(Country.FR, X_NODE_DC_1_FR, SUFFIX_150_2))
                .setDcNode1(dcNodeFrMid.getId())
                .setDcNode2(dcNodeFrPos.getId())
                .setControlMode(AcDcConverter.ControlMode.V_DC)
                .setPccTerminal(dcNetwork.getLine(getLineId(Country.FR, X_NODE_DC_1_FR, SUFFIX_400_I)).getTerminal1())
                .setTargetVdc(500.)
                .setTargetP(200.)
                .add();
        dcNetwork.getVoltageLevel(getVoltageLevelId(Country.FR, X_NODE_DC_2_FR, SUFFIX_150)).newLineCommutatedConverter()
                .setId("LccFrNeg")
                .setBus1(getBusId(Country.FR, X_NODE_DC_2_FR, SUFFIX_150_1))
                .setBus2(getBusId(Country.FR, X_NODE_DC_2_FR, SUFFIX_150_2))
                .setDcNode1(dcNodeFrNeg.getId())
                .setDcNode2(dcNodeFrMid.getId())
                .setControlMode(AcDcConverter.ControlMode.V_DC)
                .setPccTerminal(dcNetwork.getLine(getLineId(Country.FR, X_NODE_DC_2_FR, SUFFIX_400_I)).getTerminal1())
                .setTargetVdc(500.)
                .setTargetP(200.)
                .add();
        dcNetwork.getVoltageLevel(getVoltageLevelId(Country.GB, X_NODE_DC_1_GB, SUFFIX_150)).newLineCommutatedConverter()
                .setId("LccGbPos")
                .setBus1(getBusId(Country.GB, X_NODE_DC_1_GB, SUFFIX_150_1))
                .setBus2(getBusId(Country.GB, X_NODE_DC_1_GB, SUFFIX_150_2))
                .setDcNode1(dcNodeGbMid.getId())
                .setDcNode2(dcNodeGbPos.getId())
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setPccTerminal(dcNetwork.getThreeWindingsTransformer(getTransformerId(Country.GB, X_NODE_DC_1_GB, SUFFIX_NONE)).getLeg1().getTerminal())
                .setTargetVdc(500.)
                .setTargetP(-200.)
                .add();
        dcNetwork.getVoltageLevel(getVoltageLevelId(Country.GB, X_NODE_DC_2_GB, SUFFIX_150)).newLineCommutatedConverter()
                .setId("LccGbNeg")
                .setBus1(getBusId(Country.GB, X_NODE_DC_2_GB, SUFFIX_150_1))
                .setBus2(getBusId(Country.GB, X_NODE_DC_2_GB, SUFFIX_150_2))
                .setDcNode1(dcNodeGbNeg.getId())
                .setDcNode2(dcNodeGbMid.getId())
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setPccTerminal(dcNetwork.getThreeWindingsTransformer(getTransformerId(Country.GB, X_NODE_DC_2_GB, SUFFIX_NONE)).getLeg1().getTerminal())
                .setTargetVdc(500.)
                .setTargetP(-200.)
                .add();
        return Network.merge(dcNetwork, fr, gb);
    }

    private static Network createVscMonopoleBase(NetworkFactory networkFactory, String dcNetworkId) {
        Objects.requireNonNull(networkFactory);
        Objects.requireNonNull(dcNetworkId);

        Network dcNetwork = networkFactory.createNetwork(dcNetworkId, "test");
        Network fr = createSimpleAcNetworkWithBoundaryLines(networkFactory, Country.FR, Map.of(X_NODE_DC_1_FR, 200.));
        Network gb = createSimpleAcNetworkWithBoundaryLines(networkFactory, Country.GB, Map.of(X_NODE_DC_1_GB, -200.));
        addDcAcElements(dcNetwork, Country.FR, X_NODE_DC_1_FR, -200., Mode.ONE_T2WT);
        addDcAcElements(dcNetwork, Country.GB, X_NODE_DC_1_GB, 200., Mode.ONE_T2WT);

        DcNode dcNodeFrPos = dcNetwork.newDcNode()
                .setId(DC_NODE_FR_POS)
                .setNominalV(250.)
                .add();
        DcNode dcNodeFrNeg = dcNetwork.newDcNode()
                .setId(DC_NODE_FR_NEG)
                .setNominalV(250.)
                .add();
        DcNode dcNodeGbPos = dcNetwork.newDcNode()
                .setId(DC_NODE_GB_POS)
                .setNominalV(250.)
                .add();
        DcNode dcNodeGbNeg = dcNetwork.newDcNode()
                .setId(DC_NODE_GB_NEG)
                .setNominalV(250.)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLinePos")
                .setDcNode1(dcNodeFrPos.getId())
                .setDcNode2(dcNodeGbPos.getId())
                .setR(5.0)
                .add();
        dcNetwork.newDcLine()
                .setId("dcLineNeg")
                .setDcNode1(dcNodeFrNeg.getId())
                .setDcNode2(dcNodeGbNeg.getId())
                .setR(5.0)
                .add();
        Terminal frPccTerminal = dcNetwork.getTwoWindingsTransformer(getTransformerId(Country.FR, X_NODE_DC_1_FR, SUFFIX_NONE)).getTerminal1();
        dcNetwork.getVoltageLevel(getVoltageLevelId(Country.FR, X_NODE_DC_1_FR, SUFFIX_150)).newVoltageSourceConverter()
                .setId("VscFr")
                .setBus1(getBusId(Country.FR, X_NODE_DC_1_FR, SUFFIX_150))
                .setDcNode1(dcNodeFrNeg.getId())
                .setDcNode2(dcNodeFrPos.getId())
                .setControlMode(AcDcConverter.ControlMode.V_DC)
                .setPccTerminal(frPccTerminal)
                .setTargetVdc(500.)
                .setTargetP(200.)
                .setLocalTargetQ(0.0)
                .setLocalTargetV(400.)
                .add();
        Terminal gbPccTerminal = dcNetwork.getTwoWindingsTransformer(getTransformerId(Country.GB, X_NODE_DC_1_GB, SUFFIX_NONE)).getTerminal1();
        dcNetwork.getVoltageLevel(getVoltageLevelId(Country.GB, X_NODE_DC_1_GB, SUFFIX_150)).newVoltageSourceConverter()
                .setId("VscGb")
                .setBus1(getBusId(Country.GB, X_NODE_DC_1_GB, SUFFIX_150))
                .setDcNode1(dcNodeGbNeg.getId())
                .setDcNode2(dcNodeGbPos.getId())
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setPccTerminal(gbPccTerminal)
                .setTargetVdc(500.)
                .setTargetP(-200.)
                .setLocalTargetQ(0.0)
                .setLocalTargetV(400.)
                .add();
        return Network.merge(dcNetwork, fr, gb);
    }

    public static Network createVscSymmetricalMonopole() {
        return createVscSymmetricalMonopole(NetworkFactory.findDefault());
    }

    public static Network createVscSymmetricalMonopole(NetworkFactory networkFactory) {
        return createVscMonopoleBase(networkFactory, "VscSymmetricalMonopole");
    }

    public static Network createVscAsymmetricalMonopole() {
        return createVscAsymmetricalMonopole(NetworkFactory.findDefault());
    }

    public static Network createVscAsymmetricalMonopole(NetworkFactory networkFactory) {
        Network network = createVscMonopoleBase(networkFactory, "VscAsymmetricalMonopole");
        Network dcNetwork = network.getSubnetwork("VscAsymmetricalMonopole");
        dcNetwork.getDcLine("dcLineNeg").remove();
        dcNetwork.getDcNode(DC_NODE_FR_POS).setNominalV(500.);
        dcNetwork.getDcNode(DC_NODE_GB_POS).setNominalV(500.);
        dcNetwork.getDcNode(DC_NODE_FR_NEG).setNominalV(1.);
        dcNetwork.getDcNode(DC_NODE_GB_NEG).setNominalV(1.);
        dcNetwork.newDcGround()
                .setId(DC_GROUND_FR)
                .setDcNode(DC_NODE_FR_NEG)
                .setConnected(true)
                .setR(0.0)
                .add();
        dcNetwork.newDcGround()
                .setId(DC_GROUND_GB)
                .setDcNode(DC_NODE_GB_NEG)
                .setConnected(true)
                .setR(0.0)
                .add();
        return network;
    }

    /**
     * Factory for DC grid with 2 nodes connected by a DC switch.
     * @return DC network.
     */
    public static Network createSimple2NodesDcSwitch() {
        return createSimple2NodesDcSwitch(NetworkFactory.findDefault(), "Simple2NodesDcSwitch");
    }

    public static Network createSimple2NodesDcSwitch(NetworkFactory networkFactory, String dcNetworkId) {
        Network dcNetwork = networkFactory.createNetwork(dcNetworkId, "test");
        dcNetwork.newDcNode()
                .setId("dcNode1")
                .setNominalV(500.)
                .add();

        dcNetwork.newDcNode()
                .setId("dcNode2")
                .setNominalV(500.)
                .add();

        dcNetwork.newDcSwitch()
                .setId("dcSwitch")
                .setR(0.125)
                .setDcNode1("dcNode1")
                .setDcNode2("dcNode2")
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setOpen(false)
                .add();

        return dcNetwork;
    }

    /**
     * Factory for DC grid with 4 nodes: n1-n2 connected by a DcLine, n2-n3 by a DcSwitch, n3-n4 by a DcLine.
     * <pre>
     *  (n1) --[dcLine1]-- (n2) --[dcSwitch]-- (n3) --[dcLine2]-- (n4)
     * </pre>
     * @return DC network.
     */
    public static Network createSimple4NodesDcLinesSwitchLine() {
        return createSimple4NodesDcLinesSwitchLine(NetworkFactory.findDefault(), "Simple4NodesDcLinesSwitchLine");
    }

    public static Network createSimple4NodesDcLinesSwitchLine(NetworkFactory networkFactory, String dcNetworkId) {
        Network dcNetwork = networkFactory.createNetwork(dcNetworkId, "test");
        dcNetwork.newDcNode()
                .setId("n1")
                .setNominalV(500.)
                .add();
        dcNetwork.newDcNode()
                .setId("n2")
                .setNominalV(500.)
                .add();
        dcNetwork.newDcNode()
                .setId("n3")
                .setNominalV(500.)
                .add();
        dcNetwork.newDcNode()
                .setId("n4")
                .setNominalV(500.)
                .add();

        dcNetwork.newDcLine()
                .setId(DC_LINE1)
                .setDcNode1("n1")
                .setConnected1(true)
                .setDcNode2("n2")
                .setConnected2(true)
                .setR(5.0)
                .add();
        dcNetwork.newDcSwitch()
                .setId("dcSwitch")
                .setR(0.1)
                .setDcNode1("n2")
                .setDcNode2("n3")
                .setKind(DcSwitchKind.DISCONNECTOR)
                .setOpen(false)
                .add();
        dcNetwork.newDcLine()
                .setId(DC_LINE2)
                .setDcNode1("n3")
                .setConnected1(true)
                .setDcNode2("n4")
                .setConnected2(true)
                .setR(5.0)
                .add();

        return dcNetwork;
    }

    private static Network createMinimalNetworkWithTwoAcVoltageLevels(NetworkFactory networkFactory, String networkId) {
        Network network = networkFactory.createNetwork(networkId, "test");

        // Create substations and voltage levels
        Substation s1 = network.newSubstation().setId("S1").add();
        Substation s2 = network.newSubstation().setId("S2").add();

        VoltageLevel vl1 = s1.newVoltageLevel().setId("VL1").setTopologyKind(TopologyKind.NODE_BREAKER).setNominalV(400.0).add();
        VoltageLevel vl2 = s2.newVoltageLevel().setId("VL2").setTopologyKind(TopologyKind.NODE_BREAKER).setNominalV(400.0).add();

        vl1.getNodeBreakerView().newBusbarSection().setId("B1").setNode(0).add();
        vl2.getNodeBreakerView().newBusbarSection().setId("B2").setNode(0).add();

        // Create the generator, load and AC line
        vl1.newGenerator()
                .setId("G1")
                .setNode(1)
                .setMinP(0)
                .setMaxP(500)
                .setTargetP(200)
                .setLocalTargetV(400)
                .newVoltageRegulation()
                .withMode(RegulationMode.VOLTAGE)
                .withRegulating(true)
                .add()  // VoltageRegulationAdder
                .add();  // GeneratorAdder
        vl2.newLoad().setId("LD1").setNode(1).setP0(300).setQ0(50.0).add();

        network.newLine().setId("AC_LINE").setVoltageLevel1("VL1").setVoltageLevel2("VL2").setNode1(2).setNode2(2).setR(1.0).setX(15.0).add();

        return network;
    }

    /**
     * <pre>
     *           vsc1p - dn1p ----dl13p---- dn3p ----dl23p---- dn2p - vsc2p
     *           |    |                                              |    |
     *     b1 -- |    |- dn1r ----dl13r---- dn3r ----dl23r---- dn2r -|    | -- b2
     *           |    |                                              |    |
     *           vsc1n - dn1n ----dl13n---- dn3n ----dl23n---- dn2n - vsc2n
     * </pre>
     */
    public static Network createVscBipoleWithCentralNode() {
        return createVscBipoleWithCentralNode(NetworkFactory.findDefault(), "VscBipoleWithCentralNode");
    }

    public static Network createVscBipoleWithCentralNode(NetworkFactory networkFactory, String dcNetworkId) {
        Network acDcNetwork = createMinimalNetworkWithTwoAcVoltageLevels(networkFactory, dcNetworkId);
        VoltageLevel vl1 = acDcNetwork.getVoltageLevel("VL1");
        VoltageLevel vl2 = acDcNetwork.getVoltageLevel("VL2");

        // Create the DC network
        DcStation dcStation1 = acDcNetwork.newDcStation().setId("dc_station1").add();
        dcStation1.newDcNode().setId("dn1_pos").setNominalV(320).add();
        dcStation1.newDcNode().setId("dn1_neg").setNominalV(320).add();
        dcStation1.newDcNode().setId("dn1_neutral").setNominalV(320).add();

        DcStation dcStation2 = acDcNetwork.newDcStation().setId("dc_station2").add();
        dcStation2.newDcNode().setId("dn2_pos").setNominalV(320).add();
        dcStation2.newDcNode().setId("dn2_neg").setNominalV(320).add();
        dcStation2.newDcNode().setId("dn2_neutral").setNominalV(320).add();

        DcStation dcStation3 = acDcNetwork.newDcStation().setId("dc_station3").add();
        dcStation3.newDcNode().setId("dn3_pos").setNominalV(320).add();
        dcStation3.newDcNode().setId("dn3_neg").setNominalV(320).add();
        dcStation3.newDcNode().setId("dn3_neutral").setNominalV(320).add();

        acDcNetwork.newDcLine().setId("dl_pos_13").setDcNode1("dn1_pos").setDcNode2("dn3_pos").setR(1.0).add();
        acDcNetwork.newDcLine().setId("dl_neg_13").setDcNode1("dn1_neg").setDcNode2("dn3_neg").setR(1.0).add();
        acDcNetwork.newDcLine().setId("dl_neutral_13").setDcNode1("dn1_neutral").setDcNode2("dn3_neutral").setR(1.0).add();

        acDcNetwork.newDcLine().setId("dl_pos_23").setDcNode1("dn2_pos").setDcNode2("dn3_pos").setR(1.0).add();
        acDcNetwork.newDcLine().setId("dl_neg_23").setDcNode1("dn2_neg").setDcNode2("dn3_neg").setR(1.0).add();
        acDcNetwork.newDcLine().setId("dl_neutral_23").setDcNode1("dn2_neutral").setDcNode2("dn3_neutral").setR(1.0).add();

        acDcNetwork.newDcGround().setId("ground").setDcNode("dn3_neutral").add();

        vl1.newVoltageSourceConverter()
                .setId("vsc1_pos")
                .setNode1(3)
                .setDcNode1("dn1_pos")
                .setDcNode2("dn1_neutral")
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setTargetP(50)
                .setIdleLoss(0)
                .setSwitchingLoss(0)
                .setResistiveLoss(0)
                .setLocalTargetQ(0)
                .add();

        vl1.newVoltageSourceConverter()
                .setId("vsc1_neg")
                .setNode1(4)
                .setDcNode1("dn1_neg")
                .setDcNode2("dn1_neutral")
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setTargetP(50)
                .setIdleLoss(0)
                .setSwitchingLoss(0)
                .setResistiveLoss(0)
                .setLocalTargetQ(0)
                .add();

        vl2.newVoltageSourceConverter()
                .setId("vsc2_pos")
                .setNode1(3)
                .setDcNode1("dn2_pos")
                .setDcNode2("dn2_neutral")
                .setControlMode(AcDcConverter.ControlMode.V_DC)
                .setTargetVdc(320)
                .setIdleLoss(0)
                .setSwitchingLoss(0)
                .setResistiveLoss(0)
                .setLocalTargetQ(0)
                .add();

        vl2.newVoltageSourceConverter()
                .setId("vsc2_neg")
                .setNode1(4)
                .setDcNode1("dn2_neg")
                .setDcNode2("dn2_neutral")
                .setControlMode(AcDcConverter.ControlMode.V_DC)
                .setTargetVdc(320)
                .setIdleLoss(0)
                .setSwitchingLoss(0)
                .setResistiveLoss(0)
                .setLocalTargetQ(0)
                .add();

        return acDcNetwork;
    }

    /**
     * <pre>
     *               dn1p ----dl13p---- dn3p ----dl23p---- dn2p
     *                |                                     |
     *     b1 -- vsc1 |                                     | vsc2 -- b2
     *                |                                     |
     *              dn1n - ground1               ground2 - dn2n
     * </pre>
     */
    public static Network createVscMonopoleWithGroundReturnWithCentralNode() {
        return createVscMonopoleWithGroundReturnWithCentralNode(NetworkFactory.findDefault(), "VscMonopoleWithGroundReturnWithCentralNode");
    }

    public static Network createVscMonopoleWithGroundReturnWithCentralNode(NetworkFactory networkFactory, String dcNetworkId) {
        Network acDcNetwork = createMinimalNetworkWithTwoAcVoltageLevels(networkFactory, dcNetworkId);
        VoltageLevel vl1 = acDcNetwork.getVoltageLevel("VL1");
        VoltageLevel vl2 = acDcNetwork.getVoltageLevel("VL2");

        // Create the DC network
        acDcNetwork.newDcNode().setId("dn1_pos").setNominalV(320).add();
        acDcNetwork.newDcNode().setId("dn1_neg").setNominalV(320).add();
        acDcNetwork.newDcNode().setId("dn2_pos").setNominalV(320).add();
        acDcNetwork.newDcNode().setId("dn2_neg").setNominalV(320).add();
        acDcNetwork.newDcNode().setId("dn3_pos").setNominalV(320).add();

        acDcNetwork.newDcLine().setId("dl_pos_13").setDcNode1("dn1_pos").setDcNode2("dn3_pos").setR(1.0).add();
        acDcNetwork.newDcLine().setId("dl_pos_23").setDcNode1("dn2_pos").setDcNode2("dn3_pos").setR(1.0).add();

        acDcNetwork.newDcGround().setId("ground1").setDcNode("dn1_neg").add();
        acDcNetwork.newDcGround().setId("ground2").setDcNode("dn2_neg").add();

        vl1.newVoltageSourceConverter()
                .setId("vsc1")
                .setNode1(3)
                .setDcNode1("dn1_pos")
                .setDcNode2("dn1_neg")
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setTargetP(50)
                .setIdleLoss(0)
                .setSwitchingLoss(0)
                .setResistiveLoss(0)
                .setLocalTargetQ(0)
                .add();

        vl2.newVoltageSourceConverter()
                .setId("vsc2")
                .setNode1(3)
                .setDcNode1("dn2_pos")
                .setDcNode2("dn2_neg")
                .setControlMode(AcDcConverter.ControlMode.V_DC)
                .setTargetVdc(320)
                .setIdleLoss(0)
                .setSwitchingLoss(0)
                .setResistiveLoss(0)
                .setLocalTargetQ(0)
                .add();

        return acDcNetwork;
    }

    /**
     * <pre>
     *           vsc1p - dn1p ----dl13p---- dn3p ----dl23p---- dn2p - vsc2p
     *           |    |                  /                           |    |
     *     b1 -- |    |- dn1r ----dl13r-|-- dn3r ----dl23r---- dn2r -|    | -- b2
     *           |    |                 | /                          |    |
     *           vsc1n - dn1n ----dl13n-||- dn3n ----dl23n---- dn2n - vsc2n
     *                                  ||  |
     *           lcc4p - dn4p ----dl43p-||  |
     *           |    |                  |  |
     *     b4 -- |    |- dn4r ----dl43r--|  |
     *           |    |                     |
     *           lcc4n - dn4n ----dl43n-----|
     * </pre>
     */
    public static Network createThreeTerminalsMixedConverterNetwork() {
        return createThreeTerminalsMixedConverterNetwork(NetworkFactory.findDefault(), "ThreeTerminalsMixedConverterNetwork");
    }

    public static Network createThreeTerminalsMixedConverterNetwork(NetworkFactory networkFactory, String dcNetworkId) {
        Network acDcNetwork = createVscBipoleWithCentralNode(networkFactory, dcNetworkId);

        // Add a third terminal with LCC
        Substation s4 = acDcNetwork.newSubstation().setId("S4").add();
        VoltageLevel vl4 = s4.newVoltageLevel().setId("VL4").setTopologyKind(TopologyKind.NODE_BREAKER).setNominalV(400.0).add();

        DcStation dcStation4 = acDcNetwork.newDcStation().setId("dc_station4").add();
        dcStation4.newDcNode().setId("dn4_pos").setNominalV(320).add();
        dcStation4.newDcNode().setId("dn4_neg").setNominalV(320).add();
        dcStation4.newDcNode().setId("dn4_neutral").setNominalV(320).add();

        acDcNetwork.newDcLine().setId("dl_pos_43").setDcNode1("dn4_pos").setDcNode2("dn3_pos").setR(1.0).add();
        acDcNetwork.newDcLine().setId("dl_neg_43").setDcNode1("dn4_neg").setDcNode2("dn3_neg").setR(1.0).add();
        acDcNetwork.newDcLine().setId("dl_neutral_43").setDcNode1("dn4_neutral").setDcNode2("dn3_neutral").setR(1.0).add();

        vl4.newLineCommutatedConverter()
                .setId("lcc4_pos")
                .setNode1(0)
                .setDcNode1("dn4_pos")
                .setDcNode2("dn4_neutral")
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setTargetP(50)
                .setPowerFactor(0.8)
                .setIdleLoss(0)
                .setSwitchingLoss(0)
                .setResistiveLoss(0)
                .add();

        vl4.newLineCommutatedConverter()
                .setId("lcc4_neg")
                .setNode1(1)
                .setDcNode1("dn4_neg")
                .setDcNode2("dn4_neutral")
                .setControlMode(AcDcConverter.ControlMode.P_PCC)
                .setTargetP(50)
                .setPowerFactor(0.8)
                .setIdleLoss(0)
                .setSwitchingLoss(0)
                .setResistiveLoss(0)
                .add();

        return acDcNetwork;
    }

}
