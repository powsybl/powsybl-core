/**
 * Copyright (c) 2016, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.serde;

import com.powsybl.iidm.network.*;
import com.powsybl.iidm.serde.util.IidmSerDeUtil;
import com.powsybl.iidm.serde.util.TopologyLevelUtil;
import com.powsybl.iidm.serde.util.TrackedAttribute;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static com.powsybl.iidm.serde.ConnectableSerDeUtil.*;
import static com.powsybl.iidm.serde.util.IidmSerDeUtil.readFormerlyMandatoryDoubleAttribute;
import static com.powsybl.iidm.serde.util.IidmSerDeUtil.writeFormerlyMandatoryDoubleAttribute;

/**
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class TwoWindingsTransformerSerDe extends AbstractTransformerSerDe<TwoWindingsTransformer, TwoWindingsTransformerAdder> {

    static final TwoWindingsTransformerSerDe INSTANCE = new TwoWindingsTransformerSerDe();

    static final String ROOT_ELEMENT_NAME = "twoWindingsTransformer";
    static final String ARRAY_ELEMENT_NAME = "twoWindingsTransformers";
    public static final String CURRENT_LIMITS_1 = "currentLimits1";
    public static final String CURRENT_LIMITS_2 = "currentLimits2";
    public static final String RATIO_TAP_CHANGER = "ratioTapChanger";
    public static final String PHASE_TAP_CHANGER = "phaseTapChanger";

    @Override
    protected String getRootElementName() {
        return ROOT_ELEMENT_NAME;
    }

    @Override
    protected void writeRootElementAttributes(TwoWindingsTransformer twt, Substation s, NetworkSerializerContext context) {
        writeEquivalent(twt, context);
        context.getWriter().writeDoubleAttribute("r", twt.getR());
        context.getWriter().writeDoubleAttribute("x", twt.getX());
        writeFormerlyMandatoryDoubleAttribute("g", twt.getG(), IidmVersion.V_1_17, context);
        writeFormerlyMandatoryDoubleAttribute("b", twt.getB(), IidmVersion.V_1_17, context);
        context.getWriter().writeDoubleAttribute("ratedU1", twt.getRatedU1());
        context.getWriter().writeDoubleAttribute("ratedU2", twt.getRatedU2());
        writeRatedS("ratedS", twt.getRatedS(), context);
        writeNodeOrBus(1, twt.getTerminal1(), context);
        writeNodeOrBus(2, twt.getTerminal2(), context);
        writeOptionalPQ(1, twt.getTerminal1(), context.getWriter(), context.getOptions()::isWithBranchSV);
        writeOptionalPQ(2, twt.getTerminal2(), context.getWriter(), context.getOptions()::isWithBranchSV);
        IidmSerDeUtil.runInBetweenTwoVersions(IidmVersion.V_1_12, IidmVersion.V_1_15, context, () -> {
            writeSelectedGroupId(1, twt.getSelectedOperationalLimitsGroupId1().orElse(null), context.getWriter());
            writeSelectedGroupId(2, twt.getSelectedOperationalLimitsGroupId2().orElse(null), context.getWriter());
        });
        IidmSerDeUtil.runFromMinimumVersion(IidmVersion.V_1_16, context, () -> {
            writeAllSelectedGroupIds(twt, TwoSides.ONE, context.getWriter());
            writeAllSelectedGroupIds(twt, TwoSides.TWO, context.getWriter());
        });
    }

    @Override
    protected void writeSubElements(TwoWindingsTransformer twt, Substation s, NetworkSerializerContext context) {
        RatioTapChanger rtc = twt.getRatioTapChanger();
        if (rtc != null) {
            writeRatioTapChanger(RATIO_TAP_CHANGER, rtc, context);
        }
        PhaseTapChanger ptc = twt.getPhaseTapChanger();
        if (ptc != null) {
            writePhaseTapChanger(PHASE_TAP_CHANGER, ptc, context);
        }
        writeLimits(context, 1, ROOT_ELEMENT_NAME, twt.getSelectedOperationalLimitsGroup1().orElse(null),
            context.getOptions().isOnlySelectedOperationalLimitsGroups() ? twt.getAllSelectedOperationalLimitsGroups(TwoSides.ONE) : twt.getOperationalLimitsGroups1());
        writeLimits(context, 2, ROOT_ELEMENT_NAME, twt.getSelectedOperationalLimitsGroup2().orElse(null),
            context.getOptions().isOnlySelectedOperationalLimitsGroups() ? twt.getAllSelectedOperationalLimitsGroups(TwoSides.TWO) : twt.getOperationalLimitsGroups2());
    }

    @Override
    public Stream<TrackedAttribute<?>> getVariantAttributes(final TwoWindingsTransformer twt, NetworkSerializerContext context) {
        List<TrackedAttribute<?>> trackedAttributes = new ArrayList<>(6) { };
        addConnectableBusAttribute(twt, trackedAttributes, TwoSides.ONE, context);
        addConnectableBusAttribute(twt, trackedAttributes, TwoSides.TWO, context);
        trackedAttributes.add(TrackedAttribute.ofDouble("p1", twt.getTerminal1()::getP, twt.getTerminal1()::setP));
        trackedAttributes.add(TrackedAttribute.ofDouble("q1", twt.getTerminal1()::getQ, twt.getTerminal1()::setQ));
        trackedAttributes.add(TrackedAttribute.ofDouble("p2", twt.getTerminal2()::getP, twt.getTerminal2()::setP));
        trackedAttributes.add(TrackedAttribute.ofDouble("q2", twt.getTerminal2()::getQ, twt.getTerminal2()::setQ));
        return trackedAttributes.stream();
    }

    private static void addConnectableBusAttribute(TwoWindingsTransformer twt, List<TrackedAttribute<?>> trackedAttributes,
                                                   TwoSides side, NetworkSerializerContext context) {
        Terminal terminal = twt.getTerminal(side);
        TopologyLevel topologyLevel = TopologyLevelUtil.determineTopologyLevel(terminal.getVoltageLevel(), context);
        if (topologyLevel == TopologyLevel.BUS_BREAKER) {
            addConnectableBusAttribute(trackedAttributes, terminal.getBusBreakerView().getConnectableBus(), side);
        } else if (topologyLevel == TopologyLevel.BUS_BRANCH) {
            addConnectableBusAttribute(trackedAttributes, terminal.getBusView().getConnectableBus(), side);
        }
    }

    private static void addConnectableBusAttribute(List<TrackedAttribute<?>> trackedAttributes, Bus bus, TwoSides side) {
        trackedAttributes.add(TrackedAttribute.ofString("connectableBus" + side,
                () -> Optional.ofNullable(bus).map(Bus::getId).orElse("")));
    }

    @Override
    protected TwoWindingsTransformerAdder createAdder(Substation s) {
        return s.newTwoWindingsTransformer();
    }

    @Override
    protected TwoWindingsTransformer readRootElementAttributes(TwoWindingsTransformerAdder adder, Substation s, NetworkDeserializerContext context) {
        readEquivalent(adder, context);
        double r = context.getReader().readDoubleAttribute("r");
        double x = context.getReader().readDoubleAttribute("x");
        double g = readFormerlyMandatoryDoubleAttribute("g", IidmVersion.V_1_17, context);
        double b = readFormerlyMandatoryDoubleAttribute("b", IidmVersion.V_1_17, context);
        double ratedU1 = context.getReader().readDoubleAttribute("ratedU1");
        double ratedU2 = context.getReader().readDoubleAttribute("ratedU2");
        adder.setR(r)
                .setX(x)
                .setG(g)
                .setB(b)
                .setRatedU1(ratedU1)
                .setRatedU2(ratedU2);
        readRatedS("ratedS", context, adder::setRatedS);
        ConnectableSerDeUtil.readVoltageLevelAndNodeOrBus(adder, s.getNetwork(), context);
        TwoWindingsTransformer twt = adder.add();
        readOptionalPQ(1, twt.getTerminal1(), context.getReader());
        readOptionalPQ(2, twt.getTerminal2(), context.getReader());
        IidmSerDeUtil.runInBetweenTwoVersions(IidmVersion.V_1_12, IidmVersion.V_1_15, context, () -> {
            readSelectedGroupId(1, twt::setSelectedOperationalLimitsGroup1, context);
            readSelectedGroupId(2, twt::setSelectedOperationalLimitsGroup2, context);
        });
        IidmSerDeUtil.runFromMinimumVersion(IidmVersion.V_1_16, context, () -> {
            readAllSelectedGroupIds(twt, TwoSides.ONE, context);
            readAllSelectedGroupIds(twt, TwoSides.TWO, context);
        });
        return twt;
    }

    @Override
    protected void readSubElements(TwoWindingsTransformer twt, NetworkDeserializerContext context) {
        context.getReader().readChildNodes(elementName -> readChildNode(twt, context, elementName));
    }

    private void readChildNode(TwoWindingsTransformer twt, NetworkDeserializerContext context, String elementName) {
        switch (elementName) {
            case LIMITS_GROUP_1 -> {
                IidmSerDeUtil.assertMinimumVersion(ROOT_ELEMENT_NAME, LIMITS_GROUP_1, IidmSerDeUtil.ErrorMessage.NOT_SUPPORTED, IidmVersion.V_1_12, context);
                IidmSerDeUtil.runFromMinimumVersion(IidmVersion.V_1_12, context, () -> readLoadingLimitsGroup(twt, TwoSides.ONE, LIMITS_GROUP_1, context));
            }
            case ACTIVE_POWER_LIMITS_1 -> {
                IidmSerDeUtil.assertMinimumVersion(ROOT_ELEMENT_NAME, ACTIVE_POWER_LIMITS_1, IidmSerDeUtil.ErrorMessage.NOT_SUPPORTED, IidmVersion.V_1_5, context);
                IidmSerDeUtil.runFromMinimumVersion(IidmVersion.V_1_5, context, () -> readActivePowerLimits(twt.getOrCreateSelectedOperationalLimitsGroup1().newActivePowerLimits(), context));
            }
            case APPARENT_POWER_LIMITS_1 -> {
                IidmSerDeUtil.assertMinimumVersion(ROOT_ELEMENT_NAME, APPARENT_POWER_LIMITS_1, IidmSerDeUtil.ErrorMessage.NOT_SUPPORTED, IidmVersion.V_1_5, context);
                IidmSerDeUtil.runFromMinimumVersion(IidmVersion.V_1_5, context, () -> readApparentPowerLimits(twt.getOrCreateSelectedOperationalLimitsGroup1().newApparentPowerLimits(), context));
            }
            case CURRENT_LIMITS_1 -> readCurrentLimits(twt.getOrCreateSelectedOperationalLimitsGroup1().newCurrentLimits(), context);
            case LIMITS_GROUP_2 -> {
                IidmSerDeUtil.assertMinimumVersion(ROOT_ELEMENT_NAME, LIMITS_GROUP_2, IidmSerDeUtil.ErrorMessage.NOT_SUPPORTED, IidmVersion.V_1_12, context);
                IidmSerDeUtil.runFromMinimumVersion(IidmVersion.V_1_12, context, () -> readLoadingLimitsGroup(twt, TwoSides.TWO, LIMITS_GROUP_2, context));
            }
            case ACTIVE_POWER_LIMITS_2 -> {
                IidmSerDeUtil.assertMinimumVersion(ROOT_ELEMENT_NAME, ACTIVE_POWER_LIMITS_2, IidmSerDeUtil.ErrorMessage.NOT_SUPPORTED, IidmVersion.V_1_5, context);
                IidmSerDeUtil.runFromMinimumVersion(IidmVersion.V_1_5, context, () -> readActivePowerLimits(twt.getOrCreateSelectedOperationalLimitsGroup2().newActivePowerLimits(), context));
            }
            case APPARENT_POWER_LIMITS_2 -> {
                IidmSerDeUtil.assertMinimumVersion(ROOT_ELEMENT_NAME, APPARENT_POWER_LIMITS_2, IidmSerDeUtil.ErrorMessage.NOT_SUPPORTED, IidmVersion.V_1_5, context);
                IidmSerDeUtil.runFromMinimumVersion(IidmVersion.V_1_5, context, () -> readApparentPowerLimits(twt.getOrCreateSelectedOperationalLimitsGroup2().newApparentPowerLimits(), context));
            }
            case CURRENT_LIMITS_2 -> readCurrentLimits(twt.getOrCreateSelectedOperationalLimitsGroup2().newCurrentLimits(), context);
            case RATIO_TAP_CHANGER -> readRatioTapChanger(twt, context);
            case PHASE_TAP_CHANGER -> readPhaseTapChanger(twt, context);
            default -> readSubElement(elementName, twt, context);
        }
    }
}
