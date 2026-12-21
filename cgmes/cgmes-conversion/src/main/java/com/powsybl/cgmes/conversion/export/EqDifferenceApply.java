/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.cgmes.conversion.Conversion;
import com.powsybl.cgmes.conversion.export.SshDifferenceStatements.CurrentObjects;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.cgmes.model.statement.CgmesObject;
import com.powsybl.cgmes.model.statement.CgmesObjectChange;
import com.powsybl.cgmes.model.statement.CgmesProperty;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.exceptions.UncheckedXmlStreamException;
import com.powsybl.iidm.network.*;

import javax.xml.stream.XMLStreamException;
import java.util.*;
import java.util.function.DoubleConsumer;

/**
 * The apply of the changes of an EQ difference to a network with the IIDM setters, only on the identifiables of the changes.
 * The apply sets r and x of the impedances, the values of the limits and the voltage limits,
 * and it replaces the limits of a limit set when the difference adds and removes limit values for a new duration of a temporary limit.
 * It also sets the CGMES import properties of these values, if the network has them.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class EqDifferenceApply {

    private static final Set<String> LIMIT_VALUE_CLASSES = Set.of(CgmesNames.CURRENT_LIMIT, CgmesNames.ACTIVE_POWER_LIMIT, CgmesNames.APPARENT_POWER_LIMIT);

    private final Network network;
    private final CgmesExportContext context;
    private final Map<String, Identifiable<?>> lineSegments = new HashMap<>();
    private final Map<String, VoltageLevel> voltageLevels = new HashMap<>();
    private final Map<String, Winding> windings = new HashMap<>();
    private final Map<String, LimitValue> limitValues = new HashMap<>();
    private final Map<String, Integer> temporaryLimitDurations = new HashMap<>();
    private final Map<String, CgmesObject> currentObjects = new HashMap<>();
    private final Set<Identifiable<?>> identifiables = new LinkedHashSet<>();
    private Map<String, Set<Identifiable<?>>> identifiablesByEqObjectId;

    private final Map<String, LimitsReplacement> replacements = new LinkedHashMap<>();
    private final Map<Winding, Map<String, CgmesObject>> changedWindings = new LinkedHashMap<>();
    private final List<Runnable> setters = new ArrayList<>();

    private EqDifferenceApply(Network network, CgmesExportContext context) {
        this.network = network;
        this.context = context;
    }

    /**
     * Check the changes of the plan of an EQ difference against the network, and make the setters. The network does not change.
     *
     * @throws PowsyblException if the apply can not set a changed value
     */
    public static EqDifferenceApply of(Network network, CgmesExportContext context, List<CgmesObjectChange> changes) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(context);
        Objects.requireNonNull(changes);
        EqDifferenceApply apply = new EqDifferenceApply(network, context);
        apply.findTargets(changes);
        for (CgmesObjectChange change : changes) {
            if (change.isAdditionOrRemoval()) {
                apply.additionOrRemoval(change);
            } else {
                apply.change(change);
            }
        }
        apply.replacements.values().forEach(LimitsReplacement::check);
        apply.changedWindings.forEach(apply::windingSetters);
        return apply;
    }

    /**
     * Get the limits groups that the apply changes. The apply can change their properties, that send no event.
     */
    public Set<OperationalLimitsGroup> limitsGroups() {
        Set<OperationalLimitsGroup> limitsGroups = new LinkedHashSet<>();
        replacements.values().forEach(replacement -> limitsGroups.add(replacement.limitValue.group));
        limitValues.values().forEach(limitValue -> limitsGroups.add(limitValue.group));
        return limitsGroups;
    }

    /**
     * Set the values of the changes: first the replaced limits, then the other values.
     */
    public void apply() {
        replacements.values().forEach(LimitsReplacement::apply);
        setters.forEach(Runnable::run);
    }

    /**
     * Find the identifiables of the subjects, and the IIDM element of each of their EQ objects.
     */
    private void findTargets(List<CgmesObjectChange> changes) {
        for (CgmesObjectChange change : changes) {
            CgmesObject object = change.reverse() != null ? change.reverse() : change.forward();
            Identifiable<?> identifiable = CurrentObjects.ids(object.subject()).stream().map(network::getIdentifiable).filter(Objects::nonNull).findFirst().orElse(null);
            if (identifiable != null) {
                identifiables.add(identifiable);
            } else {
                identifiables.addAll(eqIdentifiables(object.subject()));
            }
            // The limit type of an added limit value can be a limit type of other identifiables
            if (change.reverse() == null && LIMIT_VALUE_CLASSES.contains(object.type())) {
                String limitType = value(object, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_TYPE);
                identifiables.addAll(eqIdentifiables(limitType.startsWith("#") ? limitType.substring(1) : limitType));
            }
        }
        for (Identifiable<?> identifiable : identifiables) {
            addTargets(identifiable);
        }
        try {
            EquipmentExport.exportObjects(network, identifiables, cgmesObject -> currentObjects.put(cgmesObject.subject(), cgmesObject), context);
        } catch (XMLStreamException e) {
            throw new UncheckedXmlStreamException(e);
        }
    }

    private Set<Identifiable<?>> eqIdentifiables(String subject) {
        if (identifiablesByEqObjectId == null) {
            identifiablesByEqObjectId = EquipmentExport.identifiablesByEqObjectId(network, context);
        }
        return CurrentObjects.ids(subject).stream()
            .map(identifiablesByEqObjectId::get)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(Set.of());
    }

    private void addTargets(Identifiable<?> identifiable) {
        switch (identifiable) {
            case Line line -> {
                lineSegments.put(context.getNamingStrategy().getCgmesId(line), line);
                addLimits(line, EquipmentExport.exportedLimitsGroups(line, TwoSides.ONE, context), line.getTerminal1());
                addLimits(line, EquipmentExport.exportedLimitsGroups(line, TwoSides.TWO, context), line.getTerminal2());
            }
            case TieLine tieLine -> {
                addTargets(tieLine.getBoundaryLine1());
                addTargets(tieLine.getBoundaryLine2());
            }
            case BoundaryLine boundaryLine -> {
                lineSegments.put(context.getNamingStrategy().getCgmesId(boundaryLine), boundaryLine);
                addLimits(boundaryLine, EquipmentExport.exportedLimitsGroups(boundaryLine, context), boundaryLine.getTerminal());
            }
            case TwoWindingsTransformer twt -> {
                double a0 = twt.getRatedU1() / twt.getRatedU2();
                Map<String, Double> scales = new LinkedHashMap<>();
                scales.put(context.getNamingStrategy().getCgmesIdFromAlias(twt, Conversion.ALIAS_TRANSFORMER_END1), a0 * a0);
                scales.put(context.getNamingStrategy().getCgmesIdFromAlias(twt, Conversion.ALIAS_TRANSFORMER_END2), 1.0);
                addWinding(new Winding(twt::setR, twt::setX, scales));
                addLimits(twt, EquipmentExport.exportedLimitsGroups(twt, TwoSides.ONE, context), twt.getTerminal1());
                addLimits(twt, EquipmentExport.exportedLimitsGroups(twt, TwoSides.TWO, context), twt.getTerminal2());
            }
            case ThreeWindingsTransformer twt -> {
                for (ThreeWindingsTransformer.Leg leg : List.of(twt.getLeg1(), twt.getLeg2(), twt.getLeg3())) {
                    String legNumber = String.valueOf(leg.getSide().getNum());
                    double a0 = leg.getRatedU() / twt.getRatedU0();
                    String endId = context.getNamingStrategy().getCgmesIdFromAlias(twt, CgmesExportUtil.getTransformerEndAliasType(legNumber));
                    addWinding(new Winding(leg::setR, leg::setX, Map.of(endId, a0 * a0)));
                    addLimits(twt, EquipmentExport.exportedLimitsGroups(leg, context), leg.getTerminal());
                }
            }
            case VoltageLevel voltageLevel -> voltageLevels.put(context.getNamingStrategy().getCgmesId(voltageLevel), voltageLevel);
            default -> {
                // An EQ difference changes no EQ object of the other identifiables
            }
        }
    }

    private void addWinding(Winding winding) {
        winding.scales.keySet().forEach(endId -> windings.put(endId, winding));
    }

    private void addLimits(Identifiable<?> identifiable, Collection<OperationalLimitsGroup> limitsGroups, Terminal terminal) {
        String terminalId = CgmesExportUtil.getTerminalId(terminal, context);
        for (OperationalLimitsGroup limitsGroup : limitsGroups) {
            String operationalLimitSetId = EquipmentExport.operationalLimitSetId(limitsGroup, terminalId, context);
            for (LimitType limitType : List.of(LimitType.ACTIVE_POWER, LimitType.APPARENT_POWER, LimitType.CURRENT)) {
                Optional<LoadingLimits> limits = limitsGroup.getLoadingLimits(limitType).map(LoadingLimits.class::cast);
                if (limits.isPresent() && EquipmentExport.isExportedLoadingLimits(limits.get(), context)) {
                    for (EquipmentExport.OperationalLimitWithType operationalLimit : EquipmentExport.operationalLimits(CgmesExportUtil.loadingLimitClassName(limits.get()),
                            limits.get().getPermanentLimit(), limits.get().getTemporaryLimits(), operationalLimitSetId, network, context)) {
                        Integer duration = operationalLimit.type().isInfiniteDuration() ? null : operationalLimit.type().acceptableDuration();
                        limitValues.put(operationalLimit.limit().rdfId(), new LimitValue(identifiable, limitsGroup, limitType, operationalLimit.limit().className(),
                            CgmesExportUtil.toRdfAbout(operationalLimitSetId, context), duration));
                        if (duration != null) {
                            temporaryLimitDurations.put(CgmesExportUtil.toRdfAbout(operationalLimit.type().rdfId(), context), duration);
                        }
                    }
                }
            }
        }
    }

    /**
     * The setters of a changed object. Each changed value must be a value that the apply sets.
     */
    private void change(CgmesObjectChange change) {
        CgmesObject forward = change.forward();
        String subject = change.subject();
        Set<String> changed = changedPredicates(change.reverse(), forward);
        String id = CurrentObjects.ids(subject).stream()
            .filter(i -> lineSegments.containsKey(i) || voltageLevels.containsKey(i) || windings.containsKey(i) || limitValues.containsKey(i))
            .findFirst()
            .orElseThrow(() -> new PowsyblException("the network has no element for the " + forward.type() + " " + subject));
        switch (forward.type()) {
            case CgmesNames.AC_LINE_SEGMENT -> lineSegmentSetters(lineSegments.get(id), forward, changed);
            case CgmesNames.VOLTAGE_LEVEL -> voltageLevelSetters(voltageLevels.get(id), forward, changed);
            case CgmesNames.POWER_TRANSFORMER_END -> {
                checkSupported(forward, changed, Set.of(CgmesNames.POWER_TRANSFORMER_END_R, CgmesNames.POWER_TRANSFORMER_END_X));
                changedWindings.computeIfAbsent(windings.get(id), w -> new HashMap<>()).put(id, forward);
            }
            default -> limitValueSetters(limitValues.get(id), forward, changed);
        }
    }

    private static Set<String> changedPredicates(CgmesObject reverse, CgmesObject forward) {
        Map<String, String> reverseValues = new HashMap<>();
        reverse.properties().forEach(property -> reverseValues.put(property.predicate(), property.object()));
        Map<String, String> forwardValues = new HashMap<>();
        forward.properties().forEach(property -> forwardValues.put(property.predicate(), property.object()));
        Set<String> predicates = new TreeSet<>(reverseValues.keySet());
        predicates.addAll(forwardValues.keySet());
        predicates.removeIf(predicate -> CgmesProperty.sameObject(reverseValues.get(predicate), forwardValues.get(predicate)));
        return predicates;
    }

    private static void checkSupported(CgmesObject forward, Set<String> changed, Set<String> supported) {
        for (String predicate : changed) {
            if (!supported.contains(predicate)) {
                throw new PowsyblException("the apply can not set " + predicate + " of the " + forward.type() + " " + forward.subject()
                    + ": an EQ difference sets only r and x of the impedances, the values of the limits and the voltage limits");
            }
        }
    }

    private void lineSegmentSetters(Identifiable<?> identifiable, CgmesObject forward, Set<String> changed) {
        checkSupported(forward, changed, Set.of(CgmesNames.AC_LINE_SEGMENT_R, CgmesNames.AC_LINE_SEGMENT_X));
        double r = asDouble(forward, CgmesNames.AC_LINE_SEGMENT_R);
        double x = asDouble(forward, CgmesNames.AC_LINE_SEGMENT_X);
        if (identifiable instanceof Line line) {
            setters.add(() -> line.setR(r).setX(x));
        } else {
            BoundaryLine boundaryLine = (BoundaryLine) identifiable;
            setters.add(() -> boundaryLine.setR(r).setX(x));
        }
    }

    /**
     * The new value of a winding is the sum of the values of its ends, each one divided by the scale of the EQ export.
     */
    private void windingSetters(Winding winding, Map<String, CgmesObject> changedEnds) {
        double r = 0.0;
        double x = 0.0;
        for (Map.Entry<String, Double> end : winding.scales.entrySet()) {
            CgmesObject endObject = changedEnds.containsKey(end.getKey()) ? changedEnds.get(end.getKey()) : currentObjects.get(end.getKey());
            r += asDouble(endObject, CgmesNames.POWER_TRANSFORMER_END_R) / end.getValue();
            x += asDouble(endObject, CgmesNames.POWER_TRANSFORMER_END_X) / end.getValue();
        }
        double newR = r;
        double newX = x;
        setters.add(() -> {
            winding.setR.accept(newR);
            winding.setX.accept(newX);
        });
    }

    /**
     * A voltage limit that the target does not give is undefined. The order of the setters keeps the low limit under the high limit.
     */
    private void voltageLevelSetters(VoltageLevel voltageLevel, CgmesObject forward, Set<String> changed) {
        checkSupported(forward, changed, Set.of(CgmesNames.VOLTAGE_LEVEL_LOW_VOLTAGE_LIMIT, CgmesNames.VOLTAGE_LEVEL_HIGH_VOLTAGE_LIMIT));
        double low = asDouble(forward, CgmesNames.VOLTAGE_LEVEL_LOW_VOLTAGE_LIMIT);
        double high = asDouble(forward, CgmesNames.VOLTAGE_LEVEL_HIGH_VOLTAGE_LIMIT);
        setters.add(() -> {
            if (!Double.isNaN(voltageLevel.getLowVoltageLimit()) && high < voltageLevel.getLowVoltageLimit()) {
                voltageLevel.setLowVoltageLimit(low).setHighVoltageLimit(high);
            } else {
                voltageLevel.setHighVoltageLimit(high).setLowVoltageLimit(low);
            }
            // The import writes the voltage limit properties for each defined limit
            boolean imported = "CGMES".equals(voltageLevel.getNetwork().getSourceFormat());
            setProperty(voltageLevel, Conversion.PROPERTY_HIGH_VOLTAGE_LIMIT, high, imported);
            setProperty(voltageLevel, Conversion.PROPERTY_NORMAL_VALUE_HIGH_VOLTAGE_LIMIT, high, false);
            setProperty(voltageLevel, Conversion.PROPERTY_LOW_VOLTAGE_LIMIT, low, imported);
            setProperty(voltageLevel, Conversion.PROPERTY_NORMAL_VALUE_LOW_VOLTAGE_LIMIT, low, false);
        });
    }

    /**
     * Set the import property to the new value, or remove it if the value is undefined.
     * The property changes only if the voltage level has it, or if it is always written.
     */
    private static void setProperty(VoltageLevel voltageLevel, String name, double value, boolean always) {
        if (voltageLevel.hasProperty(name) && Double.isNaN(value)) {
            voltageLevel.removeProperty(name);
        } else if (!Double.isNaN(value) && (always || voltageLevel.hasProperty(name))) {
            voltageLevel.setProperty(name, String.valueOf(value));
        }
    }

    private void limitValueSetters(LimitValue limitValue, CgmesObject forward, Set<String> changed) {
        String valuePredicate = valuePredicate(limitValue.className);
        checkSupported(forward, changed, Set.of(valuePredicate));
        double value = asDouble(forward, valuePredicate);
        setters.add(() -> {
            LoadingLimits limits = limitValue.group.getLoadingLimits(limitValue.limitType).orElseThrow();
            if (limitValue.duration == null) {
                limits.setPermanentLimit(value);
            } else {
                limits.setTemporaryLimitValue(limitValue.duration, value);
            }
            String property = Conversion.getOperationalLimitPropertyName(limitValue.className, limitValue.duration == null,
                Objects.requireNonNullElse(limitValue.duration, 0), CgmesNames.NORMAL_VALUE);
            if (limitValue.group.hasProperty(property)) {
                limitValue.group.setProperty(property, String.valueOf(value));
            }
        });
    }

    /**
     * An added limit type gives its duration. An added or removed limit value changes the limits of its limit set.
     */
    private void additionOrRemoval(CgmesObjectChange change) {
        if (change.reverse() == null && CgmesNames.OPERATIONAL_LIMIT_TYPE.equals(change.forward().type())) {
            String duration = value(change.forward(), CgmesNames.OPERATIONAL_LIMIT_TYPE_ACCEPTABLE_DURATION);
            if (duration != null) {
                temporaryLimitDurations.put("#" + change.forward().subject(), (int) Double.parseDouble(duration));
            }
        } else if (change.reverse() == null) {
            String limitSet = value(change.forward(), CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_SET);
            replacement(change.forward().type(), limitSet, change.forward().subject()).added.add(change.forward());
        } else if (LIMIT_VALUE_CLASSES.contains(change.reverse().type())) {
            String id = CurrentObjects.ids(change.subject()).stream().filter(limitValues::containsKey).findFirst()
                .orElseThrow(() -> new PowsyblException("the network has no element for the " + change.reverse().type() + " " + change.subject()));
            LimitValue limitValue = limitValues.get(id);
            if (limitValue.duration == null) {
                throw new PowsyblException("the apply can not remove the permanent limit " + change.subject());
            }
            replacement(limitValue.className, limitValue.limitSet, change.subject()).removed.add(limitValue);
        }
        // A removed limit type is not in the network: the limit values give the durations
    }

    private LimitsReplacement replacement(String className, String limitSet, String subject) {
        LimitValue limitValue = limitValues.values().stream()
            .filter(v -> v.className.equals(className) && v.limitSet.equals(limitSet))
            .findFirst()
            .orElseThrow(() -> new PowsyblException("the network has no " + className + " limits in the limit set " + limitSet + " of " + subject));
        return replacements.computeIfAbsent(className + " " + limitSet, k -> new LimitsReplacement(limitValue));
    }

    private String valuePredicate(String className) {
        return className + "." + (context.getCimVersion() == 16 ? CgmesNames.VALUE : CgmesNames.NORMAL_VALUE);
    }

    private static String value(CgmesObject cgmesObject, String predicate) {
        return cgmesObject.properties().stream()
            .filter(property -> property.predicate().equals(predicate))
            .map(CgmesProperty::object)
            .findFirst()
            .orElse(null);
    }

    private static double asDouble(CgmesObject cgmesObject, String predicate) {
        String value = value(cgmesObject, predicate);
        return value != null ? Double.parseDouble(value) : Double.NaN;
    }

    /**
     * The impedance of a winding and the scale of the EQ export for each of its PowerTransformerEnd objects.
     */
    private record Winding(DoubleConsumer setR, DoubleConsumer setX, Map<String, Double> scales) {
    }

    /**
     * A limit value of the EQ export: the limits of a group, and the acceptable duration, null for the permanent limit.
     */
    private record LimitValue(Identifiable<?> identifiable, OperationalLimitsGroup group, LimitType limitType, String className, String limitSet, Integer duration) {
    }

    /**
     * The new limits of a limit set and class: the current limits, without the removed temporary limits, and with the added ones.
     */
    private final class LimitsReplacement {

        private final LimitValue limitValue;
        private final List<LimitValue> removed = new ArrayList<>();
        private final List<CgmesObject> added = new ArrayList<>();

        private LimitsReplacement(LimitValue limitValue) {
            this.limitValue = limitValue;
        }

        private int duration(CgmesObject addedLimitValue) {
            String limitType = value(addedLimitValue, CgmesNames.OPERATIONAL_LIMIT_OPERATIONAL_LIMIT_TYPE);
            Integer duration = temporaryLimitDurations.get(limitType);
            if (duration == null) {
                throw new PowsyblException("the apply can not add the limit value " + addedLimitValue.subject()
                    + ": its limit type " + limitType + " is not the limit type of a temporary limit");
            }
            return duration;
        }

        private void check() {
            added.forEach(this::duration);
        }

        private void apply() {
            OperationalLimitsGroup group = limitValue.group;
            LoadingLimits limits = group.getLoadingLimits(limitValue.limitType).orElseThrow();
            Set<Integer> removedDurations = new HashSet<>();
            removed.forEach(value -> removedDurations.add(value.duration));
            LoadingLimitsAdder<?, ?> adder = switch (limitValue.limitType) {
                case CURRENT -> group.newCurrentLimits();
                case ACTIVE_POWER -> group.newActivePowerLimits();
                default -> group.newApparentPowerLimits();
            };
            adder.setPermanentLimit(limits.getPermanentLimit());
            for (LoadingLimits.TemporaryLimit temporaryLimit : limits.getTemporaryLimits()) {
                if (!removedDurations.contains(temporaryLimit.getAcceptableDuration())) {
                    adder.beginTemporaryLimit()
                        .setName(temporaryLimit.getName())
                        .setAcceptableDuration(temporaryLimit.getAcceptableDuration())
                        .setValue(temporaryLimit.getValue())
                        .setFictitious(temporaryLimit.isFictitious())
                        .endTemporaryLimit();
                }
            }
            for (CgmesObject addedLimitValue : added) {
                adder.beginTemporaryLimit()
                    .setName(value(addedLimitValue, CgmesNames.IDENTIFIED_OBJECT_NAME))
                    .setAcceptableDuration(duration(addedLimitValue))
                    .setValue(asDouble(addedLimitValue, valuePredicate(limitValue.className)))
                    .endTemporaryLimit();
            }
            adder.add();
            setProperties(group, removedDurations);
        }

        /**
         * The import properties of the removed durations go, and the added durations get them, if the removed durations had them.
         */
        private void setProperties(OperationalLimitsGroup group, Set<Integer> removedDurations) {
            boolean hasProperties = false;
            for (int duration : removedDurations) {
                String idProperty = Conversion.getOperationalLimitPropertyName(limitValue.className, false, duration, CgmesNames.OPERATIONAL_LIMIT);
                hasProperties |= group.hasProperty(idProperty);
                group.removeProperty(idProperty);
                group.removeProperty(Conversion.getOperationalLimitPropertyName(limitValue.className, false, duration, CgmesNames.NORMAL_VALUE));
            }
            for (CgmesObject addedLimitValue : added) {
                int duration = duration(addedLimitValue);
                if (hasProperties) {
                    String id = addedLimitValue.subject().startsWith("_") ? addedLimitValue.subject().substring(1) : addedLimitValue.subject();
                    group.setProperty(Conversion.getOperationalLimitPropertyName(limitValue.className, false, duration, CgmesNames.OPERATIONAL_LIMIT), id);
                    group.setProperty(Conversion.getOperationalLimitPropertyName(limitValue.className, false, duration, CgmesNames.NORMAL_VALUE),
                        String.valueOf(asDouble(addedLimitValue, valuePredicate(limitValue.className))));
                }
            }
        }
    }
}
