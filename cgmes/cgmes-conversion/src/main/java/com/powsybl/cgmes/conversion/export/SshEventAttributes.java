/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

/**
 * The attributes of the IIDM network events that change the SSH data.
 * {@link SshExportedIdentifiables} selects the changed identifiables with them, and {@link SteadyStateHypothesisExport} reads the old values with them.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
final class SshEventAttributes {

    static final String OPEN = "open";
    static final String P0 = "p0";
    static final String Q0 = "q0";
    static final String TARGET_P = "targetP";
    static final String TARGET_V = "targetV";
    static final String TARGET_VDC = "targetVdc";
    static final String LOCAL_TARGET_Q = "localTargetQ";
    static final String LOCAL_TARGET_V = "localTargetV";
    static final String MIN_P = "minP";
    static final String MAX_P = "maxP";
    static final String REACTIVE_LIMITS = "reactiveLimits";
    static final String SECTION_COUNT = "sectionCount";
    static final String POWER_FACTOR = "powerFactor";
    static final String LOSS_FACTOR = "lossFactor";
    static final String ACTIVE_POWER_SETPOINT = "activePowerSetpoint";
    static final String CONVERTERS_MODE = "convertersMode";
    static final String NOMINAL_V = "nominalV";
    static final String R = "r";
    static final String CONTROL_MODE = "controlMode";
    static final String VOLTAGE_REGULATION_ON = "voltageRegulationOn";
    static final String INTERCHANGE_TARGET = "interchangeTarget";

    /** The prefix of the attributes of the voltage regulation of a holder. */
    static final String VOLTAGE_REGULATION = "VoltageRegulation.";
    static final String REGULATING = VOLTAGE_REGULATION + "isRegulating";
    static final String TARGET_VALUE = VOLTAGE_REGULATION + "TargetValue";
    static final String TARGET_DEADBAND = VOLTAGE_REGULATION + "TargetDeadband";
    static final String REGULATION_MODE = VOLTAGE_REGULATION + "RegulationMode";

    /** The connection of a terminal: connected, connected1, connected2, connected3. */
    static final String CONNECTED = "connected";
    /** The connection of a DC terminal: connected_dc, connected_dc1, connected_dc2. */
    static final String CONNECTED_DC = "connected_dc";

    /** The tap changers of a transformer: ratioTapChanger.tapPosition, or ratioTapChanger2.tapPosition for the leg 2 of a three windings transformer. */
    static final String RATIO_TAP_CHANGER_ATTRIBUTE = "ratioTapChanger";
    static final String PHASE_TAP_CHANGER_ATTRIBUTE = "phaseTapChanger";
    static final String TAP_POSITION = "tapPosition";
    static final String PHASE_TAP_CHANGER_REGULATING = "regulating";
    static final String PHASE_TAP_CHANGER_REGULATION_MODE = "regulationMode";
    static final String PHASE_TAP_CHANGER_REGULATION_VALUE = "regulationValue";
    static final String PHASE_TAP_CHANGER_TARGET_DEADBAND = "targetDeadband";

    /** The attributes of the extensions. */
    static final String REFERENCE_PRIORITY = "referencePriority";
    static final String PARTICIPATION_FACTOR = "participationFactor";

    private SshEventAttributes() {
    }
}
