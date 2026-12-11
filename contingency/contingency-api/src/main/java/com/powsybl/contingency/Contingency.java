/**
 * Copyright (c) 2018, All partners of the iTesla project (http://www.itesla-project.eu/consortium)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.contingency;

import com.powsybl.commons.extensions.AbstractExtendable;
import com.powsybl.iidm.modification.NetworkModification;
import com.powsybl.iidm.modification.NetworkModificationList;
import com.powsybl.iidm.network.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 * @author Teofil Calin BANC {@literal <teofil-calin.banc at rte-france.com>}
 * @author Mathieu Bague {@literal <mathieu.bague at rte-france.com>}
 */
public class Contingency extends AbstractExtendable<Contingency> {

    private static final Logger LOGGER = LoggerFactory.getLogger(Contingency.class);

    private final String id;

    private final List<ContingencyElement> elements;

    private final String name;

    public Contingency(String id, String name, List<ContingencyElement> elements) {
        this.id = Objects.requireNonNull(id);
        this.name = name;
        this.elements = new ArrayList<>(Objects.requireNonNull(elements));
    }

    public Contingency(String id, String name, ContingencyElement... elements) {
        this(id, name, Arrays.asList(elements));
    }

    public Contingency(String id, List<ContingencyElement> elements) {
        this(id, null, elements);
    }

    public Contingency(String id, ContingencyElement... elements) {
        this(id, Arrays.asList(elements));
    }

    public String getId() {
        return id;
    }

    public List<ContingencyElement> getElements() {
        return Collections.unmodifiableList(elements);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, elements);
    }

    @Override
    public boolean equals(Object obj) {
        if (obj instanceof Contingency other) {
            return id.equals(other.id) && Objects.equals(name, other.name) && elements.equals(other.elements);
        }
        return false;
    }

    public Optional<String> getName() {
        return Optional.ofNullable(name);
    }

    public void addElement(ContingencyElement element) {
        Objects.requireNonNull(element);
        elements.add(element);
    }

    public void removeElement(ContingencyElement element) {
        Objects.requireNonNull(element);
        elements.remove(element);
    }

    public NetworkModification toModification() {
        return new NetworkModificationList(elements.stream().map(ContingencyElement::toModification).collect(Collectors.toList()));
    }

    public boolean isValid(Network network) {
        Objects.requireNonNull(network);
        boolean valid = true;
        for (ContingencyElement element : elements) {
            // Non short-circuiting: every element is checked so that all missing ones get logged
            valid &= switch (element.getType()) {
                case GENERATOR -> checkGeneratorContingency(this, (GeneratorContingency) element, network);
                case STATIC_VAR_COMPENSATOR ->
                    checkStaticVarCompensatorContingency(this, (StaticVarCompensatorContingency) element, network);
                case SHUNT_COMPENSATOR ->
                    checkShuntCompensatorContingency(this, (ShuntCompensatorContingency) element, network);
                case BRANCH -> checkBranchContingency(this, (BranchContingency) element, network);
                case HVDC_LINE -> checkHvdcLineContingency(this, (HvdcLineContingency) element, network);
                case BUSBAR_SECTION -> checkBusbarSectionContingency(this, (BusbarSectionContingency) element, network);
                case BOUNDARY_LINE, DANGLING_LINE -> checkBoundaryLineContingency(this, (BoundaryLineContingency) element, network);
                case LINE -> checkLineContingency(this, (LineContingency) element, network);
                case TWO_WINDINGS_TRANSFORMER ->
                    checkTwoWindingsTransformerContingency(this, (TwoWindingsTransformerContingency) element, network);
                case THREE_WINDINGS_TRANSFORMER ->
                    checkThreeWindingsTransformerContingency(this, (ThreeWindingsTransformerContingency) element, network);
                case LOAD -> checkLoadContingency(this, (LoadContingency) element, network);
                case BUS -> checkBusContingency(this, (BusContingency) element, network);
                case TIE_LINE -> checkTieLineContingency(this, (TieLineContingency) element, network);
                case SWITCH -> checkSwitchContingency(this, (SwitchContingency) element, network);
                case BATTERY -> checkBatteryContingency(this, (BatteryContingency) element, network);
                case VOLTAGE_SOURCE_CONVERTER -> checkVoltageSourceConverterContingency(this, (VoltageSourceConverterContingency) element, network);
                case DC_LINE -> checkDcLineContingency(this, (DcLineContingency) element, network);
                case DC_GROUND -> checkDcGroundContingency(this, (DcGroundContingency) element, network);
                case DC_NODE -> checkDcNodeContingency(this, (DcNodeContingency) element, network);
            };
        }
        if (!valid) {
            LOGGER.warn("Contingency '{}' is invalid", id);
        }
        return valid;
    }

    private static boolean checkGeneratorContingency(Contingency contingency, GeneratorContingency element, Network network) {
        if (network.getGenerator(element.getId()) == null) {
            LOGGER.warn("Generator '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkBatteryContingency(Contingency contingency, BatteryContingency element, Network network) {
        if (network.getBattery(element.getId()) == null) {
            LOGGER.warn("Battery '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkStaticVarCompensatorContingency(Contingency contingency, StaticVarCompensatorContingency element, Network network) {
        if (network.getStaticVarCompensator(element.getId()) == null) {
            LOGGER.warn("StaticVarCompensator '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkShuntCompensatorContingency(Contingency contingency, ShuntCompensatorContingency element, Network network) {
        if (network.getShuntCompensator(element.getId()) == null) {
            LOGGER.warn("ShuntCompensator '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkBranchContingency(Contingency contingency, BranchContingency element, Network network) {
        Branch branch = network.getBranch(element.getId());
        if (branch == null
                || element.getVoltageLevelId() != null
                    && !(element.getVoltageLevelId().equals(branch.getTerminal1().getVoltageLevel().getId())
                        || element.getVoltageLevelId().equals(branch.getTerminal2().getVoltageLevel().getId()))) {
            LOGGER.warn("Branch '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkLineContingency(Contingency contingency, LineContingency element, Network network) {
        Line line = network.getLine(element.getId());
        if (line == null
                || element.getVoltageLevelId() != null
                    && !(element.getVoltageLevelId().equals(line.getTerminal1().getVoltageLevel().getId())
                        || element.getVoltageLevelId().equals(line.getTerminal2().getVoltageLevel().getId()))) {
            LOGGER.warn("Line '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkTwoWindingsTransformerContingency(Contingency contingency, TwoWindingsTransformerContingency element, Network network) {
        TwoWindingsTransformer twt = network.getTwoWindingsTransformer(element.getId());
        if (twt == null
                || element.getVoltageLevelId() != null
                    && !(element.getVoltageLevelId().equals(twt.getTerminal1().getVoltageLevel().getId())
                        || element.getVoltageLevelId().equals(twt.getTerminal2().getVoltageLevel().getId()))) {
            LOGGER.warn("TwoWindingsTransformer '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkHvdcLineContingency(Contingency contingency, HvdcLineContingency element, Network network) {
        HvdcLine hvdcLine = network.getHvdcLine(element.getId());
        if (hvdcLine == null
                || element.getVoltageLevelId() != null
                    && !(element.getVoltageLevelId().equals(hvdcLine.getConverterStation1().getTerminal().getVoltageLevel().getId())
                        || element.getVoltageLevelId().equals(hvdcLine.getConverterStation2().getTerminal().getVoltageLevel().getId()))) {
            LOGGER.warn("HVDC line '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkBusbarSectionContingency(Contingency contingency, BusbarSectionContingency element, Network network) {
        if (network.getBusbarSection(element.getId()) == null) {
            LOGGER.warn("Busbar section '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkBoundaryLineContingency(Contingency contingency, BoundaryLineContingency element, Network network) {
        if (network.getBoundaryLine(element.getId()) == null) {
            LOGGER.warn("Boundary line '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkThreeWindingsTransformerContingency(Contingency contingency, ThreeWindingsTransformerContingency element, Network network) {
        if (network.getThreeWindingsTransformer(element.getId()) == null) {
            LOGGER.warn("ThreeWindingsTransformer '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkLoadContingency(Contingency contingency, LoadContingency element, Network network) {
        if (network.getLoad(element.getId()) == null) {
            LOGGER.warn("Load '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkBusContingency(Contingency contingency, BusContingency element, Network network) {
        if (network.getBusBreakerView().getBus(element.getId()) == null) {
            LOGGER.warn("Bus '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkTieLineContingency(Contingency contingency, TieLineContingency element, Network network) {
        TieLine tieLine = network.getTieLine(element.getId());
        if (tieLine == null
                || element.getVoltageLevelId() != null
                    && !(element.getVoltageLevelId().equals(tieLine.getBoundaryLine1().getTerminal().getVoltageLevel().getId())
                        || element.getVoltageLevelId().equals(tieLine.getBoundaryLine2().getTerminal().getVoltageLevel().getId()))) {
            LOGGER.warn("Tie line '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkSwitchContingency(Contingency contingency, SwitchContingency element, Network network) {
        Switch switchElement = network.getSwitch(element.getId());
        if (switchElement == null) {
            LOGGER.warn("Switch '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkVoltageSourceConverterContingency(Contingency contingency, VoltageSourceConverterContingency element, Network network) {
        if (network.getVoltageSourceConverter(element.getId()) == null) {
            LOGGER.warn("Converter '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkDcLineContingency(Contingency contingency, DcLineContingency element, Network network) {
        DcLine dcLine = network.getDcLine(element.getId());
        if (dcLine == null
                || element.getVoltageLevelId() != null
                && !(element.getVoltageLevelId().equals(dcLine.getDcTerminal1().getDcNode().getId())
                || element.getVoltageLevelId().equals(dcLine.getDcTerminal2().getDcNode().getId()))) {
            LOGGER.warn("DcLine '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkDcGroundContingency(Contingency contingency, DcGroundContingency element, Network network) {
        if (network.getDcGround(element.getId()) == null) {
            LOGGER.warn("DC Ground '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    private static boolean checkDcNodeContingency(Contingency contingency, DcNodeContingency element, Network network) {
        if (network.getDcNode(element.getId()) == null) {
            LOGGER.warn("DC Node '{}' of contingency '{}' not found", element.getId(), contingency.getId());
            return false;
        }
        return true;
    }

    public static ContingencyBuilder builder(String id) {
        return new ContingencyBuilder(id);
    }

    /**
     * Creates a new contingency on the battery whose id is given
     */
    public static Contingency battery(String id) {
        return builder(id).addBattery(id).build();
    }

    /**
     * Creates a new contingency on the branch whose id is given
     */
    public static Contingency branch(String id) {
        return builder(id).addBranch(id).build();
    }

    /**
     * Creates a new contingency on the branch whose id is given, on the side of the given voltage level
     */
    public static Contingency branch(String id, String voltageLevelId) {
        return builder(id).addBranch(id, voltageLevelId).build();
    }

    /**
     * Creates a new contingency on the busbar section whose id is given
     */
    public static Contingency busbarSection(String id) {
        return builder(id).addBusbarSection(id).build();
    }

    /**
     * Creates a new contingency on the generator whose id is given
     */
    public static Contingency generator(String id) {
        return builder(id).addGenerator(id).build();
    }

    /**
     * Creates a new contingency on the hvdc line whose id is given
     */
    public static Contingency hvdcLine(String id) {
        return builder(id).addHvdcLine(id).build();
    }

    /**
     * Creates a new contingency on the hvdc line whose id is given, on the side of the given voltage level
     */
    public static Contingency hvdcLine(String id, String voltageLevelId) {
        return builder(id).addHvdcLine(id, voltageLevelId).build();
    }

    /**
     * Creates a new contingency on the line whose id is given
     */
    public static Contingency line(String id) {
        return builder(id).addLine(id).build();
    }

    /**
     * Creates a new contingency on the line whose id is given, on the side of the given voltage level
     */
    public static Contingency line(String id, String voltageLevelId) {
        return builder(id).addLine(id, voltageLevelId).build();
    }

    /**
     * Creates a new contingency on the tie line whose id is given
     */
    public static Contingency tieLine(String id) {
        return builder(id).addTieLine(id).build();
    }

    /**
     * Creates a new contingency on the tie line whose id is given, on the side of the given voltage level
     */
    public static Contingency tieLine(String id, String voltageLevelId) {
        return builder(id).addTieLine(id, voltageLevelId).build();
    }

    /**
     * Creates a new contingency on the shunt compensator whose id is given
     */
    public static Contingency shuntCompensator(String id) {
        return builder(id).addShuntCompensator(id).build();
    }

    /**
     * Creates a new contingency on the static var compensator whose id is given
     */
    public static Contingency staticVarCompensator(String id) {
        return builder(id).addStaticVarCompensator(id).build();
    }

    /**
     * Creates a new contingency on the two-windings transformer whose id is given
     */
    public static Contingency twoWindingsTransformer(String id) {
        return builder(id).addTwoWindingsTransformer(id).build();
    }

    /**
     * Creates a new contingency on the two-windings transformer whose id is given, on the side of the given voltage level
     */
    public static Contingency twoWindingsTransformer(String id, String voltageLevelId) {
        return builder(id).addTwoWindingsTransformer(id, voltageLevelId).build();
    }

    /**
     * Creates a new contingency on the dangline line whose id is given
     */
    public static Contingency boundaryLine(String id) {
        return builder(id).addBoundaryLine(id).build();
    }

    /**
     * Creates a new contingency on the three-windings transformer whose id is given
     */
    public static Contingency threeWindingsTransformer(String id) {
        return builder(id).addThreeWindingsTransformer(id).build();
    }

    /**
     * Creates a new contingency on the load whose id is given
     */
    public static Contingency load(String loadId) {
        return builder(loadId).addLoad(loadId).build();
    }

    /**
     * Creates a new contingency on the bus whose id is given
     */
    public static Contingency bus(String busId) {
        return builder(busId).addBus(busId).build();
    }

    /**
     * Creates a new contingency on the converter whose id is given
     */
    public static Contingency voltageSourceConverter(String id) {
        return builder(id).addVoltageSourceConverter(id).build();
    }

    /**
     * Creates a new contingency on the dcLine whose id is given
     */
    public static Contingency dcLine(String id) {
        return builder(id).addDcLine(id).build();
    }

    /**
     * Creates a new contingency on the dcLine whose id is given, on the side of the given dcNode
     */
    public static Contingency dcLine(String id, String dcNodeId) {
        return builder(id).addDcLine(id, dcNodeId).build();
    }

    /**
     * Creates a new contingency on the dcGround whose id is given
     */
    public static Contingency dcGround(String id) {
        return builder(id).addDcGround(id).build();
    }

    /**
     * Creates a new contingency on the dcNode whose id is given
     */
    public static Contingency dcNode(String id) {
        return builder(id).addDcNode(id).build();
    }
}
