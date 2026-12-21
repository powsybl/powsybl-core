/**
 * Copyright (c) 2016-2025, All partners of the iTesla project (http://www.itesla-project.eu/consortium)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.network;

import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.regulation.VoltageRegulation;
import com.powsybl.iidm.network.regulation.VoltageRegulationHolder;
import com.powsybl.iidm.network.util.NetworkReports;
import com.powsybl.iidm.network.util.VoltageRegulationUtils;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.ZonedDateTime;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static com.powsybl.iidm.network.ComponentConstants.MAX_RATE;
import static com.powsybl.iidm.network.ComponentConstants.MIN_RATE;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class ValidationUtil {

    public enum ActionOnError {
        THROW_EXCEPTION,
        LOG_ERROR,
        IGNORE,
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ValidationUtil.class);

    private static final String ACTIVE_POWER_SETPOINT = "active power setpoint";
    private static final String MAXIMUM_P = "maximum P";
    private static final String UNIQUE_REGULATING_TAP_CHANGER_MSG = "Only one regulating control enabled is allowed";
    private static final String VOLTAGE_REGULATOR_ON = "voltage regulator is on";
    private static final String VOLTAGE_SETPOINT = "voltage setpoint";

    private ValidationUtil() {
    }

    public static void checkAccessOfRemovedEquipment(String id, boolean removed) {
        if (removed) {
            throw new PowsyblException("Cannot access removed equipment " + id);
        }
    }

    public static void checkModifyOfRemovedEquipment(String id, boolean removed) {
        if (removed) {
            throw new PowsyblException("Cannot modify removed equipment " + id);
        }
    }

    public static void checkAccessOfRemovedEquipment(String id, boolean removed, String attribute) {
        if (removed) {
            throw new PowsyblException("Cannot access " + attribute + " of removed equipment " + id);
        }
    }

    public static void checkModifyOfRemovedEquipment(String id, boolean removed, String attribute) {
        if (removed) {
            throw new PowsyblException("Cannot modify " + attribute + " of removed equipment " + id);
        }
    }

    public static PowsyblException createUndefinedValueGetterException() {
        return new PowsyblException("This getter cannot be used if the value is not defined");
    }

    public static PowsyblException createUnsetMethodException() {
        return new PowsyblException("Unset method is not defined. Implement SCADA mode in order to use it");
    }

    private static ValidationException createInvalidValueException(Validable validable, double value, String valueName) {
        return createInvalidValueException(validable, value, valueName, null);
    }

    private static ValidationException createInvalidValueException(Validable validable, double value, String valueName, String reason) {
        String r = reason == null ? "" : " (" + reason + ")";
        return new ValidationException(validable, "invalid value (" + value + ") for " + valueName + r);
    }

    private static String createInvalidValueMessage(double value, String valueName, String reason) {
        return "invalid value (" + value + ") for " + valueName + (reason == null ? "" : " (" + reason + ")");
    }

    private static void logError(Validable validable, String message) {
        LOGGER.error("{}{}", validable.getMessageHeader(), message);
    }

    private static void throwExceptionOrLogError(Validable validable, String message, ActionOnError actionOnError,
                                                 Consumer<String> reporter) {
        if (actionOnError == ActionOnError.THROW_EXCEPTION) {
            throw new ValidationException(validable, message);
        }
        if (actionOnError == ActionOnError.LOG_ERROR) {
            logError(validable, message);
            reporter.accept(validable.getMessageHeader().id());
        }
    }

    private static void throwExceptionOrIgnore(Validable validable, String message, ActionOnError actionOnError) {
        if (actionOnError == ActionOnError.THROW_EXCEPTION) {
            throw new ValidationException(validable, message);
        }
    }

    public static void throwExceptionOrIgnore(Validable validable, String message, ValidationLevel validationLevel) {
        throwExceptionOrIgnore(validable, message, checkValidationActionOnError(validationLevel));
    }

    private static void throwExceptionOrLogErrorForInvalidValue(Validable validable, double value, String valueName, ActionOnError actionOnError,
                                                                Consumer<String> reporter) {
        throwExceptionOrLogErrorForInvalidValue(validable, value, valueName, null, actionOnError, reporter);
    }

    private static void throwExceptionOrLogErrorForInvalidValue(Validable validable, double value, String valueName, String reason, ActionOnError actionOnError,
                                                                Consumer<String> reporter) {
        if (actionOnError == ActionOnError.THROW_EXCEPTION) {
            throw createInvalidValueException(validable, value, valueName, reason);
        }
        if (actionOnError == ActionOnError.LOG_ERROR) {
            logError(validable, createInvalidValueMessage(value, valueName, reason));
            reporter.accept(validable.getMessageHeader().id());
        }
    }

    public static ValidationLevel checkActivePowerSetpoint(Validable validable, double activePowerSetpoint, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkActivePowerSetpoint(validable, activePowerSetpoint, checkValidationActionOnError(validationLevel), reportNode);
    }

    public static ValidationLevel checkPlannedActivePowerSetpoint(Validable validable, double plannedActivePowerSetpoint, double minP, double maxP, ReportNode reportNode) {
        if (plannedActivePowerSetpoint < minP || plannedActivePowerSetpoint > maxP) {
            NetworkReports.plannedActivePowerTargetNotWithinRange(reportNode, validable.getMessageHeader().id(), plannedActivePowerSetpoint, minP, maxP);
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    private static ValidationLevel checkActivePowerSetpoint(Validable validable, double activePowerSetpoint, ActionOnError actionOnError, ReportNode reportNode) {
        if (Double.isNaN(activePowerSetpoint)) {
            throwExceptionOrLogErrorForInvalidValue(validable, activePowerSetpoint, ACTIVE_POWER_SETPOINT, actionOnError,
                    id -> NetworkReports.activePowerSetpointInvalid(reportNode, id, activePowerSetpoint));
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static ValidationLevel checkHvdcActivePowerSetpoint(Validable validable, double activePowerSetpoint, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkHvdcActivePowerSetpoint(validable, activePowerSetpoint, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkHvdcActivePowerSetpoint(Validable validable, double activePowerSetpoint, ActionOnError actionOnError, ReportNode reportNode) {
        if (Double.isNaN(activePowerSetpoint)) {
            throwExceptionOrLogErrorForInvalidValue(validable, activePowerSetpoint, ACTIVE_POWER_SETPOINT, actionOnError,
                    id -> NetworkReports.activePowerSetpointInvalid(reportNode, id, activePowerSetpoint));
            return ValidationLevel.EQUIPMENT;
        } else if (activePowerSetpoint < 0) {
            throw createInvalidValueException(validable, activePowerSetpoint, ACTIVE_POWER_SETPOINT, "active power setpoint should not be negative");
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static void checkActivePowerLimits(Validable validable, double minP, double maxP) {
        if (minP > maxP) {
            throw new ValidationException(validable, "invalid active limits [" + minP + ", " + maxP + "]");
        }
    }

    public static void checkActivePowerTargetWithinRange(Validable validable, double targetP, double minP, double maxP, ReportNode reportNode) {
        // targetP=0 is always an acceptable state for a generator
        if ((validable instanceof Generator || validable instanceof GeneratorAdder) && targetP == 0) {
            return;
        }
        if (targetP < minP || targetP > maxP) {
            NetworkReports.activePowerTargetNotWithinRange(reportNode, validable.getMessageHeader().id(), targetP, minP, maxP);
        }
    }

    public static ValidationLevel checkTargetDeadband(Validable validable, String validableType, boolean regulating, double targetDeadband, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkTargetDeadband(validable, validableType, regulating, targetDeadband, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkTargetDeadband(Validable validable, String validableType, boolean regulating, double targetDeadband, ActionOnError actionOnError, ReportNode reportNode) {
        if (regulating && Double.isNaN(targetDeadband)) {
            throwExceptionOrLogError(validable, "Undefined value for target deadband of regulating " + validableType, actionOnError,
                    id -> NetworkReports.targetDeadbandUndefinedValue(reportNode, validableType, id));
            return ValidationLevel.EQUIPMENT;
        }
        if (targetDeadband < 0) {
            throw new ValidationException(validable, "Unexpected value for target deadband of " + validableType + ": " + targetDeadband + " < 0");
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static void checkRate(Validable validable, String validableType, double rate, String fieldName) {
        if (!Double.isNaN(rate) && (rate < MIN_RATE || rate > MAX_RATE)) {
            throw new ValidationException(validable, "Unexpected value for " + fieldName + " of " + validableType + " : "
                    + rate + " is not included in [" + MIN_RATE + ", " + MAX_RATE + "]");
        }
    }

    public static ValidationLevel checkVoltageControl(Validable validable, boolean voltageRegulatorOn, double voltageSetpoint, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkVoltageControl(validable, voltageRegulatorOn, voltageSetpoint, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkVoltageControl(Validable validable, boolean voltageRegulatorOn, double voltageSetpoint, ActionOnError actionOnError, ReportNode reportNode) {
        if (voltageRegulatorOn) {
            if (Double.isNaN(voltageSetpoint)) {
                throwExceptionOrLogErrorForInvalidValue(validable, voltageSetpoint, VOLTAGE_SETPOINT, VOLTAGE_REGULATOR_ON, actionOnError,
                        id -> NetworkReports.voltageSetpointInvalidVoltageRegulatorOn(reportNode, id, voltageSetpoint));
                return ValidationLevel.EQUIPMENT;
            }
            if (voltageSetpoint <= 0) {
                throw createInvalidValueException(validable, voltageSetpoint, VOLTAGE_SETPOINT, VOLTAGE_REGULATOR_ON);
            }
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static ValidationLevel checkVoltageControl(Validable validable, Boolean voltageRegulatorOn,
                                                      double voltageSetpoint, double reactivePowerSetpoint,
                                                      ValidationLevel validationLevel, ReportNode reportNode) {
        return checkVoltageControl(validable, voltageRegulatorOn, voltageSetpoint, reactivePowerSetpoint, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkVoltageControl(Validable validable, Boolean voltageRegulatorOn,
                                                       double voltageSetpoint, double reactivePowerSetpoint,
                                                       ActionOnError actionOnError, ReportNode reportNode) {
        if (voltageRegulatorOn == null) {
            throw new ValidationException(validable, "voltage regulator status is not set");
        }
        if (voltageRegulatorOn) {
            if (Double.isNaN(voltageSetpoint)) {
                throwExceptionOrLogErrorForInvalidValue(validable, voltageSetpoint, "localTargetV", "VoltageRegulation with VOLTAGE mode", actionOnError,
                        id -> NetworkReports.voltageSetpointInvalidVoltageRegulatorOn(reportNode, id, voltageSetpoint));
                return ValidationLevel.EQUIPMENT;
            }
            if (voltageSetpoint <= 0) {
                throw createInvalidValueException(validable, voltageSetpoint, VOLTAGE_SETPOINT, VOLTAGE_REGULATOR_ON);
            }
        } else if (Double.isNaN(reactivePowerSetpoint)) {
            throwExceptionOrLogErrorForInvalidValue(validable, reactivePowerSetpoint, "targetQ", "VoltageRegulation not set or set with regulating=false", actionOnError,
                    id -> NetworkReports.invalidLocalTargetQVoltageRegulationUnset(reportNode, id, reactivePowerSetpoint));
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static void checkDoublePositive(Validable validable, double value, String valueName) {
        if (!Double.isNaN(value) && value < 0) {
            throw createInvalidValueException(validable, value, valueName, "must be positive");
        }
    }

    private static ValidationLevel checkLocalTargetQandV(Validable validable,
                                                         Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                         double localTargetV,
                                                         double localTargetQ,
                                                         boolean voltageRegulationMissing,
                                                         boolean regulating,
                                                         boolean withTerminal,
                                                         RegulationMode regulationMode,
                                                         ActionOnError actionOnError,
                                                         ReportNode reportNode) {
        // LocalTargetQ is optional for StaticVarCompensator
        // LocalTargetQ doesn't exist for ShuntCompensator
        // LocalTargetQ doesn't exist for RatioTapChanger
        boolean ignoreLocalTargetQ = classHolder == StaticVarCompensator.class
            || classHolder == ShuntCompensator.class
            || classHolder == RatioTapChanger.class;
        // LocalTargetV doesn't exist for RatioTapChanger
        boolean ignoreLocalTargetV = classHolder == RatioTapChanger.class;

        String localTargetVName = "localTargetV";
        String localTargetQName = "localTargetQ";

        if (voltageRegulationMissing) {
            if (Double.isNaN(localTargetQ) && !ignoreLocalTargetQ) {
                throwExceptionOrLogErrorForInvalidValue(validable, localTargetQ, localTargetQName, "voltageRegulation is not set", actionOnError,
                    id -> NetworkReports.invalidLocalTargetQVoltageRegulationUnset(reportNode, id, localTargetQ));
                return ValidationLevel.EQUIPMENT;
            }
        } else if (!regulating) {
            if (Double.isNaN(localTargetQ) && !ignoreLocalTargetQ) {
                throwExceptionOrLogErrorForInvalidValue(validable, localTargetQ, localTargetQName, "voltageRegulation is set with regulating false", actionOnError,
                    id -> NetworkReports.invalidLocalTargetQRegulatingOff(reportNode, id, localTargetQ));
                return ValidationLevel.EQUIPMENT;
            }
        } else if (!withTerminal) {
            if ((RegulationMode.VOLTAGE_PER_REACTIVE_POWER.equals(regulationMode) || RegulationMode.VOLTAGE.equals(regulationMode))
                && !ignoreLocalTargetV) {
                String reason = String.format("voltageRegulation is set with %s mode and regulating true and the terminal is unset", regulationMode.name());
                if (Double.isNaN(localTargetV)) {
                    throwExceptionOrLogErrorForInvalidValue(validable,
                        localTargetV,
                        localTargetVName,
                        reason,
                        actionOnError,
                        id -> NetworkReports.invalidLocalTargetVLocalVoltageRegulationVoltageRegulatingOn(reportNode, id, localTargetV));
                    return ValidationLevel.EQUIPMENT;
                }
                if (localTargetV < 0) {
                    throwExceptionOrLogErrorForInvalidValue(validable,
                        localTargetV,
                        localTargetVName,
                        reason,
                        actionOnError,
                        id -> NetworkReports.invalidLocalTargetVLocalVoltageRegulationVoltageRegulatingOn(reportNode, id, localTargetV));
                    return ValidationLevel.EQUIPMENT;
                }
            } else if (RegulationMode.REACTIVE_POWER.equals(regulationMode)) {
                if (Double.isNaN(localTargetQ)) {
                    throwExceptionOrLogErrorForInvalidValue(validable,
                        localTargetQ,
                        localTargetQName,
                        "voltageRegulation is set with REACTIVE_POWER mode and regulating true and the terminal is unset",
                        actionOnError,
                        id -> NetworkReports.invalidLocalTargetQLocalVoltageRegulationReactivePowerRegulatingOn(reportNode, id, localTargetQ));
                    return ValidationLevel.EQUIPMENT;
                }
            }
        }

        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static ValidationLevel checkLocalTargetQandV(Validable validable,
                                                        Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                        double localTargetV,
                                                        double localTargetQ,
                                                        boolean voltageRegulationMissing,
                                                        boolean regulating,
                                                        boolean withTerminal,
                                                        RegulationMode regulationMode,
                                                        ValidationLevel validationLevel,
                                                        ReportNode reportNode) {
        return checkLocalTargetQandV(validable,
            classHolder,
            localTargetV,
            localTargetQ,
            voltageRegulationMissing,
            regulating,
            withTerminal,
            regulationMode,
            checkValidationActionOnError(validationLevel),
            reportNode);
    }

    /**
     * Check the validity of localTargetV value when we are regulating at local with the mode VOLTAGE
     * Check the validity of localTargetQ value when we are not regulating
     */
    public static ValidationLevel checkLocalTargetQandV(Validable validable,
                                                        Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                        double localTargetV,
                                                        double localTargetQ,
                                                        VoltageRegulation voltageRegulation,
                                                        ValidationLevel validationLevel,
                                                        ReportNode reportNode) {
        return checkLocalTargetQandV(validable,
                classHolder,
                localTargetV,
                localTargetQ,
                voltageRegulation,
                checkValidationActionOnError(validationLevel),
                reportNode);
    }

    private static ValidationLevel checkLocalTargetQandV(Validable validable,
                                                         Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                         double localTargetV,
                                                         double localTargetQ,
                                                         VoltageRegulation voltageRegulation,
                                                         ActionOnError actionOnError,
                                                         ReportNode reportNode) {
        boolean regulating = false;
        boolean withTerminal = false;
        RegulationMode mode = null;

        if (voltageRegulation != null) {
            regulating = voltageRegulation.isRegulating();
            withTerminal = voltageRegulation.isWithTerminal();
            mode = voltageRegulation.getMode();
        }
        return checkLocalTargetQandV(validable,
                classHolder,
                localTargetV,
                localTargetQ,
                voltageRegulation == null,
                regulating,
                withTerminal,
                mode,
                actionOnError,
                reportNode);
    }

    public static ValidationLevel checkLocalTargetQandV(Validable validable,
                                                        Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                        double localTargetV,
                                                        double localTargetQ,
                                                        VoltageRegulation.VoltageRegulationAttributes voltageRegulationAttributes,
                                                        ValidationLevel validationLevel,
                                                        ReportNode reportNode) {
        boolean regulating = false;
        boolean withTerminal = false;
        RegulationMode mode = null;

        if (voltageRegulationAttributes != null) {
            regulating = voltageRegulationAttributes.isRegulating();
            withTerminal = voltageRegulationAttributes.terminal() != null;
            mode = voltageRegulationAttributes.mode();
        }
        return checkLocalTargetQandV(validable,
            classHolder,
            localTargetV,
            localTargetQ,
            voltageRegulationAttributes == null,
            regulating,
            withTerminal,
            mode,
            validationLevel,
            reportNode);
    }

    public static void checkRatedS(Validable validable, double ratedS) {
        if (!Double.isNaN(ratedS) && ratedS <= 0) {
            throw new ValidationException(validable, "Invalid value of rated S " + ratedS);
        }
    }

    public static void checkEnergySource(Validable validable, EnergySource energySource) {
        if (energySource == null) {
            throw new ValidationException(validable, "energy source is not set");
        }
    }

    public static void checkMinP(Validable validable, double minP) {
        if (Double.isNaN(minP)) {
            throw createInvalidValueException(validable, minP, "minimum P");
        }
    }

    public static void checkMaxP(Validable validable, double maxP) {
        if (Double.isNaN(maxP)) {
            throw createInvalidValueException(validable, maxP, MAXIMUM_P);
        }
    }

    public static void checkHvdcMaxP(Validable validable, double maxP) {
        if (Double.isNaN(maxP)) {
            throw createInvalidValueException(validable, maxP, MAXIMUM_P);
        } else if (maxP < 0) {
            throw createInvalidValueException(validable, maxP, MAXIMUM_P, "maximum P should not be negative");
        }
    }

    public static void checkRegulatingTerminal(Validable validable, Terminal regulatingTerminal, Network network) {
        if (regulatingTerminal != null && regulatingTerminal.getVoltageLevel().getNetwork() != network) {
            throw new ValidationException(validable, "regulating terminal is not part of the network");
        }
    }

    public static void checkLoadType(Validable validable, LoadType loadType) {
        if (loadType == null) {
            throw new ValidationException(validable, "load type is null");
        }
    }

    public static ValidationLevel checkP0(Validable validable, double p0, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkP0(validable, p0, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkP0(Validable validable, double p0, ActionOnError actionOnError, ReportNode reportNode) {
        if (Double.isNaN(p0)) {
            throwExceptionOrLogError(validable, "p0 is invalid", actionOnError,
                    id -> NetworkReports.invalidP0(reportNode, id));
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static ValidationLevel checkQ0(Validable validable, double q0, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkQ0(validable, q0, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkQ0(Validable validable, double q0, ActionOnError actionOnError, ReportNode reportNode) {
        if (Double.isNaN(q0)) {
            throwExceptionOrLogError(validable, "q0 is invalid", actionOnError,
                    id -> NetworkReports.invalidQ0(reportNode, id));
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static void checkR(Validable validable, double r) {
        if (Double.isNaN(r)) {
            throw new ValidationException(validable, "r is invalid");
        }
    }

    public static void checkX(Validable validable, double x) {
        if (Double.isNaN(x)) {
            throw new ValidationException(validable, "x is invalid");
        }
    }

    public static void checkG1(Validable validable, double g1) {
        if (Double.isNaN(g1)) {
            throw new ValidationException(validable, "g1 is invalid");
        }
    }

    public static void checkG2(Validable validable, double g2) {
        if (Double.isNaN(g2)) {
            throw new ValidationException(validable, "g2 is invalid");
        }
    }

    public static void checkB1(Validable validable, double b1) {
        if (Double.isNaN(b1)) {
            throw new ValidationException(validable, "b1 is invalid");
        }
    }

    public static void checkB2(Validable validable, double b2) {
        if (Double.isNaN(b2)) {
            throw new ValidationException(validable, "b2 is invalid");
        }
    }

    public static void checkG(Validable validable, double g) {
        if (Double.isNaN(g)) {
            throw new ValidationException(validable, "g is invalid");
        }
    }

    public static void checkB(Validable validable, double b) {
        if (Double.isNaN(b)) {
            throw new ValidationException(validable, "b is invalid");
        }
    }

    public static void checkNominalV(Validable validable, double nominalV) {
        if (Double.isNaN(nominalV) || nominalV <= 0) {
            throw new ValidationException(validable, "nominal voltage is invalid");
        }
    }

    public static void checkVoltageLimits(Validable validable, double lowVoltageLimit, double highVoltageLimit) {
        if (lowVoltageLimit < 0) {
            throw new ValidationException(validable, "low voltage limit is < 0");
        }
        if (highVoltageLimit < 0) {
            throw new ValidationException(validable, "high voltage limit is < 0");
        }
        if (lowVoltageLimit > highVoltageLimit) {
            throw new ValidationException(validable, "Inconsistent voltage limit range ["
                    + lowVoltageLimit + ", " + highVoltageLimit + "]");
        }
    }

    public static void checkPermanentCurrentLimit(Validable validable, double permanentCurrentLimit) {
        if (permanentCurrentLimit < 0) {
            throw new ValidationException(validable, "permanent current limit is < 0");
        }
        if (permanentCurrentLimit == 0) {
            // log if zero, as for AC permanent limits
            LOGGER.info("{}permanent current limit is set to 0", validable.getMessageHeader());
        }
    }

    public static void checkTopologyKind(Validable validable, TopologyKind topologyKind) {
        if (topologyKind == null) {
            throw new ValidationException(validable, "topology kind is invalid");
        }
    }

    public static void checkCaseDate(Validable validable, ZonedDateTime caseDate) {
        if (caseDate == null) {
            throw new ValidationException(validable, "case date is invalid");
        }
    }

    public static void checkForecastDistance(Validable validable, int forecastDistance) {
        if (forecastDistance < 0) {
            throw new ValidationException(validable, "forecast distance < 0");
        }
    }

    public static void checkBPerSection(Validable validable, double sectionB) {
        if (Double.isNaN(sectionB)) {
            throw new ValidationException(validable, "section susceptance is invalid");
        }
    }

    public static void checkMaximumSectionCount(Validable validable, int maximumSectionCount) {
        if (maximumSectionCount <= 0) {
            throw new ValidationException(validable, "the maximum number of section (" + maximumSectionCount
                    + ") should be greater than 0");
        }
    }

    public static ValidationLevel checkSections(Validable validable, Integer currentSectionCount, int maximumSectionCount, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkSections(validable, currentSectionCount, maximumSectionCount, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkSections(Validable validable, Integer currentSectionCount, int maximumSectionCount, ActionOnError actionOnError, ReportNode reportNode) {
        checkMaximumSectionCount(validable, maximumSectionCount);
        if (currentSectionCount == null) {
            throwExceptionOrLogError(validable, "the current number of section is undefined", actionOnError,
                    id -> NetworkReports.undefinedShuntCompensatorSection(reportNode, id));
            return ValidationLevel.EQUIPMENT;
        } else {
            if (currentSectionCount < 0) {
                throw new ValidationException(validable, "the current number of section (" + currentSectionCount
                        + ") should be greater than or equal to 0");
            }
            if (currentSectionCount > maximumSectionCount) {
                throw new ValidationException(validable, "the current number (" + currentSectionCount
                        + ") of section should be lesser than the maximum number of section ("
                        + maximumSectionCount + ")");
            }
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static void checkRatedU(Validable validable, double ratedU, String num) {
        if (Double.isNaN(ratedU)) {
            throw new ValidationException(validable, "rated U" + num + " is invalid");
        }
    }

    public static void checkRatedU1(Validable validable, double ratedU1) {
        checkRatedU(validable, ratedU1, "1");
    }

    public static void checkRatedU2(Validable validable, double ratedU2) {
        checkRatedU(validable, ratedU2, "2");
    }

    public static ValidationLevel checkSvcRegulator(Validable validable, Boolean regulating, double voltageSetpoint, double reactivePowerSetpoint,
                                                    RegulationMode regulationMode, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkSvcRegulator(validable, regulating, voltageSetpoint, reactivePowerSetpoint, regulationMode, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkSvcRegulator(Validable validable, Boolean regulating, double voltageSetpoint, double reactivePowerSetpoint,
                                                     RegulationMode regulationMode, ActionOnError actionOnError, ReportNode reportNode) {
        if (regulating == null) {
            throw new ValidationException(validable, "regulating is not set");
        }
        if (regulationMode == null) {
            throwExceptionOrLogError(validable, "Regulation mode is invalid", actionOnError,
                    id -> NetworkReports.svcRegulationModeInvalid(reportNode, id));
            return ValidationLevel.EQUIPMENT;
        }
        if (regulating) {
            if (regulationMode == RegulationMode.VOLTAGE && Double.isNaN(voltageSetpoint)) {
                throwExceptionOrLogErrorForInvalidValue(validable, voltageSetpoint, VOLTAGE_SETPOINT, actionOnError,
                        id -> NetworkReports.svcVoltageSetpointInvalid(reportNode, id, voltageSetpoint));
                return ValidationLevel.EQUIPMENT;
            } else if (regulationMode == RegulationMode.REACTIVE_POWER && Double.isNaN(reactivePowerSetpoint)) {
                throwExceptionOrLogErrorForInvalidValue(validable, reactivePowerSetpoint, "reactive power setpoint", actionOnError,
                        id -> NetworkReports.svcReactivePowerSetpointInvalid(reportNode, id, reactivePowerSetpoint));
                return ValidationLevel.EQUIPMENT;
            }
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static void checkBmin(Validable validable, double bMin) {
        if (Double.isNaN(bMin)) {
            throw new ValidationException(validable, "bmin is invalid");
        }
    }

    public static void checkBmax(Validable validable, double bMax) {
        if (Double.isNaN(bMax)) {
            throw new ValidationException(validable, "bmax is invalid");
        }
    }

    public static void checkDoubleParamPositive(Validable validable, double param, String paramName) {
        if (Double.isNaN(param) || param < 0) {
            throw new ValidationException(validable, paramName + " is invalid (must be positive); given: " + param);
        }
    }

    public static ValidationLevel checkRatioTapChangerRegulation(Validable validable,
                                                                 VoltageRegulation.VoltageRegulationAttributes voltageRegulationAttributes,
                                                                 boolean loadTapChangingCapabilities, Network network,
                                                                 ValidationLevel minValidationLevel, ReportNode reportNode) {
        return checkRatioTapChangerRegulation(validable, voltageRegulationAttributes, loadTapChangingCapabilities, network,
                checkValidationActionOnError(minValidationLevel), reportNode);
    }

    private static ValidationLevel checkRatioTapChangerRegulation(Validable validable,
                                                                 VoltageRegulation.VoltageRegulationAttributes voltageRegulationAttributes,
                                                                 boolean loadTapChangingCapabilities, Network network,
                                                                  ActionOnError actionOnError, ReportNode reportNode) {
        boolean regulating = voltageRegulationAttributes != null && voltageRegulationAttributes.isRegulating();
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        validationLevel = ValidationLevel.min(validationLevel,
                checkRTCLoadTapChangingCapabilities(validable, loadTapChangingCapabilities, regulating, actionOnError, reportNode));

        validationLevel = ValidationLevel.min(validationLevel,
                checkVoltageRegulation(validable, voltageRegulationAttributes, network, RatioTapChanger.class, actionOnError, reportNode));
        return validationLevel;
    }

    public static ValidationLevel checkPhaseTapChangerRegulation(Validable validable, PhaseTapChanger.RegulationMode regulationMode,
                                                                 double regulationValue, boolean regulating, boolean loadTapChangingCapabilities, Terminal regulationTerminal,
                                                                 Network network, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkPhaseTapChangerRegulation(validable, regulationMode, regulationValue, regulating, loadTapChangingCapabilities, regulationTerminal,
                network, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkPhaseTapChangerRegulation(Validable validable, PhaseTapChanger.RegulationMode regulationMode,
                                                                  double regulationValue, boolean regulating, boolean loadTapChangingCapabilities, Terminal regulationTerminal,
                                                                  Network network, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        if (loadTapChangingCapabilities && regulationMode == null) {
            throwExceptionOrLogError(validable, "phase regulation mode is not set", actionOnError,
                    id -> NetworkReports.ptcPhaseRegulationModeNotSet(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        }
        if (regulating && regulationMode != null) {
            validationLevel = checkRegulatingPhaseTapChanger(validable, regulationMode, regulationValue, regulationTerminal, loadTapChangingCapabilities, actionOnError, reportNode);
        }
        if (regulationTerminal != null && regulationTerminal.getVoltageLevel().getNetwork() != network) {
            throw new ValidationException(validable, "phase regulation terminal is not part of the network");
        }
        return validationLevel;
    }

    private static ValidationLevel checkRegulatingPhaseTapChanger(Validable validable,
            PhaseTapChanger.RegulationMode regulationMode,
            double regulationValue, Terminal regulationTerminal, boolean loadTapChangingCapabilities,
            ActionOnError actionOnError, ReportNode reportNode) {
        if (regulationMode == PhaseTapChanger.RegulationMode.CURRENT_LIMITER && regulationValue < 0) {
            throw new ValidationException(validable, "phase tap changer in CURRENT_LIMITER mode must have a non-negative regulation value");
        }
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        if (!loadTapChangingCapabilities) {
            throwExceptionOrLogError(validable, "regulation cannot be enabled on phase tap changer without load tap changing capabilities", actionOnError,
                        id -> NetworkReports.ptcPhaseRegulationCannotBeEnabledWithoutLoadTapChanging(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        }
        if (Double.isNaN(regulationValue)) {
            throwExceptionOrLogError(validable, "phase regulation is on and threshold/setpoint value is not set", actionOnError,
                        id -> NetworkReports.ptcPhaseRegulationRegulationValueNotSet(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        }
        if (regulationTerminal == null) {
            throwExceptionOrLogError(validable, "phase regulation is on and regulated terminal is not set", actionOnError,
                        id -> NetworkReports.ptcPhaseRegulationNoRegulatedTerminal(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        }
        return validationLevel;
    }

    public static ValidationLevel checkOnlyOneTapChangerRegulatingEnabled(Validable validable, Set<TapChanger<?, ?, ?, ?>> tapChangersNotIncludingTheModified,
                                                                           boolean regulating, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkOnlyOneTapChangerRegulatingEnabled(validable, tapChangersNotIncludingTheModified, regulating, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkOnlyOneTapChangerRegulatingEnabled(Validable validable, Set<TapChanger<?, ?, ?, ?>> tapChangersNotIncludingTheModified,
                                                                           boolean regulating, ActionOnError actionOnError, ReportNode reportNode) {
        if (regulating && tapChangersNotIncludingTheModified.stream().anyMatch(TapChanger::isRegulating)) {
            throwExceptionOrLogError(validable, UNIQUE_REGULATING_TAP_CHANGER_MSG, actionOnError,
                    id -> NetworkReports.tooManyRegulatingControlEnabled(reportNode, id));
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static ValidationLevel checkConvertersMode(Validable validable, HvdcLine.ConvertersMode converterMode,
                                                      ValidationLevel validationLevel, ReportNode reportNode) {
        return checkConvertersMode(validable, converterMode, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkConvertersMode(Validable validable, HvdcLine.ConvertersMode converterMode,
                                                       ActionOnError actionOnError, ReportNode reportNode) {
        if (converterMode == null) {
            throwExceptionOrLogError(validable, "converter mode is invalid", actionOnError,
                    id -> NetworkReports.hvdcConverterModeInvalid(reportNode, id));
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static void checkPowerFactor(Validable validable, double powerFactor) {
        if (Double.isNaN(powerFactor)) {
            throw new ValidationException(validable, "power factor is invalid");
        } else if (Math.abs(powerFactor) > 1) {
            throw new ValidationException(validable, "power factor is invalid, it should be between -1 and 1");
        }
    }

    public static void checkPositivePowerFactor(Validable validable, double powerFactor) {
        if (Double.isNaN(powerFactor)) {
            throw new ValidationException(validable, "power factor is invalid");
        } else if (powerFactor < 0 || powerFactor > 1) {
            throw new ValidationException(validable, "power factor is invalid, it must be between 0 and 1");
        }
    }

    public static DcNode checkAndGetDcNode(Network network, Validable validable, String dcNodeId, String attribute) {
        if (dcNodeId == null) {
            throw new ValidationException(validable, attribute + " is not set");
        }
        DcNode dcNode = network.getDcNode(dcNodeId);
        if (dcNode == null) {
            throw new ValidationException(validable, "DcNode '" + dcNodeId + "' not found");
        }
        return dcNode;
    }

    public static void checkSameParentNetwork(Network validableNetwork, Validable validable, DcNode dcNode) {
        if (validableNetwork != dcNode.getParentNetwork()) {
            throw new ValidationException(validable, "DC Node '" + dcNode.getId() +
                    "' is in network '" + dcNode.getParentNetwork().getId() + "' but DC Equipment is in '" + validableNetwork.getId() + "'");
        }
    }

    public static void checkSameParentNetwork(Network validableNetwork, Validable validable, DcNode dcNode1, DcNode dcNode2) {
        if (dcNode1.getParentNetwork() != dcNode2.getParentNetwork()) {
            throw new ValidationException(validable, "DC Nodes '" + dcNode1.getId() + "' and '" + dcNode2.getId() +
                    "' are in different networks '" + dcNode1.getParentNetwork().getId() + "' and '" + dcNode2.getParentNetwork().getId() + "'");
        }
        if (validableNetwork != dcNode1.getParentNetwork()) {
            throw new ValidationException(validable, "DC Nodes '" + dcNode1.getId() + "' and '" + dcNode2.getId() +
                    "' are in network '" + dcNode1.getParentNetwork().getId() + "' but DC Equipment is in '" + validableNetwork.getId() + "'");
        }
    }

    public static ValidationLevel checkAcDcConverterControl(Validable validable, AcDcConverter.ControlMode controlMode,
                                                            double targetP, double targetVdc,
                                                            ValidationLevel validationLevel, ReportNode reportNode) {
        return checkAcDcConverterControl(validable, controlMode, targetP, targetVdc,
                checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkAcDcConverterControl(Validable validable, AcDcConverter.ControlMode controlMode,
                                                             double targetP, double targetVdc,
                                                             ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        if (controlMode == null) {
            throwExceptionOrLogError(validable, "controlMode is not set", actionOnError,
                    id -> NetworkReports.acDcConverterControlModeNotSet(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        }
        if (Objects.equals(controlMode, AcDcConverter.ControlMode.P_PCC) && Double.isNaN(targetP)) {
            throwExceptionOrLogError(validable, "targetP is invalid", actionOnError,
                    id -> NetworkReports.acDcConverterControlTargetPInvalid(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        }
        if (Objects.equals(controlMode, AcDcConverter.ControlMode.V_DC) && Double.isNaN(targetVdc)) {
            throwExceptionOrLogError(validable, "targetVdc is invalid", actionOnError,
                    id -> NetworkReports.acDcConverterControlInvalidTargetVDc(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        }
        return validationLevel;
    }

    public static void checkAcDcConverterPccTerminal(Validable validable, Terminal pccTerminal, VoltageLevel voltageLevel) {
        if (pccTerminal != null) {
            var c = pccTerminal.getConnectable();
            if (!(c instanceof Branch<?> || c instanceof ThreeWindingsTransformer || c instanceof AcDcConverter<?>)) {
                throw new ValidationException(validable, "pccTerminal is not a line or transformer or converter terminal");
            }
            if (c instanceof AcDcConverter<?> && c != validable) {
                throw new ValidationException(validable, "pccTerminal cannot be the terminal of another converter");
            }
            if (c.getParentNetwork() != voltageLevel.getParentNetwork()) {
                throw new ValidationException(validable, "pccTerminal is not in the same parent network as the voltage level");
            }
        }
    }

    public static void checkLccReactiveModel(Validable validable, LineCommutatedConverter.ReactiveModel reactiveModel) {
        if (reactiveModel == null) {
            throw new ValidationException(validable, "reactiveModel is not set");
        }
    }

    /**
     * This function checks that the permanent limit name is not specified for a limit of detection kind LOW.
     * @param detectionKind the kind of the limit
     * @param permanentLimitName the name of the permanent limit (can be null)
     */
    public static void checkPermanentLimitName(Validable validable, DetectionKind detectionKind, String permanentLimitName) {
        if (detectionKind == DetectionKind.LOW && permanentLimitName != null && !permanentLimitName.isEmpty()) {
            throw new ValidationException(
                validable,
                String.format(
                    "The permanent limit name '%s' is specified, but the detection kind is LOW. There is no permanent limit for such a kind.",
                    permanentLimitName
                ));
        }
    }

    /**
     * Check that the provided limit has correct values.
     * @param validable used to get the error message header in case the limit is invalid
     * @param permanentLimit the value of the permanent limit. For a HIGH detection kind, it must be positive or zero,
     *                       and defined if temporary limits are present.
     * @param permanentLimitName the name of the permanent limit. Must be empty if the detection kind is LOW.
     * @param detectionKind the kind of the limit
     * @param temporaryLimits all the temporary limits. Each one must be higher than the permanent limit,
     *                        and each limit's value must be higher than the previous one.
     * @param validationLevel the level of validation of the network
     * @param reportNode to report and log errors
     * @return the new validation level after checking the limit.
     */
    public static ValidationLevel checkLoadingLimits(Validable validable, double permanentLimit, String permanentLimitName, DetectionKind detectionKind,
                                                     Collection<LoadingLimits.TemporaryLimit> temporaryLimits, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkLoadingLimits(validable, permanentLimit, permanentLimitName, detectionKind, temporaryLimits, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkLoadingLimits(Validable validable, double permanentLimit, String permanentLimitName, DetectionKind detectionKind,
                                                      Collection<LoadingLimits.TemporaryLimit> temporaryLimits, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationUtil.checkPermanentLimit(validable, permanentLimit, detectionKind, temporaryLimits, actionOnError, reportNode);
        ValidationUtil.checkPermanentLimitName(validable, detectionKind, permanentLimitName);
        ValidationUtil.checkTemporaryLimits(validable, permanentLimit, temporaryLimits);
        return validationLevel;
    }

    public static ValidationLevel checkPermanentLimit(Validable validable, double permanentLimit, DetectionKind detectionKind,
                                                      Collection<LoadingLimits.TemporaryLimit> temporaryLimits, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkPermanentLimit(validable, permanentLimit, detectionKind, temporaryLimits, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkPermanentLimit(Validable validable, double permanentLimit, DetectionKind detectionKind,
                                                       Collection<LoadingLimits.TemporaryLimit> temporaryLimits, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        if (detectionKind == DetectionKind.HIGH) {
            if (Double.isNaN(permanentLimit) && !temporaryLimits.isEmpty()) {
                throwExceptionOrLogError(validable, "permanent limit must be defined if temporary limits are present", actionOnError,
                    id -> NetworkReports.temporaryLimitsButPermanentLimitUndefined(reportNode, id));
                validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
            }
            if (permanentLimit < 0) {
                // because it is forbidden for SSH and EQ validation levels.
                throw new ValidationException(validable, "permanent limit must be >= 0");
            }
            if (permanentLimit == 0) {
                // log if zero
                LOGGER.info("{}permanent limit is set to 0", validable.getMessageHeader());
            }
        } else {
            if (!Double.isNaN(permanentLimit)) {
                throw new ValidationException(
                    validable,
                    String.format(
                        "A permanent limit of value '%.2f' is specified, but the detection kind is LOW. There is no permanent limit for such a kind.",
                        permanentLimit
                    ));
            }
        }
        return validationLevel;
    }

    private static void checkTemporaryLimits(Validable validable, double permanentLimit, Collection<LoadingLimits.TemporaryLimit> temporaryLimits) {
        // check temporary limits are consistent with permanent
        if (LOGGER.isDebugEnabled()) {
            double previousLimit = Double.NaN;
            boolean wrongOrderMessageAlreadyLogged = false;
            for (LoadingLimits.TemporaryLimit tl : temporaryLimits) { // iterate in ascending order
                if (tl.getValue() <= permanentLimit) {
                    LOGGER.debug("{}, temporary limit should be greater than permanent limit", validable.getMessageHeader());
                }
                if (!wrongOrderMessageAlreadyLogged && !Double.isNaN(previousLimit) && tl.getValue() <= previousLimit) {
                    LOGGER.debug("{} : temporary limits should be in ascending value order", validable.getMessageHeader());
                    wrongOrderMessageAlreadyLogged = true;
                }
                previousLimit = tl.getValue();
            }
        }
    }

    public static ValidationLevel checkLossFactor(Validable validable, float lossFactor, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkLossFactor(validable, lossFactor, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkLossFactor(Validable validable, float lossFactor, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        if (Double.isNaN(lossFactor)) {
            throwExceptionOrLogError(validable, "loss factor is invalid is undefined", actionOnError,
                    id -> NetworkReports.hvdcUndefinedLossFactor(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        } else if (lossFactor < 0 || lossFactor > 100) {
            throw new ValidationException(validable, "loss factor must be >= 0 and <= 100");
        }
        return validationLevel;
    }

    private static ValidationLevel checkRtc(Validable validable, RatioTapChanger rtc, Network network, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        if (rtc.findTapPosition().isEmpty()) {
            throwExceptionOrLogError(validable, "tap position is not set", actionOnError,
                    id -> NetworkReports.tapPositionNotSet(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        }

        VoltageRegulation.VoltageRegulationAttributes attributes = rtc.getVoltageRegulation() != null ? rtc.getVoltageRegulation().getAttributes() : null;
        validationLevel = ValidationLevel.min(validationLevel,
                checkRatioTapChangerRegulation(validable, attributes, rtc.hasLoadTapChangingCapabilities(), network, actionOnError, reportNode));
        return validationLevel;
    }

    public static ValidationLevel checkRTCLoadTapChangingCapabilities(@NonNull Validable owner,
                                                                      boolean loadTapChangingCapabilities,
                                                                      boolean regulating,
                                                                      ValidationLevel minValidationLevel,
                                                                      ReportNode reportNode) {
        return checkRTCLoadTapChangingCapabilities(owner, loadTapChangingCapabilities, regulating, checkValidationActionOnError(minValidationLevel), reportNode);
    }

    private static ValidationLevel checkRTCLoadTapChangingCapabilities(Validable validable,
                                                                       boolean loadTapChangingCapabilities,
                                                                       boolean regulating,
                                                                       ActionOnError actionOnError,
                                                                       ReportNode reportNode) {
        if (regulating && !loadTapChangingCapabilities) {
            throwExceptionOrLogError(validable, "regulation cannot be enabled on ratio tap changer without load tap changing capabilities", actionOnError,
                id -> NetworkReports.rtcRegulationCannotBeEnabledWithoutLoadTapChanging(reportNode, id));
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    private static ValidationLevel checkPtc(Validable validable, PhaseTapChanger ptc, Network network, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        if (ptc.findTapPosition().isEmpty()) {
            throwExceptionOrLogError(validable, "tap position is not set", actionOnError,
                    id -> NetworkReports.tapPositionNotSet(reportNode, id));
            validationLevel = ValidationLevel.min(validationLevel, ValidationLevel.EQUIPMENT);
        }
        validationLevel = ValidationLevel.min(validationLevel,
            checkPhaseTapChangerRegulation(validable, ptc.getRegulationMode(), ptc.getRegulationValue(), ptc.isRegulating(),
                ptc.hasLoadTapChangingCapabilities(), ptc.getRegulationTerminal(), network, actionOnError, reportNode));
        validationLevel = ValidationLevel.min(validationLevel,
            checkTargetDeadband(validable, "phase tap changer", ptc.isRegulating(), ptc.getTargetDeadband(),
                actionOnError, reportNode));
        return validationLevel;
    }

    private static ValidationLevel checkThreeWindingsTransformer(Validable validable, ThreeWindingsTransformer twt, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        for (ThreeWindingsTransformer.Leg leg : twt.getLegs()) {
            if (leg.hasRatioTapChanger()) {
                validationLevel = ValidationLevel.min(validationLevel, checkRtc(validable, leg.getRatioTapChanger(), twt.getNetwork(), actionOnError, reportNode));
            }
            if (leg.hasPhaseTapChanger()) {
                validationLevel = ValidationLevel.min(validationLevel, checkPtc(validable, leg.getPhaseTapChanger(), twt.getNetwork(), actionOnError, reportNode));
            }
        }
        long regulatingTc = twt.getLegStream()
                .map(ThreeWindingsTransformer.Leg::getRatioTapChanger)
                .filter(Objects::nonNull)
                .filter(TapChanger::isRegulating)
                .count()
                + twt.getLegStream()
                .map(ThreeWindingsTransformer.Leg::getPhaseTapChanger)
                .filter(Objects::nonNull)
                .filter(TapChanger::isRegulating)
                .count();
        if (regulatingTc > 1) {
            throw new ValidationException(validable, UNIQUE_REGULATING_TAP_CHANGER_MSG);
        }
        validationLevel = checkOperationalLimitsGroups(validable, twt.getLeg1().getOperationalLimitsGroups(), validationLevel, actionOnError, reportNode);
        validationLevel = checkOperationalLimitsGroups(validable, twt.getLeg2().getOperationalLimitsGroups(), validationLevel, actionOnError, reportNode);
        validationLevel = checkOperationalLimitsGroups(validable, twt.getLeg3().getOperationalLimitsGroups(), validationLevel, actionOnError, reportNode);
        return validationLevel;
    }

    private static ValidationLevel checkTwoWindingsTransformer(Validable validable, TwoWindingsTransformer twt, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        if (twt.hasRatioTapChanger()) {
            validationLevel = ValidationLevel.min(validationLevel, checkRtc(validable, twt.getRatioTapChanger(), twt.getNetwork(), actionOnError, reportNode));
        }
        if (twt.hasPhaseTapChanger()) {
            validationLevel = ValidationLevel.min(validationLevel, checkPtc(validable, twt.getPhaseTapChanger(), twt.getNetwork(), actionOnError, reportNode));
        }
        if (twt.getOptionalRatioTapChanger().map(TapChanger::isRegulating).orElse(false)
                && twt.getOptionalPhaseTapChanger().map(TapChanger::isRegulating).orElse(false)) {
            throw new ValidationException(validable, UNIQUE_REGULATING_TAP_CHANGER_MSG);
        }
        validationLevel = checkOperationalLimitsGroups(validable, twt.getOperationalLimitsGroups1(), validationLevel, actionOnError, reportNode);
        validationLevel = checkOperationalLimitsGroups(validable, twt.getOperationalLimitsGroups2(), validationLevel, actionOnError, reportNode);
        return validationLevel;
    }

    private static ValidationLevel checkIdentifiable(Identifiable<?> identifiable, ValidationLevel previous, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = previous;
        if (identifiable instanceof Validable validable) {
            if (identifiable instanceof Battery battery) {
                validationLevel = ValidationLevel.min(validationLevel, checkP0(validable, battery.getTargetP(), actionOnError, reportNode));
                validationLevel = checkVoltageRegulationHolder(validationLevel, validable, battery, battery.getNetwork(), Battery.class, actionOnError, reportNode);
            } else if (identifiable instanceof BoundaryLine boundaryLine) {
                validationLevel = ValidationLevel.min(validationLevel, checkP0(validable, boundaryLine.getP0(), actionOnError, reportNode));
                validationLevel = ValidationLevel.min(validationLevel, checkQ0(validable, boundaryLine.getQ0(), actionOnError, reportNode));
                validationLevel = checkGenerationOnBoundaryLine(validationLevel, validable, boundaryLine, actionOnError, reportNode);
                validationLevel = checkOperationalLimitsGroups(validable, boundaryLine.getOperationalLimitsGroups(), validationLevel, actionOnError, reportNode);
            } else if (identifiable instanceof Generator generator) {
                validationLevel = ValidationLevel.min(validationLevel, checkActivePowerSetpoint(validable, generator.getTargetP(), actionOnError, reportNode));
                validationLevel = checkVoltageRegulationHolder(validationLevel, validable, generator, generator.getNetwork(), Generator.class, actionOnError, reportNode);
            } else if (identifiable instanceof HvdcLine hvdcLine) {
                validationLevel = ValidationLevel.min(validationLevel, checkConvertersMode(validable, hvdcLine.getConvertersMode(), actionOnError, reportNode));
                validationLevel = ValidationLevel.min(validationLevel, checkHvdcActivePowerSetpoint(validable, hvdcLine.getActivePowerSetpoint(), actionOnError, reportNode));
            } else if (identifiable instanceof Load load) {
                validationLevel = ValidationLevel.min(validationLevel, checkP0(validable, load.getP0(), actionOnError, reportNode));
                validationLevel = ValidationLevel.min(validationLevel, checkQ0(validable, load.getQ0(), actionOnError, reportNode));
            } else if (identifiable instanceof ShuntCompensator shunt) {
                validationLevel = checkVoltageRegulationHolder(validationLevel, validable, shunt, shunt.getNetwork(), ShuntCompensator.class, actionOnError, reportNode);
                validationLevel = ValidationLevel.min(validationLevel,
                    checkSections(validable, getSectionCount(shunt), shunt.getMaximumSectionCount(), actionOnError, reportNode));
            } else if (identifiable instanceof StaticVarCompensator svc) {
                validationLevel = checkVoltageRegulationHolder(validationLevel, validable, svc, svc.getNetwork(), StaticVarCompensator.class, actionOnError, reportNode);
            } else if (identifiable instanceof ThreeWindingsTransformer twt) {
                validationLevel = ValidationLevel.min(validationLevel, checkThreeWindingsTransformer(validable, twt, actionOnError, reportNode));
            } else if (identifiable instanceof TwoWindingsTransformer twt) {
                validationLevel = ValidationLevel.min(validationLevel, checkTwoWindingsTransformer(validable, twt, actionOnError, reportNode));
            } else if (identifiable instanceof VscConverterStation converterStation) {
                validationLevel = checkVoltageRegulationHolder(validationLevel, validable, converterStation, converterStation.getNetwork(), VscConverterStation.class, actionOnError, reportNode);
            } else if (identifiable instanceof Branch<?> branch) {
                validationLevel = checkOperationalLimitsGroups(validable, branch.getOperationalLimitsGroups1(), validationLevel, actionOnError, reportNode);
                validationLevel = checkOperationalLimitsGroups(validable, branch.getOperationalLimitsGroups2(), validationLevel, actionOnError, reportNode);
            }
        }
        return validationLevel;
    }

    private static <T extends VoltageRegulationHolder<T>> ValidationLevel checkVoltageRegulationHolder(ValidationLevel previous, Validable validable,
                                                                                                       T holder, Network network, Class<T> holderClass,
                                                                                                       ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = previous;
        validationLevel = ValidationLevel.min(validationLevel,
                checkLocalTargetQandV(validable, holderClass, holder.getLocalTargetV(), holder.getLocalTargetQ(), holder.getVoltageRegulation(), actionOnError, reportNode));
        validationLevel = ValidationLevel.min(validationLevel,
                checkVoltageRegulation(validable, holder.getVoltageRegulation(), network, holderClass, actionOnError, reportNode));
        return validationLevel;
    }

    private static ValidationLevel checkGenerationOnBoundaryLine(ValidationLevel previous, Validable validable,
                                                                 BoundaryLine boundaryLine, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = previous;
        BoundaryLine.Generation generation = boundaryLine.getGeneration();
        if (generation != null) {
            validationLevel = ValidationLevel.min(validationLevel,
                checkActivePowerSetpoint(validable, generation.getTargetP(), actionOnError, reportNode));
            validationLevel = checkVoltageRegulationHolder(validationLevel, validable, generation, boundaryLine.getNetwork(),
                BoundaryLine.Generation.class, actionOnError, reportNode);
        }
        return validationLevel;
    }

    private static Integer getSectionCount(ShuntCompensator shunt) {
        return shunt.findSectionCount().isPresent() ? shunt.getSectionCount() : null;
    }

    private static ValidationLevel checkOperationalLimitsGroups(Validable validable, Collection<OperationalLimitsGroup> operationalLimitsGroupCollection,
                                                                ValidationLevel previous, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel validationLevel = previous;
        for (OperationalLimitsGroup group : operationalLimitsGroupCollection) {
            validationLevel = checkOperationalLimitsGroup(validable, group, validationLevel, actionOnError, reportNode);
        }
        return validationLevel;
    }

    public static void checkVoltageRegulation(@NonNull Validable owner,
                                              VoltageRegulation.VoltageRegulationAttributes voltageRegulationAttributes,
                                              Network network,
                                              Class<? extends VoltageRegulationHolder<?>> classHolder,
                                              ValidationLevel minValidationLevel,
                                              ReportNode reportNode) {
        if (voltageRegulationAttributes != null) {
            checkVoltageRegulation(owner, voltageRegulationAttributes, network, classHolder, checkValidationActionOnError(minValidationLevel), reportNode);
        }
    }

    private static <T extends VoltageRegulationHolder<T>> ValidationLevel checkVoltageRegulation(@NonNull Validable owner,
                                                                                                 VoltageRegulation voltageRegulation,
                                                                                                 Network network,
                                                                                                 Class<T> classHolder,
                                                                                                 ActionOnError actionOnError,
                                                                                                 ReportNode reportNode) {
        if (voltageRegulation != null) {
            return checkVoltageRegulation(owner, voltageRegulation.getAttributes(), network, classHolder, actionOnError, reportNode);
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    private static ValidationLevel checkVoltageRegulation(@NonNull Validable owner,
                                                          VoltageRegulation.VoltageRegulationAttributes voltageRegulationAttributes,
                                                          Network network,
                                                          Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                          ActionOnError actionOnError,
                                                          ReportNode reportNode) {
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        // Only validate when the regulation is true
        // This means that we can set all attributes when regulating is false and then validate them when we set regulating to true
        if (voltageRegulationAttributes != null) {
            boolean isWithTerminal = voltageRegulationAttributes.terminal() != null;
            boolean regulating = voltageRegulationAttributes.isRegulating();

            // CHECK Regulation MODE
            validationLevel = ValidationLevel.min(validationLevel,
                checkVoltageRegulationMode(owner, regulating, voltageRegulationAttributes.mode(), isWithTerminal, classHolder, actionOnError, reportNode));
            // CHECK TERMINAL
            validationLevel = ValidationLevel.min(validationLevel,
                checkVoltageRegulationTerminal(owner, regulating, voltageRegulationAttributes.terminal(), network, classHolder, actionOnError, reportNode));
            // CHECK SLOPE attribute
            validationLevel = ValidationLevel.min(validationLevel,
                checkVoltageRegulationSlope(owner, voltageRegulationAttributes.mode(), regulating, voltageRegulationAttributes.slope(), actionOnError, reportNode));
            // CHECK Target Deadband attribute
            validationLevel = ValidationLevel.min(validationLevel,
                checkVoltageRegulationDeadband(owner, regulating, voltageRegulationAttributes.targetDeadband(), classHolder, actionOnError, reportNode));
            // CHECK Target Value attribute
            validationLevel = ValidationLevel.min(validationLevel,
                checkVoltageRegulationTargetValue(owner, regulating, voltageRegulationAttributes.targetValue(), voltageRegulationAttributes.mode(),
                        isWithTerminal, classHolder, actionOnError, reportNode));
        }
        return validationLevel;
    }

    public static ValidationLevel checkVoltageRegulationTargetValue(@NonNull Validable owner,
                                                                    double targetValue,
                                                                    RegulationMode mode,
                                                                    boolean regulating,
                                                                    boolean isWithTerminal,
                                                                    Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                                    ValidationLevel minValidationLevel,
                                                                    ReportNode reportNode) {
        return checkVoltageRegulationTargetValue(owner, regulating, targetValue, mode, isWithTerminal, classHolder,
                checkValidationActionOnError(minValidationLevel), reportNode);
    }

    private static ValidationLevel checkVoltageRegulationTargetValue(@NonNull Validable owner,
                                                                     boolean regulating,
                                                                     double targetValue,
                                                                     RegulationMode mode,
                                                                     boolean isWithTerminal,
                                                                     Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                                     ActionOnError actionOnError,
                                                                     ReportNode reportNode) {
        if (!regulating) {
            return ValidationLevel.STEADY_STATE_HYPOTHESIS;
        }

        // Ignore checkTargetValue if local regulation and Voltage or ReactivePower RegulationMode
        if (isWithTerminal || classHolder == RatioTapChanger.class) {
            if (Double.isNaN(targetValue)) {
                throwOrLogEmptyRegulationTargetValue(owner, classHolder, actionOnError, reportNode);
                return ValidationLevel.EQUIPMENT;
            }
            if (mode == RegulationMode.VOLTAGE) {
                checkDoublePositive(owner, targetValue, "voltageRegulation.targetValue");
            }
        } else {
            if (!Double.isNaN(targetValue)) {
                throwExceptionOrLogError(owner,
                    "Invalid value for voltageRegulation.targetValue, expected NaN when a terminal is not set",
                    actionOnError,
                    id -> NetworkReports.invalidVoltageRegulationTargetValueInvalid(reportNode, id));
                return ValidationLevel.EQUIPMENT;
            }
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    private static void throwOrLogEmptyRegulationTargetValue(@NonNull Validable owner, Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                             ActionOnError actionOnError, ReportNode reportNode) {
        if (classHolder == RatioTapChanger.class) {
            throwExceptionOrLogError(owner, "a regulation value has to be set for a regulating ratio tap changer", actionOnError,
                    id -> NetworkReports.regulatingRtcNoRegulationValue(reportNode, id));
        } else {
            throwExceptionOrLogError(owner, "Undefined value for voltageRegulation.targetValue, expected defined value when a terminal is set", actionOnError,
                    id -> NetworkReports.invalidVoltageRegulationTargetValueUndefined(reportNode, id));
        }
    }

    public static ValidationLevel checkVoltageRegulationDeadband(@NonNull Validable owner,
                                                                 double targetDeadband,
                                                                 boolean regulating,
                                                                 Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                                 ValidationLevel validationLevel,
                                                                 ReportNode reportNode) {
        return checkVoltageRegulationDeadband(owner, regulating, targetDeadband, classHolder, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkVoltageRegulationDeadband(@NonNull Validable owner,
                                                                  boolean regulating,
                                                                  double targetDeadband,
                                                                  Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                                  ActionOnError actionOnError,
                                                                  ReportNode reportNode) {
        if (regulating && Double.isNaN(targetDeadband) && (classHolder == ShuntCompensator.class || classHolder == RatioTapChanger.class)) {
            String validableType = classHolder == ShuntCompensator.class ? "shunt compensator" : "ratio tap changer";
            throwExceptionOrLogError(owner, "Undefined value for target deadband of regulating " + validableType, actionOnError,
                    id -> NetworkReports.targetDeadbandUndefinedValue(reportNode, validableType, id));
            return ValidationLevel.EQUIPMENT;
        }
        if (targetDeadband < 0) {
            throw new ValidationException(owner, "Unexpected value for target deadband of " + classHolder.getSimpleName() + ": " + targetDeadband + " < 0");
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static ValidationLevel checkVoltageRegulationSlope(@NonNull Validable owner, double slope, RegulationMode mode, boolean regulating, ValidationLevel validationLevel, ReportNode reportNode) {
        return checkVoltageRegulationSlope(owner, mode, regulating, slope, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkVoltageRegulationSlope(@NonNull Validable owner, RegulationMode mode, boolean regulating, double slope, ActionOnError actionOnError, ReportNode reportNode) {
        Set<RegulationMode> slopeMode = Set.of(RegulationMode.VOLTAGE_PER_REACTIVE_POWER, RegulationMode.REACTIVE_POWER_PER_ACTIVE_POWER);
        if (mode != null && Double.isNaN(slope) && slopeMode.contains(mode) && regulating) {
            throwExceptionOrLogError(owner,
                "Undefined value for voltageRegulation.slope. Must be not null for regulationMode VOLTAGE_PER_REACTIVE_POWER and REACTIVE_POWER_PER_ACTIVE_POWER",
                actionOnError,
                id -> NetworkReports.invalidVoltageRegulationSlope(reportNode, id));
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static ValidationLevel checkVoltageRegulationTerminal(@NonNull Validable owner,
                                                                 Terminal terminal,
                                                                 boolean regulating,
                                                                 Network network,
                                                                 Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                                 ValidationLevel validationLevel,
                                                                 ReportNode reportNode) {
        return checkVoltageRegulationTerminal(owner, regulating, terminal, network, classHolder, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkVoltageRegulationTerminal(@NonNull Validable owner, boolean regulating, Terminal terminal,
                                                                  Network network, Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                                  ActionOnError actionOnError, ReportNode reportNode) {
        if (terminal != null && terminal.getVoltageLevel().getNetwork() != network) {
            throw new ValidationException(owner, "voltageRegulation.terminal is not part of the network");
        }
        if (regulating && terminal == null && classHolder == RatioTapChanger.class) {
            throwExceptionOrLogError(owner, "a regulation terminal has to be set for a regulating ratio tap changer", actionOnError,
                    id -> NetworkReports.regulatingRtcNoRegulationTerminal(reportNode, id));
            return ValidationLevel.EQUIPMENT;
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    public static ValidationLevel checkVoltageRegulationMode(@NonNull Validable owner,
                                                             RegulationMode mode,
                                                             boolean regulating,
                                                             boolean isRemote,
                                                             Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                             ValidationLevel validationLevel,
                                                             ReportNode reportNode) {
        return checkVoltageRegulationMode(owner, regulating, mode, isRemote, classHolder, checkValidationActionOnError(validationLevel), reportNode);
    }

    private static ValidationLevel checkVoltageRegulationMode(@NonNull Validable owner,
                                                              boolean regulating,
                                                              RegulationMode mode,
                                                              boolean isRemote,
                                                              Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                              ActionOnError actionOnError,
                                                              ReportNode reportNode) {
        if (regulating && mode == null) {
            throwOrLogNoRegulationMode(owner, classHolder, actionOnError, reportNode);
            return ValidationLevel.EQUIPMENT;
        } else if (mode != null) {
            // CHECK ALLOWED MODE
            Set<RegulationMode> allowedModes = VoltageRegulationUtils.getSettableRegulationModes(classHolder, isRemote, regulating);
            if (!allowedModes.contains(mode)) {
                String allowedModesString = allowedModes.stream().map(RegulationMode::name).collect(Collectors.joining(", "));
                String message;
                if (regulating) {
                    message = String.format("The current regulationMode is %s but allowed modes are [%s] when the terminal is %s.",
                            mode, allowedModesString, isRemote ? "set" : "not set");
                } else {
                    message = String.format("The current regulationMode is %s but allowed modes are [%s] when not regulating.",
                            mode, allowedModesString);
                }
                throw new ValidationException(owner, message);
            }
        }
        return ValidationLevel.STEADY_STATE_HYPOTHESIS;
    }

    private static void throwOrLogNoRegulationMode(@NonNull Validable owner, Class<? extends VoltageRegulationHolder<?>> classHolder,
                                                   ActionOnError actionOnError, ReportNode reportNode) {
        if (classHolder == RatioTapChanger.class) {
            throwExceptionOrLogError(owner, "regulation mode of regulating ratio tap changer must be given", actionOnError,
                    id -> NetworkReports.regulatingRtcNoRegulationMode(reportNode, id));
        } else {
            throwExceptionOrLogError(owner, "Undefined value for voltageRegulation.regulationMode", actionOnError,
                    id -> NetworkReports.invalidVoltageRegulationMode(reportNode, id));
        }
    }

    private static ValidationLevel checkOperationalLimitsGroup(Validable validable, OperationalLimitsGroup operationalLimitsGroup,
                                                               ValidationLevel previous, ActionOnError actionOnError, ReportNode reportNode) {
        ValidationLevel[] validationLevel = new ValidationLevel[1];
        validationLevel[0] = previous;
        operationalLimitsGroup.getCurrentLimits()
            .ifPresent(l -> validationLevel[0] = checkLoadingLimits(validable, l, validationLevel[0], actionOnError, reportNode));
        operationalLimitsGroup.getApparentPowerLimits()
            .ifPresent(l -> validationLevel[0] = checkLoadingLimits(validable, l, validationLevel[0], actionOnError, reportNode));
        operationalLimitsGroup.getActivePowerLimits()
            .ifPresent(l -> validationLevel[0] = checkLoadingLimits(validable, l, validationLevel[0], actionOnError, reportNode));
        return validationLevel[0];
    }

    private static ValidationLevel checkLoadingLimits(Validable validable, LoadingLimits limits, ValidationLevel validationLevel,
                                                      ActionOnError actionOnError, ReportNode reportNode) {
        double permanentLimit = limits.getDetectionKind() == DetectionKind.HIGH ? limits.getPermanentLimit() : Double.NaN;
        return ValidationLevel.min(validationLevel, checkLoadingLimits(validable, permanentLimit, limits.getPermanentLimitName(),
            limits.getDetectionKind(), limits.getTemporaryLimits(), actionOnError, reportNode));
    }

    public static ValidationLevel validate(Collection<Identifiable<?>> identifiables, boolean allChecks,
                                           ActionOnError actionOnError, ValidationLevel previous, ReportNode reportNode) {
        Objects.requireNonNull(identifiables);
        Objects.requireNonNull(previous);
        Objects.requireNonNull(reportNode);
        if (checkValidationLevel(previous)) {
            return previous;
        }
        ValidationLevel validationLevel = ValidationLevel.STEADY_STATE_HYPOTHESIS;
        for (Identifiable<?> identifiable : identifiables) {
            validationLevel = checkIdentifiable(identifiable, validationLevel, actionOnError, reportNode);
            if (!allChecks && validationLevel == ValidationLevel.MINIMUM_VALUE) {
                return validationLevel;
            }
        }
        return validationLevel;
    }

    private static boolean checkValidationLevel(ValidationLevel validationLevel) {
        return validationLevel.compareTo(ValidationLevel.STEADY_STATE_HYPOTHESIS) >= 0;
    }

    private static ActionOnError checkValidationActionOnError(ValidationLevel validationLevel) {
        return validationLevel.compareTo(ValidationLevel.STEADY_STATE_HYPOTHESIS) >= 0 ? ActionOnError.THROW_EXCEPTION : ActionOnError.IGNORE;
    }

}
