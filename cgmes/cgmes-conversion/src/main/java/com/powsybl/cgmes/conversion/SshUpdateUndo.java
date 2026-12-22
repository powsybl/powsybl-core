/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.elements.TerminalConversion;
import com.powsybl.cgmes.extensions.CgmesMetadataModels;
import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.events.CreationNetworkEvent;
import com.powsybl.iidm.network.events.ExtensionCreationNetworkEvent;
import com.powsybl.iidm.network.events.ExtensionRemovalNetworkEvent;
import com.powsybl.iidm.network.events.ExtensionUpdateNetworkEvent;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.events.PropertiesUpdateNetworkEvent;
import com.powsybl.iidm.network.events.RemovalNetworkEvent;
import com.powsybl.iidm.network.events.UpdateNetworkEvent;
import com.powsybl.iidm.network.extensions.ActivePowerControl;
import com.powsybl.iidm.network.extensions.ReferencePriorities;
import com.powsybl.iidm.network.extensions.ReferencePriority;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.regulation.VoltageRegulation;
import com.powsybl.iidm.network.regulation.VoltageRegulationHolder;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The undo of an SSH update or of an EQ apply of a network: it records the events, and sets back the old value of each event
 * with the IIDM setters. It also sets back the header data, the bus voltages and the kept properties of limits groups,
 * that the events do not give back.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
final class SshUpdateUndo {

    private static final Pattern FLOW = Pattern.compile("([pq])([123]?)");
    private static final Pattern CONNECTED = Pattern.compile("connected([123]?)");
    private static final Pattern DC_CONNECTED = Pattern.compile("connected_dc([12]?)");
    private static final Pattern CONNECTION_STEP = Pattern.compile("(begin|end)(Connect|Disconnect)");
    private static final Pattern VOLTAGE = Pattern.compile("v|angle");
    private static final Pattern TAP_CHANGER = Pattern.compile("(ratio|phase)TapChanger(\\d?)\\.(.+)");
    private static final Pattern PROPERTY = Pattern.compile("properties\\[(.*)]");
    private static final Pattern LIMITS = Pattern.compile("limits(\\d?)_(CURRENT|ACTIVE_POWER|APPARENT_POWER)\\.(permanentLimit|temporaryLimit\\.value)");
    private static final Pattern TERMINAL = Pattern.compile("terminal\\d?");
    private static final String INTERNAL_CONNECTION = "internalConnection";
    private static final Runnable NOTHING = () -> { };

    private final Network network;
    private final ZonedDateTime caseDate;
    private final int forecastDistance;
    private final CgmesMetadataModels metadata;
    private final Map<String, double[]> busVoltages = new HashMap<>();
    private final NetworkEventRecorder recorder = new NetworkEventRecorder();
    private final Map<OperationalLimitsGroup, Map<String, String>> limitsGroupProperties = new IdentityHashMap<>();

    private SshUpdateUndo(Network network) {
        this.network = network;
        this.caseDate = network.getCaseDate();
        this.forecastDistance = network.getForecastDistance();
        this.metadata = network.getExtension(CgmesMetadataModels.class);
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            for (Bus bus : buses(voltageLevel)) {
                busVoltages.put(bus.getId(), new double[] {bus.getV(), bus.getAngle()});
            }
        }
        network.addListener(recorder);
    }

    /**
     * Keep the values that the events do not give back, and start the record of the events.
     */
    static SshUpdateUndo start(Network network) {
        return new SshUpdateUndo(network);
    }

    /**
     * Keep the properties of the limits groups, that send no event when they change.
     */
    void keepProperties(Collection<OperationalLimitsGroup> limitsGroups) {
        for (OperationalLimitsGroup limitsGroup : limitsGroups) {
            Map<String, String> properties = new HashMap<>();
            limitsGroup.getPropertyNames().forEach(name -> properties.put(name, limitsGroup.getProperty(name)));
            limitsGroupProperties.putIfAbsent(limitsGroup, properties);
        }
    }

    void stop() {
        network.removeListener(recorder);
    }

    /**
     * Set back the network as it was at {@link #start}. Call {@link #stop} first.
     *
     * @throws PowsyblException if an event has no undo. Then the network does not change
     */
    void undo() {
        undoEvents(recorder.getEvents());
    }

    /**
     * As {@link #undo}, with the given events.
     */
    void undoEvents(List<NetworkEvent> events) {
        List<Runnable> undos = new ArrayList<>();
        Map<VoltageRegulationHolder<?>, Map<String, Object>> oldRegulations = new IdentityHashMap<>();
        Set<String> created = new HashSet<>();
        Set<String> removed = new HashSet<>();
        for (NetworkEvent event : events) {
            if (event instanceof CreationNetworkEvent e) {
                created.add(e.id());
            } else if (event instanceof RemovalNetworkEvent e) {
                removed.add(e.id());
            }
        }
        for (NetworkEvent event : events) {
            Runnable undo = undoOf(event, oldRegulations, created, removed);
            if (undo == null) {
                throw new PowsyblException("The update can not be undone: the event " + event + " has no undo");
            }
            undos.add(undo);
        }
        Collections.reverse(undos);
        undos.forEach(Runnable::run);
        // The undo of the events gives back the topology, so the buses are the buses at the start
        for (VoltageLevel voltageLevel : network.getVoltageLevels()) {
            for (Bus bus : buses(voltageLevel)) {
                double[] voltage = busVoltages.get(bus.getId());
                bus.setV(voltage[0]).setAngle(voltage[1]);
            }
        }
        limitsGroupProperties.forEach((limitsGroup, properties) -> {
            limitsGroup.getPropertyNames().forEach(limitsGroup::removeProperty);
            properties.forEach(limitsGroup::setProperty);
        });
        network.setCaseDate(caseDate);
        network.setForecastDistance(forecastDistance);
        network.removeExtension(CgmesMetadataModels.class);
        if (metadata != null) {
            network.addExtension(CgmesMetadataModels.class, metadata);
        }
    }

    private boolean isFictitiousSwitch(String id) {
        Switch sw = network.getSwitch(id);
        return sw != null && sw.getProperty(Conversion.PROPERTY_IS_CREATED_FOR_DISCONNECTED_TERMINAL) != null;
    }

    /**
     * Remove a fictitious switch of a disconnected terminal, and set back the topology as before its creation.
     */
    private void removeFictitiousSwitch(Switch fictitiousSwitch) {
        VoltageLevel voltageLevel = fictitiousSwitch.getVoltageLevel();
        VoltageLevel.NodeBreakerView view = voltageLevel.getNodeBreakerView();
        int node1 = view.getNode1(fictitiousSwitch.getId());
        int node2 = view.getNode2(fictitiousSwitch.getId());
        Identifiable<?> owner = network.getIdentifiable(fictitiousSwitch.getProperty(Conversion.PROPERTY_TERMINAL));
        view.removeSwitch(fictitiousSwitch.getId());
        if (owner instanceof Switch sw) {
            // The switch of the terminal is on the new node
            int newNode = view.getNode1(sw.getId()) == node1 || view.getNode2(sw.getId()) == node1 ? node1 : node2;
            TerminalConversion.moveSwitchNode(sw, newNode, newNode == node1 ? node2 : node1);
        } else {
            Terminal movedTerminal = ((Connectable<?>) owner).getTerminals().stream()
                .filter(t -> t.getVoltageLevel() == voltageLevel && t.getNodeBreakerView().getNode() == node2)
                .findFirst()
                .orElse(null);
            if (movedTerminal != null) {
                movedTerminal.getNodeBreakerView().moveConnectable(node1, voltageLevel.getId());
            } else {
                view.newInternalConnection().setNode1(node1).setNode2(node2).add();
            }
        }
    }

    /**
     * The event of a voltage gives no side of a branch, so the undo keeps the voltages of the buses.
     */
    private static Iterable<Bus> buses(VoltageLevel voltageLevel) {
        return voltageLevel.getTopologyKind() == TopologyKind.BUS_BREAKER
            ? voltageLevel.getBusBreakerView().getBuses()
            : voltageLevel.getBusView().getBuses();
    }

    /**
     * Null if the event has no undo.
     */
    private Runnable undoOf(NetworkEvent event, Map<VoltageRegulationHolder<?>, Map<String, Object>> oldRegulations,
                            Set<String> created, Set<String> removed) {
        return switch (event) {
            // The undo of the fictitious switch moves the connectable back
            case UpdateNetworkEvent e when e.oldValue() instanceof NodeTopologyPoint && TERMINAL.matcher(e.attribute()).matches() -> NOTHING;
            case UpdateNetworkEvent e -> undoOfUpdate(network.getIdentifiable(e.id()), e.attribute(), e.oldValue(), oldRegulations);
            // The undo of the creation of a fictitious switch for a disconnected terminal sets back the topology
            case CreationNetworkEvent e when isFictitiousSwitch(e.id()) -> () -> removeFictitiousSwitch(network.getSwitch(e.id()));
            case CreationNetworkEvent e when removed.contains(e.id()) -> NOTHING;
            case RemovalNetworkEvent e when created.contains(e.id()) -> NOTHING;
            case PropertiesUpdateNetworkEvent e when created.contains(e.id()) || INTERNAL_CONNECTION.equals(e.key()) -> NOTHING;
            case PropertiesUpdateNetworkEvent e -> undoOfProperty(network.getIdentifiable(e.id()), e);
            // The undo sets back the kept extension
            case ExtensionRemovalNetworkEvent e when CgmesMetadataModels.NAME.equals(e.extensionName()) -> NOTHING;
            case ExtensionCreationNetworkEvent e when ActivePowerControl.NAME.equals(e.extensionName()) ->
                () -> network.getGenerator(e.id()).removeExtension(ActivePowerControl.class);
            case ExtensionUpdateNetworkEvent e when ActivePowerControl.NAME.equals(e.extensionName()) && "participationFactor".equals(e.attribute()) ->
                () -> network.getGenerator(e.id()).getExtension(ActivePowerControl.class).setParticipationFactor(asDouble(e.oldValue()));
            case ExtensionCreationNetworkEvent e when ReferencePriorities.NAME.equals(e.extensionName()) ->
                () -> ((Injection<?>) network.getIdentifiable(e.id())).removeExtension(ReferencePriorities.class);
            case ExtensionUpdateNetworkEvent e when ReferencePriorities.NAME.equals(e.extensionName()) && "referencePriority".equals(e.attribute()) ->
                () -> ReferencePriority.set((Injection<?>) network.getIdentifiable(e.id()), (Integer) e.oldValue());
            default -> null;
        };
    }

    private static Runnable undoOfProperty(Identifiable<?> identifiable, PropertiesUpdateNetworkEvent event) {
        Matcher m = PROPERTY.matcher(event.key());
        Runnable undo = null;
        if (m.matches()) {
            undo = switch (event.updateType()) {
                case ADDED -> () -> identifiable.removeProperty(m.group(1));
                case REMOVED, REPLACED -> () -> identifiable.setProperty(m.group(1), String.valueOf(event.oldValue()));
            };
        }
        return undo;
    }

    private static Runnable undoOfUpdate(Identifiable<?> identifiable, String attribute, Object old,
                                         Map<VoltageRegulationHolder<?>, Map<String, Object>> oldRegulations) {
        Matcher flow = FLOW.matcher(attribute);
        Matcher connected = CONNECTED.matcher(attribute);
        Matcher dcConnected = DC_CONNECTED.matcher(attribute);
        Matcher tapChanger = TAP_CHANGER.matcher(attribute);
        Matcher limits = LIMITS.matcher(attribute);
        Runnable undo;
        if (VOLTAGE.matcher(attribute).matches() || CONNECTION_STEP.matcher(attribute).matches()) {
            // The undo sets back the kept voltages. The events "connected" give the change of a connection
            undo = identifiable instanceof Bus || identifiable instanceof Connectable<?> ? NOTHING : null;
        } else if (identifiable instanceof Bus && "connectedComponentNumber".equals(attribute)) {
            // IIDM computes the component number again from the topology that the undo gives back
            undo = NOTHING;
        } else if (flow.matches()) {
            Terminal terminal = terminal(identifiable, flow.group(2));
            undo = "p".equals(flow.group(1)) ? () -> terminal.setP(asDouble(old)) : () -> terminal.setQ(asDouble(old));
        } else if (connected.matches()) {
            Terminal terminal = terminal(identifiable, connected.group(1));
            undo = () -> undoConnection(terminal, (Boolean) old);
        } else if (dcConnected.matches()) {
            List<DcTerminal> dcTerminals = ((DcConnectable<?>) identifiable).getDcTerminals();
            DcTerminal dcTerminal = dcTerminals.get(dcConnected.group(1).isEmpty() ? 0 : Integer.parseInt(dcConnected.group(1)) - 1);
            undo = () -> dcTerminal.setConnected((Boolean) old);
        } else if (tapChanger.matches()) {
            undo = undoOfTapChanger(tapChanger(identifiable, tapChanger.group(1), tapChanger.group(2)), tapChanger.group(3), old, oldRegulations);
        } else if (identifiable instanceof VoltageRegulationHolder<?> holder && attribute.startsWith(VoltageRegulation.VOLTAGE_REGULATION_PREFIX)) {
            undo = undoOfVoltageRegulation(holder, attribute, old, oldRegulations);
        } else if (limits.matches()) {
            undo = undoOfLimits(identifiable, limits.group(1), LimitType.valueOf(limits.group(2)), "permanentLimit".equals(limits.group(3)), old);
        } else {
            undo = undoOfAttribute(identifiable, attribute, old);
        }
        return undo;
    }

    private static void undoConnection(Terminal terminal, boolean old) {
        if (old && !terminal.isConnected()) {
            terminal.connect();
        } else if (!old && terminal.isConnected()) {
            terminal.disconnect();
        }
    }

    private static Terminal terminal(Identifiable<?> identifiable, String side) {
        Terminal terminal;
        if (side.isEmpty()) {
            terminal = ((Injection<?>) identifiable).getTerminal();
        } else if (identifiable instanceof Branch<?> branch) {
            terminal = branch.getTerminal("1".equals(side) ? TwoSides.ONE : TwoSides.TWO);
        } else if (identifiable instanceof AcDcConverter<?> converter) {
            terminal = "1".equals(side) ? converter.getTerminal1() : converter.getTerminal2().orElseThrow();
        } else {
            terminal = ((ThreeWindingsTransformer) identifiable).getTerminal(ThreeSides.valueOf(Integer.parseInt(side)));
        }
        return terminal;
    }

    /**
     * "ratioTapChanger2" is the ratio tap changer of the leg 2 of a three windings transformer.
     */
    private static TapChanger<?, ?, ?, ?> tapChanger(Identifiable<?> identifiable, String kind, String leg) {
        TapChanger<?, ?, ?, ?> tapChanger;
        if (leg.isEmpty()) {
            TwoWindingsTransformer transformer = (TwoWindingsTransformer) identifiable;
            tapChanger = "ratio".equals(kind) ? transformer.getRatioTapChanger() : transformer.getPhaseTapChanger();
        } else {
            ThreeWindingsTransformer.Leg l = ((ThreeWindingsTransformer) identifiable).getLeg(ThreeSides.valueOf(Integer.parseInt(leg)));
            tapChanger = "ratio".equals(kind) ? l.getRatioTapChanger() : l.getPhaseTapChanger();
        }
        return tapChanger;
    }

    private static Runnable undoOfTapChanger(TapChanger<?, ?, ?, ?> tapChanger, String key, Object old,
                                             Map<VoltageRegulationHolder<?>, Map<String, Object>> oldRegulations) {
        return switch (tapChanger) {
            case VoltageRegulationHolder<?> holder when key.startsWith(VoltageRegulation.VOLTAGE_REGULATION_PREFIX) ->
                undoOfVoltageRegulation(holder, key, old, oldRegulations);
            case TapChanger<?, ?, ?, ?> t when "tapPosition".equals(key) -> () -> t.setTapPosition((Integer) old);
            case TapChanger<?, ?, ?, ?> t when "solvedTapPosition".equals(key) && old == null -> t::unsetSolvedTapPosition;
            case TapChanger<?, ?, ?, ?> t when "solvedTapPosition".equals(key) -> () -> t.setSolvedTapPosition((Integer) old);
            case TapChanger<?, ?, ?, ?> t when "loadTapChangingCapabilities".equals(key) -> () -> t.setLoadTapChangingCapabilities((Boolean) old);
            // The ratio tap changer gives its regulation with its voltage regulation
            case PhaseTapChanger t when "regulating".equals(key) -> () -> t.setRegulating((Boolean) old);
            case PhaseTapChanger t when "targetDeadband".equals(key) -> () -> t.setTargetDeadband(asDouble(old));
            case PhaseTapChanger t when "regulationValue".equals(key) -> () -> t.setRegulationValue(asDouble(old));
            default -> null;
        };
    }

    /**
     * The first event of a regulation sets back all its old attributes in one step, so the regulation stays valid.
     */
    private static Runnable undoOfVoltageRegulation(VoltageRegulationHolder<?> holder, String key, Object old,
                                                    Map<VoltageRegulationHolder<?>, Map<String, Object>> oldRegulations) {
        boolean first = !oldRegulations.containsKey(holder);
        Map<String, Object> oldAttributes = oldRegulations.computeIfAbsent(holder, h -> new HashMap<>());
        if (!oldAttributes.containsKey(key)) {
            oldAttributes.put(key, old);
        }
        Runnable undo;
        if (VoltageRegulation.NotifyUpdateKey.REMOVE_REGULATION.getKey().equals(key)) {
            undo = null;
        } else if (first) {
            undo = () -> setBackVoltageRegulation(holder, oldAttributes);
        } else {
            undo = NOTHING;
        }
        return undo;
    }

    private static void setBackVoltageRegulation(VoltageRegulationHolder<?> holder, Map<String, Object> oldAttributes) {
        if (oldAttributes.containsKey(VoltageRegulation.NotifyUpdateKey.NEW_REGULATION.getKey())) {
            holder.removeVoltageRegulation();
        } else {
            VoltageRegulation regulation = holder.getVoltageRegulation();
            holder.newVoltageRegulation()
                .withMode((RegulationMode) old(oldAttributes, VoltageRegulation.NotifyUpdateKey.REGULATION_MODE, regulation.getMode()))
                .withTerminal((Terminal) old(oldAttributes, VoltageRegulation.NotifyUpdateKey.TERMINAL, regulation.getTerminal()))
                .withTargetValue(asDouble(old(oldAttributes, VoltageRegulation.NotifyUpdateKey.TARGET_VALUE, regulation.getTargetValue())))
                .withTargetDeadband(asDouble(old(oldAttributes, VoltageRegulation.NotifyUpdateKey.TARGET_DEADBAND, regulation.getTargetDeadband())))
                .withSlope(asDouble(old(oldAttributes, VoltageRegulation.NotifyUpdateKey.SLOPE, regulation.getSlope())))
                .withRegulating((Boolean) old(oldAttributes, VoltageRegulation.NotifyUpdateKey.REGULATING, regulation.isRegulating()))
                .build();
        }
    }

    private static Object old(Map<String, Object> oldAttributes, VoltageRegulation.NotifyUpdateKey key, Object current) {
        return oldAttributes.containsKey(key.getKey()) ? oldAttributes.get(key.getKey()) : current;
    }

    private static Runnable undoOfAttribute(Identifiable<?> identifiable, String attribute, Object old) {
        return switch (identifiable) {
            case VoltageRegulationHolder<?> h when "localTargetV".equals(attribute) -> () -> h.setLocalTargetV(asDouble(old));
            case VoltageRegulationHolder<?> h when "localTargetQ".equals(attribute) -> () -> h.setLocalTargetQ(asDouble(old));
            case Load l when "p0".equals(attribute) -> () -> l.setP0(asDouble(old));
            case Load l when "q0".equals(attribute) -> () -> l.setQ0(asDouble(old));
            case BoundaryLine b when "p0".equals(attribute) -> () -> b.setP0(asDouble(old));
            case BoundaryLine b when "q0".equals(attribute) -> () -> b.setQ0(asDouble(old));
            case BoundaryLine b when "targetP".equals(attribute) -> () -> b.getGeneration().setTargetP(asDouble(old));
            case BoundaryLine b when "targetQ".equals(attribute) -> () -> b.getGeneration().setTargetQ(asDouble(old));
            case BoundaryLine b when "targetV".equals(attribute) -> () -> b.getGeneration().setTargetV(asDouble(old));
            case BoundaryLine b when "voltageRegulationOn".equals(attribute) -> () -> b.getGeneration().setVoltageRegulationOn((Boolean) old);
            case Generator g when "targetP".equals(attribute) -> () -> g.setTargetP(asDouble(old));
            case Battery b when "targetP".equals(attribute) -> () -> b.setTargetP(asDouble(old));
            case AcDcConverter<?> c when "targetP".equals(attribute) -> () -> c.setTargetP(asDouble(old));
            case AcDcConverter<?> c when "targetVdc".equals(attribute) -> () -> c.setTargetVdc(asDouble(old));
            case AcDcConverter<?> c when "controlMode".equals(attribute) -> () -> c.setControlMode((AcDcConverter.ControlMode) old);
            case LineCommutatedConverter c when "powerFactor".equals(attribute) -> () -> c.setPowerFactor(asDouble(old));
            case ShuntCompensator s when "sectionCount".equals(attribute) -> () -> s.setSectionCount((Integer) old);
            case ShuntCompensator s when "solvedSectionCount".equals(attribute) && old == null -> s::unsetSolvedSectionCount;
            case ShuntCompensator s when "solvedSectionCount".equals(attribute) -> () -> s.setSolvedSectionCount((Integer) old);
            case LccConverterStation s when "powerFactor".equals(attribute) -> () -> s.setPowerFactor(((Number) old).floatValue());
            case HvdcConverterStation<?> s when "lossFactor".equals(attribute) -> () -> s.setLossFactor(((Number) old).floatValue());
            case HvdcLine h when "activePowerSetpoint".equals(attribute) -> () -> h.setActivePowerSetpoint(asDouble(old));
            case HvdcLine h when "maxP".equals(attribute) -> () -> h.setMaxP(asDouble(old));
            case HvdcLine h when "convertersMode".equals(attribute) -> () -> h.setConvertersMode((HvdcLine.ConvertersMode) old);
            case Area a when "interchangeTarget".equals(attribute) -> () -> a.setInterchangeTarget(asDouble(old));
            // The undo sets back the kept case date and forecast distance
            case Network n when "caseDate".equals(attribute) || "forecastDistance".equals(attribute) -> NOTHING;
            case Switch s when "open".equals(attribute) -> () -> s.setOpen((Boolean) old);
            case DcSwitch s when "open".equals(attribute) -> () -> s.setOpen((Boolean) old);
            // The attributes of an EQ apply
            case Line l when "r".equals(attribute) -> () -> l.setR(asDouble(old));
            case Line l when "x".equals(attribute) -> () -> l.setX(asDouble(old));
            case Line l when "g1".equals(attribute) -> () -> l.setG1(asDouble(old));
            case Line l when "g2".equals(attribute) -> () -> l.setG2(asDouble(old));
            case Line l when "b1".equals(attribute) -> () -> l.setB1(asDouble(old));
            case Line l when "b2".equals(attribute) -> () -> l.setB2(asDouble(old));
            case BoundaryLine b when "r".equals(attribute) -> () -> b.setR(asDouble(old));
            case BoundaryLine b when "x".equals(attribute) -> () -> b.setX(asDouble(old));
            case BoundaryLine b when "g".equals(attribute) -> () -> b.setG(asDouble(old));
            case BoundaryLine b when "b".equals(attribute) -> () -> b.setB(asDouble(old));
            case TwoWindingsTransformer t when "r".equals(attribute) -> () -> t.setR(asDouble(old));
            case TwoWindingsTransformer t when "x".equals(attribute) -> () -> t.setX(asDouble(old));
            case TwoWindingsTransformer t when "g".equals(attribute) -> () -> t.setG(asDouble(old));
            case TwoWindingsTransformer t when "b".equals(attribute) -> () -> t.setB(asDouble(old));
            case ThreeWindingsTransformer t when attribute.matches("leg[123]\\.r") -> () -> leg(t, attribute.substring(3, 4)).setR(asDouble(old));
            case ThreeWindingsTransformer t when attribute.matches("leg[123]\\.x") -> () -> leg(t, attribute.substring(3, 4)).setX(asDouble(old));
            case ThreeWindingsTransformer t when attribute.matches("leg[123]\\.g") -> () -> leg(t, attribute.substring(3, 4)).setG(asDouble(old));
            case ThreeWindingsTransformer t when attribute.matches("leg[123]\\.b") -> () -> leg(t, attribute.substring(3, 4)).setB(asDouble(old));
            case VoltageLevel v when "lowVoltageLimit".equals(attribute) -> () -> v.setLowVoltageLimit(asDouble(old));
            case VoltageLevel v when "highVoltageLimit".equals(attribute) -> () -> v.setHighVoltageLimit(asDouble(old));
            default -> null;
        };
    }

    private static ThreeWindingsTransformer.Leg leg(ThreeWindingsTransformer twt, String number) {
        return twt.getLeg(ThreeSides.valueOf(Integer.parseInt(number)));
    }

    /**
     * The undo of a limits event, or null if its old value is unknown.
     * The old value is a record with the group id, the value, and the acceptable duration of a temporary limit.
     */
    private static Runnable undoOfLimits(Identifiable<?> identifiable, String number, LimitType limitType, boolean permanent, Object oldValue) {
        Runnable undo;
        try {
            OperationalLimitsGroup group = limitsGroup(identifiable, number, (String) component(oldValue, "groupId"));
            Object old = component(oldValue, "value");
            if (permanent) {
                undo = () -> group.getLoadingLimits(limitType).orElseThrow().setPermanentLimit(asDouble(old));
            } else {
                int duration = (Integer) component(oldValue, "acceptableDuration");
                undo = () -> group.getLoadingLimits(limitType).orElseThrow().setTemporaryLimitValue(duration, asDouble(old));
            }
        } catch (ClassCastException | IllegalArgumentException e) {
            undo = null;
        }
        return undo;
    }

    /**
     * The limits group of a limits attribute: no number for a boundary line, the side of a branch or the number of a leg.
     */
    private static OperationalLimitsGroup limitsGroup(Identifiable<?> identifiable, String number, String groupId) {
        Optional<OperationalLimitsGroup> group = switch (identifiable) {
            case BoundaryLine b -> b.getOperationalLimitsGroup(groupId);
            case Branch<?> b when "1".equals(number) -> b.getOperationalLimitsGroup1(groupId);
            case Branch<?> b -> b.getOperationalLimitsGroup2(groupId);
            case ThreeWindingsTransformer t -> leg(t, number).getOperationalLimitsGroup(groupId);
            default -> Optional.empty();
        };
        return group.orElseThrow(() -> new IllegalArgumentException("No limits group " + groupId + " of " + identifiable.getId()));
    }

    // The given component of an old value that is a record of iidm-impl
    private static Object component(Object oldValue, String name) {
        Object value = null;
        boolean found = false;
        if (oldValue instanceof Record oldRecord) {
            for (RecordComponent recordComponent : oldRecord.getClass().getRecordComponents()) {
                if (recordComponent.getName().equals(name)) {
                    value = invoke(recordComponent, oldRecord);
                    found = true;
                }
            }
        }
        if (!found) {
            throw new IllegalArgumentException("No component " + name + " in " + oldValue);
        }
        return value;
    }

    private static Object invoke(RecordComponent recordComponent, Record oldRecord) {
        try {
            return recordComponent.getAccessor().invoke(oldRecord);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static double asDouble(Object value) {
        return value == null ? Double.NaN : ((Number) value).doubleValue();
    }
}
