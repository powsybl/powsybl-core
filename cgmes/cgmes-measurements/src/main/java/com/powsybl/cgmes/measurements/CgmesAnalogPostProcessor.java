/**
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.measurements;

import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.extensions.*;
import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.stream.Collectors;

import static com.powsybl.cgmes.conversion.Conversion.ALIAS_TERMINAL_BOUNDARY;
import static com.powsybl.cgmes.conversion.Conversion.getOperationalLimitPropertyName;
import static com.powsybl.iidm.network.extensions.Measurement.Type.*;

/**
 * @author Miora Ralambotiana {@literal <miora.ralambotiana at rte-france.com>}
 * @author Šime Pavlić {@literal <sime.pavlic at kickstage.com>}
 */
public final class CgmesAnalogPostProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(CgmesAnalogPostProcessor.class);

    /** The decimal exponent of each CGMES unit multiplier. */
    private static final Map<String, Integer> UNIT_MULTIPLIER_EXPONENTS = Map.ofEntries(
            Map.entry("UnitMultiplier.y", -24),
            Map.entry("UnitMultiplier.z", -21),
            Map.entry("UnitMultiplier.a", -18),
            Map.entry("UnitMultiplier.f", -15),
            Map.entry("UnitMultiplier.p", -12),
            Map.entry("UnitMultiplier.n", -9),
            Map.entry("UnitMultiplier.micro", -6),
            Map.entry("UnitMultiplier.m", -3),
            Map.entry("UnitMultiplier.c", -2),
            Map.entry("UnitMultiplier.d", -1),
            Map.entry("UnitMultiplier.none", 0),
            Map.entry("UnitMultiplier.da", 1),
            Map.entry("UnitMultiplier.h", 2),
            Map.entry("UnitMultiplier.k", 3),
            Map.entry("UnitMultiplier.M", 6),
            Map.entry("UnitMultiplier.G", 9),
            Map.entry("UnitMultiplier.T", 12),
            Map.entry("UnitMultiplier.P", 15),
            Map.entry("UnitMultiplier.E", 18),
            Map.entry("UnitMultiplier.Z", 21),
            Map.entry("UnitMultiplier.Y", 24));

    /** The decimal exponent that converts a value from a CGMES unit to the unit that IIDM uses for the same quantity: MW, MVar, MVA or kV. */
    private static final Map<String, Integer> UNIT_SYMBOL_EXPONENTS = Map.of(
            "UnitSymbol.W", -6,
            "UnitSymbol.VAr", -6,
            "UnitSymbol.VA", -6,
            "UnitSymbol.V", -3);

    /**
     * @deprecated use {@link #process(Network, PropertyBag, PropertyBag, Map, Map)} instead.
     */
    @Deprecated(since = "6.7.1")
    public static void process(Network network, String id, String terminalId, String powerSystemResourceId,
            String measurementType, PropertyBags bays, Map<String, String> typesMapping) {

        Map<String, PropertyBag> m = bays.stream().collect(Collectors.toMap(b -> b.getId("Bay"), b -> b));
        process(network, id, terminalId, powerSystemResourceId, measurementType, m, typesMapping);
    }

    /**
     * @deprecated use {@link #process(Network, PropertyBag, PropertyBag, Map, Map)} instead.
     */
    @Deprecated(since = "7.6.0")
    public static void process(Network network, String id, String terminalId,
            String powerSystemResourceId, String measurementType,
            Map<String, PropertyBag> idToBayBag, Map<String, String> typesMapping) {
        attach(network, id, terminalId, powerSystemResourceId, measurementType, idToBayBag, typesMapping);
    }

    /**
     * Creates a measurement on the connectable that the Analog is attached to, and sets the value of the measurement.
     * When the Analog is attached to another element, its identifier is stored in a property and no measurement is created.
     *
     * @param network the network that contains the equipment
     * @param analog the Analog, as one element of the result of {@link CgmesMeasurementsModel#analogs()}
     * @param analogValue the value to set, as one element of the result of {@link CgmesMeasurementsModel#analogValues()}, or null to set no value
     * @param idToBayBag the bays, by identifier
     * @param typesMapping the IIDM measurement type for each CGMES measurement type that is not recognized by name
     */
    public static void process(Network network, PropertyBag analog, PropertyBag analogValue,
            Map<String, PropertyBag> idToBayBag, Map<String, String> typesMapping) {
        String terminalId = analog.getId("Terminal");
        String measurementType = analog.getId("type");
        Measurement measurement = attach(network, analog.getId("Analog"), terminalId,
                analog.getId("powerSystemResource"), measurementType, idToBayBag, typesMapping);
        if (measurement == null || analogValue == null) {
            return;
        }
        if (isAtBoundarySide(network, terminalId)) {
            LOG.warn("Ignored value of {} {}: terminal {} is at the boundary side of a boundary line", measurementType, measurement.getId(), terminalId);
            return;
        }
        // the type of the measurement is not used here: it is OTHER for a power on a branch whose side is not known
        Measurement.Type type = getType(measurementType, typesMapping);
        setValue(measurement, analog, analogValue, type == ACTIVE_POWER || type == REACTIVE_POWER);
    }

    /** A boundary line has one terminal in IIDM. A value at its boundary side would be read as a value at that terminal. */
    private static boolean isAtBoundarySide(Network network, String terminalId) {
        if (terminalId == null) {
            return false;
        }
        Identifiable<?> identifiable = network.getIdentifiable(terminalId);
        return identifiable != null && identifiable.getAliasType(terminalId).filter(ALIAS_TERMINAL_BOUNDARY::equals).isPresent();
    }

    /** Returns the created measurement, or null when the Analog is not attached to a connectable. */
    private static Measurement attach(Network network, String id, String terminalId,
            String powerSystemResourceId, String measurementType,
            Map<String, PropertyBag> idToBayBag, Map<String, String> typesMapping) {
        if (terminalId != null) {
            Identifiable<?> identifiable = network.getIdentifiable(terminalId);
            if (identifiable != null) {
                return createMeas(identifiable, id, terminalId, measurementType, typesMapping);
            }
            LOG.warn("Ignored terminal {} of {} {}: not found", terminalId, measurementType, id);
        }
        Identifiable<?> identifiable = network.getIdentifiable(powerSystemResourceId);
        if (identifiable != null) {
            return createMeas(identifiable, id, terminalId, measurementType, typesMapping);
        }
        PropertyBag bay = idToBayBag.get(powerSystemResourceId);
        if (bay != null) {
            String voltageLevelId = bay.getId("VoltageLevel");
            LOG.info("Power resource system {} of Analog {} is a Bay: Analog is attached to the associated voltage level {}",
                    powerSystemResourceId, id, voltageLevelId);
            VoltageLevel voltageLevel = network.getVoltageLevel(voltageLevelId);
            if (voltageLevel == null) {
                LOG.warn("Ignored {} {}: associated voltage level {} not found", measurementType, id, voltageLevelId);
                return null;
            }
            voltageLevel.setProperty(getOperationalLimitPropertyName(measurementType), id);
        } else {
            LOG.warn("Ignored {} {}: attached power system resource {} not found", measurementType, id, powerSystemResourceId);
        }
        return null;
    }

    private static Measurement createMeas(Identifiable<?> identifiable, String id, String terminalId, String measurementType, Map<String, String> typesMapping) {
        if (identifiable instanceof Connectable) {
            Connectable<?> c = (Connectable<?>) identifiable;
            Measurements meas = c.getExtension(Measurements.class);
            if (meas == null) {
                c.newExtension(MeasurementsAdder.class).add();
                meas = c.getExtension(Measurements.class);
            }
            Measurement.Type type = getType(measurementType, typesMapping);
            ThreeSides side = null;
            MeasurementAdder adder = meas.newMeasurement()
                    .setValid(false)
                    .setId(id);
            if (!(c instanceof Injection)) {
                side = getSide(terminalId, c);
            }
            if (type != OTHER && side == null && !(c instanceof Injection)) {
                adder.setType(OTHER);
            } else {
                adder.setType(type);
            }
            adder.setSide(side);
            Measurement measurement = adder.add();
            measurement.putProperty("cgmesType", measurementType);
            return measurement;
        }
        identifiable.setProperty(getOperationalLimitPropertyName(measurementType), id);
        return null;
    }

    /**
     * Sets the value in the unit and with the sign that IIDM uses at a terminal. An active or a reactive
     * power is positive when it flows into the equipment.
     *
     * <p>The sensor accuracy is kept as a property. CGMES defines it as a percentage of the sensor maximum,
     * so it is not a standard deviation.
     */
    private static void setValue(Measurement measurement, PropertyBag analog, PropertyBag analogValue, boolean power) {
        double value = toIidmUnit(analogValue.asDouble("value"), analog.getLocal("unitMultiplier"), analog.getLocal("unitSymbol"));
        if (Double.isNaN(value)) {
            LOG.warn("Ignored value {} of {} {}: the value is not a number or its unit multiplier {} is not recognized", analogValue.get("value"),
                    measurement.getProperty("cgmesType"), measurement.getId(), analog.getLocal("unitMultiplier"));
            return;
        }
        if (power && !analog.asBoolean("positiveFlowIn", true)) {
            value = -value;
        }
        measurement.setValueAndValidity(value, !"Validity.INVALID".equals(analogValue.getLocal("validity")));
        String sensorAccuracy = analogValue.get("sensorAccuracy");
        if (sensorAccuracy != null) {
            measurement.putProperty("cgmesSensorAccuracy", sensorAccuracy);
        }
    }

    /** Returns NaN for a unit multiplier that is not recognized, so that no wrong value is set. */
    private static double toIidmUnit(double value, String unitMultiplier, String unitSymbol) {
        Integer multiplierExponent = unitMultiplier == null ? Integer.valueOf(0) : UNIT_MULTIPLIER_EXPONENTS.get(unitMultiplier);
        if (multiplierExponent == null) {
            return Double.NaN;
        }
        // one multiplication or one division by a power of ten: 114.7 with the multiplier M and the symbol W stays 114.7
        int exponent = multiplierExponent + (unitSymbol == null ? 0 : UNIT_SYMBOL_EXPONENTS.getOrDefault(unitSymbol, 0));
        double scaled = exponent >= 0 ? value * Math.pow(10, exponent) : value / Math.pow(10, -exponent);
        return "UnitSymbol.rad".equals(unitSymbol) ? Math.toDegrees(scaled) : scaled;
    }

    private static Measurement.Type getType(String measurementType, Map<String, String> typesMapping) {
        switch (measurementType) {
            case "ThreePhaseActivePower":
            case "ActivePower":
                return ACTIVE_POWER;
            case "Angle":
                return ANGLE;
            case "ApparentPower":
                return APPARENT_POWER;
            case "Current":
                return CURRENT;
            case "Frequency":
                return FREQUENCY;
            case "ThreePhaseReactivePower":
            case "ReactivePower":
                return REACTIVE_POWER;
            case "PhaseVoltage":
            case "Voltage":
                return VOLTAGE;
            default:
                String iidmType = typesMapping.get(measurementType);
                if (iidmType != null) {
                    return Measurement.Type.valueOf(iidmType);
                }
                return OTHER;
        }
    }

    private static ThreeSides getSide(String terminalId, Connectable<?> c) {
        if (terminalId != null) {
            String terminalType = c.getAliasType(terminalId).orElse(null);
            if (terminalType != null) {
                if (terminalType.endsWith("1")) {
                    return ThreeSides.ONE;
                } else if (terminalType.endsWith("2")) {
                    return ThreeSides.TWO;
                } else if (terminalType.endsWith("3")) {
                    return ThreeSides.THREE;
                }
            }
        }
        return null;
    }

    private CgmesAnalogPostProcessor() {
    }
}
