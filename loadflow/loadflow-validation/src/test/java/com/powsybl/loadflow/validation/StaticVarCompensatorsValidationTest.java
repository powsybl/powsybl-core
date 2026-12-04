/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.StaticVarCompensator;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.Terminal.BusView;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.regulation.VoltageRegulation;
import com.powsybl.loadflow.validation.data.SvcData;
import com.powsybl.loadflow.validation.io.ValidationWriter;
import org.apache.commons.io.output.NullWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.eu>}
 * @author Samir Romdhani {@literal <samir.romdhani at rte-france.com>}
 */
class StaticVarCompensatorsValidationTest extends AbstractValidationTest {

    private static final double P = 0;
    private static final double Q = 3.72344;
    private static final double V = 380;
    private static final double NOMINAL_V = 380;
    private static final double REACTIVE_POWER_SETPOINT = 3.72344;
    private static final double VOLTAGE_SETPOINT = 380;
    private static final double B_MIN = -0.01;
    private static final double B_MAX = 0.1;
    private static final boolean CONNECTED = true;
    private static final boolean MAIN_COMPONENT = true;
    private static final double Q_MAX = -B_MIN * V * V;
    private static final double Q_MIN = -B_MAX * V * V;

    private BusView svcBusView;
    private Terminal svcTerminal;
    private StaticVarCompensator svc;

    @Override
    @BeforeEach
    void setUp() throws IOException {
        super.setUp();
        setUpSVCMocks();
    }

    private static SvcData svcData(double p, double q, double v, double reactivePowerSetpoint, double voltageSetpoint,
                                   RegulationMode mode, boolean regulating, double bMin, double bMax, boolean mainComponent) {
        return new SvcData("test", p, q, v, v, NOMINAL_V, reactivePowerSetpoint, voltageSetpoint, mode, regulating,
                bMin, bMax, CONNECTED, mainComponent);
    }

    private static SvcData reactivePowerData(double p, double q) {
        return svcData(p, q, V, REACTIVE_POWER_SETPOINT, VOLTAGE_SETPOINT, RegulationMode.REACTIVE_POWER, true, B_MIN, B_MAX, MAIN_COMPONENT);
    }

    private static SvcData voltageData(double q, double vControlled) {
        return new SvcData("test", P, q, vControlled, V, NOMINAL_V, REACTIVE_POWER_SETPOINT, VOLTAGE_SETPOINT,
                RegulationMode.VOLTAGE, true, B_MIN, B_MAX, CONNECTED, MAIN_COMPONENT);
    }

    private void setUpSVCMocks() {
        Bus svcBus = mock(Bus.class);
        when(svcBus.getV()).thenReturn(V);
        when(svcBus.isInMainConnectedComponent()).thenReturn(MAIN_COMPONENT);

        svcBusView = mock(BusView.class);
        when(svcBusView.getBus()).thenReturn(svcBus);
        when(svcBusView.getConnectableBus()).thenReturn(svcBus);

        VoltageLevel voltageLevel = mock(VoltageLevel.class);
        when(voltageLevel.getNominalV()).thenReturn(NOMINAL_V);

        svcTerminal = mock(Terminal.class);
        when(svcTerminal.getP()).thenReturn(P);
        when(svcTerminal.getQ()).thenReturn(Q);
        when(svcTerminal.getBusView()).thenReturn(svcBusView);
        when(svcTerminal.getVoltageLevel()).thenReturn(voltageLevel);

        svc = mock(StaticVarCompensator.class);
        when(svc.getId()).thenReturn("svc");
        when(svc.getTerminal()).thenReturn(svcTerminal);
        when(svc.getRegulatingTargetQ()).thenReturn(REACTIVE_POWER_SETPOINT);
        when(svc.getRegulatingTargetV()).thenReturn(VOLTAGE_SETPOINT);
        when(svc.getBmin()).thenReturn(B_MIN);
        when(svc.getBmax()).thenReturn(B_MAX);
        mockVoltageRegulation(RegulationMode.REACTIVE_POWER, true);
    }

    private void mockVoltageRegulation(RegulationMode mode, boolean regulating) {
        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.getMode()).thenReturn(mode);
        when(voltageRegulation.isRegulating()).thenReturn(regulating);
        when(svc.getVoltageRegulation()).thenReturn(voltageRegulation);
    }

    @Test
    void checkSvcValuesActivePower() {
        // |p| <= e: active power should be equal to 0
        assertTrue(StaticVarCompensatorsValidation.checkSVC(reactivePowerData(P, Q), strictConfig, NullWriter.INSTANCE));
        assertTrue(StaticVarCompensatorsValidation.checkSVC(reactivePowerData(-0.01, Q), strictConfig, NullWriter.INSTANCE));
        assertFalse(StaticVarCompensatorsValidation.checkSVC(reactivePowerData(-39.8, Q), strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkSvcValuesWhenNotRegulating() {
        // if regulating = false then reactive power should be equal to 0
        SvcData notRegulating = svcData(P, Q, V, REACTIVE_POWER_SETPOINT, VOLTAGE_SETPOINT, RegulationMode.REACTIVE_POWER, false, B_MIN, B_MAX, MAIN_COMPONENT);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(notRegulating, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkSvcValuesReactivePowerMode() {
        // REACTIVE_POWER mode: expected q = REACTIVE_POWER_SETPOINT
        SvcData svcDataSlightlyInvalid = reactivePowerData(P, REACTIVE_POWER_SETPOINT + 0.05);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svcDataSlightlyInvalid, strictConfig, NullWriter.INSTANCE));
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svcDataSlightlyInvalid, looseConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkSvcValuesReactivePowerModeWithNaN() {
        SvcData nanSetpoint = svcData(P, Q, V, Double.NaN, VOLTAGE_SETPOINT, RegulationMode.REACTIVE_POWER, true, B_MIN, B_MAX, MAIN_COMPONENT);
        SvcData nanBMin = svcData(P, Q, V, REACTIVE_POWER_SETPOINT, VOLTAGE_SETPOINT, RegulationMode.REACTIVE_POWER, true, Double.NaN, B_MAX, MAIN_COMPONENT);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(nanSetpoint, looseConfig, NullWriter.INSTANCE));
        assertFalse(StaticVarCompensatorsValidation.checkSVC(nanBMin, looseConfig, NullWriter.INSTANCE));
        looseConfig.setOkMissingValues(true);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(nanSetpoint, looseConfig, NullWriter.INSTANCE));
        assertTrue(StaticVarCompensatorsValidation.checkSVC(nanBMin, looseConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkSvcValuesVoltageMode() {
        // V at setpoint: q within [qMin, qMax]
        assertTrue(StaticVarCompensatorsValidation.checkSVC(voltageData(0, VOLTAGE_SETPOINT), strictConfig, NullWriter.INSTANCE));
        assertFalse(StaticVarCompensatorsValidation.checkSVC(voltageData(Q_MAX + 1, VOLTAGE_SETPOINT), strictConfig, NullWriter.INSTANCE));

        double vBelowSetpoint = 360; // < VOLTAGE_SETPOINT = 380 kV
        // V < setpoint: q must be qMax
        assertTrue(StaticVarCompensatorsValidation.checkSVC(voltageData(Q_MAX, vBelowSetpoint), strictConfig, NullWriter.INSTANCE));
        assertFalse(StaticVarCompensatorsValidation.checkSVC(voltageData(Q_MAX - 100, vBelowSetpoint), strictConfig, NullWriter.INSTANCE));

        double vAboveSetpoint = 400; // > VOLTAGE_SETPOINT = 380 kV
        // V > setpoint: q must be qMin
        assertTrue(StaticVarCompensatorsValidation.checkSVC(voltageData(Q_MIN, vAboveSetpoint), strictConfig, NullWriter.INSTANCE));
        assertFalse(StaticVarCompensatorsValidation.checkSVC(voltageData(Q_MIN + 100, vAboveSetpoint), strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkSvcValuesVoltageModeWithNaN() {
        SvcData nanBMin = svcData(P, Q, V, REACTIVE_POWER_SETPOINT, VOLTAGE_SETPOINT, RegulationMode.VOLTAGE, true, Double.NaN, B_MAX, MAIN_COMPONENT);
        SvcData nanBMax = svcData(P, Q, V, REACTIVE_POWER_SETPOINT, VOLTAGE_SETPOINT, RegulationMode.VOLTAGE, true, B_MIN, Double.NaN, MAIN_COMPONENT);
        SvcData nanVoltageSetpoint = svcData(P, Q, V, REACTIVE_POWER_SETPOINT, Double.NaN, RegulationMode.VOLTAGE, true, B_MIN, B_MAX, MAIN_COMPONENT);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(nanBMin, strictConfig, NullWriter.INSTANCE));
        assertFalse(StaticVarCompensatorsValidation.checkSVC(nanBMax, strictConfig, NullWriter.INSTANCE));
        assertFalse(StaticVarCompensatorsValidation.checkSVC(nanVoltageSetpoint, strictConfig, NullWriter.INSTANCE));
        strictConfig.setOkMissingValues(true);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(nanBMin, strictConfig, NullWriter.INSTANCE));
        assertTrue(StaticVarCompensatorsValidation.checkSVC(nanBMax, strictConfig, NullWriter.INSTANCE));
        assertTrue(StaticVarCompensatorsValidation.checkSVC(nanVoltageSetpoint, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkSvcValuesOutsideMainComponentAreSkipped() {
        SvcData svcDataMainComponent = svcData(P, -16000, 420, REACTIVE_POWER_SETPOINT, VOLTAGE_SETPOINT, RegulationMode.VOLTAGE, true, B_MIN, B_MAX, true);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svcDataMainComponent, strictConfig, NullWriter.INSTANCE));

        SvcData svcDataNotMainComponent = svcData(P, -16000, 420, REACTIVE_POWER_SETPOINT, VOLTAGE_SETPOINT, RegulationMode.VOLTAGE, true, B_MIN, B_MAX, false);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svcDataNotMainComponent, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkSvcValuesWithoutFlows() {
        // reactivePowerSetpoint must be 0 if p or q is missing
        assertFalse(StaticVarCompensatorsValidation.checkSVC(reactivePowerData(Double.NaN, Double.NaN), strictConfig, NullWriter.INSTANCE));
        SvcData zeroSetpoint = svcData(Double.NaN, Double.NaN, V, 0, VOLTAGE_SETPOINT, RegulationMode.VOLTAGE, true, B_MIN, B_MAX, MAIN_COMPONENT);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(zeroSetpoint, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkSvc() {
        // active power should be equal to 0
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        Mockito.when(svcTerminal.getP()).thenReturn(-39.8);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));

        // the unit is disconnected
        Mockito.when(svcBusView.getBus()).thenReturn(null);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkNetworkSvcs() throws IOException {
        Network network = mock(Network.class);
        when(network.getId()).thenReturn("network");
        when(network.getStaticVarCompensatorStream()).thenAnswer(dummy -> Stream.of(svc));

        assertTrue(StaticVarCompensatorsValidation.checkSVCs(network, looseConfig, data));

        assertTrue(ValidationType.SVCS.check(network, looseConfig, tmpDir));

        ValidationWriter validationWriter = ValidationUtils.createValidationWriter(network.getId(), looseConfig, NullWriter.INSTANCE, ValidationType.SVCS);
        assertTrue(ValidationType.SVCS.check(network, looseConfig, validationWriter));
    }

    @DisplayName("Rule: active power should be equal to 0")
    @Test
    void checkSVCActivePowerShouldBeZeroWithinThreshold() {
        // Given (p = 0)
        when(svcTerminal.getP()).thenReturn(0.0);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        // Given (p = 0.01 ~ threshold)
        when(svcTerminal.getP()).thenReturn(0.01);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        // Given (p > 0.01)
        when(svcTerminal.getP()).thenReturn(0.02);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: reactivePowerSetpoint must be 0 if p or q is missing")
    @Test
    void checkSVCReactivePowerSetpointWhenPOrQMissing() {
        // non-zero setpoint with missing p/q => KO
        when(svcTerminal.getP()).thenReturn(Double.NaN);
        when(svcTerminal.getQ()).thenReturn(Double.NaN);
        when(svc.getRegulatingTargetQ()).thenReturn(5.0);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        // zero setpoint with missing p/q => OK
        when(svc.getRegulatingTargetQ()).thenReturn(0.0);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: regulationMode = REACTIVE_POWER, OK only if okMissingValues=true")
    @Test
    void checkSVCReactivePowerModeMissingInputs() {
        // Given regulation enabled, and regulationMode is REACTIVE_POWER
        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.getTargetValue()).thenReturn(REACTIVE_POWER_SETPOINT); // regulationMode = REACTIVE_POWER
        when(voltageRegulation.getMode()).thenReturn(RegulationMode.REACTIVE_POWER);
        when(voltageRegulation.isRegulating()).thenReturn(true);
        when(svc.getVoltageRegulation()).thenReturn(voltageRegulation);
        when(svc.isRegulating()).thenReturn(true);
        // Given Rule1, Rule2 (OK)
        when(svcTerminal.getP()).thenReturn(0.0);
        when(svc.getRegulatingTargetQ()).thenReturn(Double.NaN);
        // When
        strictConfig.setOkMissingValues(false);
        // Then
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        // When
        strictConfig.setOkMissingValues(true);
        // Then
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: regulationMode = REACTIVE_POWER, Q must match reactivePowerSetpoint")
    @Test
    void checkSVCReactivePowerModeQMustMatchSetpoint() {
        // Given regulation enabled, and regulationMode is REACTIVE_POWER
        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.getTargetValue()).thenReturn(3.0);
        when(voltageRegulation.getMode()).thenReturn(RegulationMode.REACTIVE_POWER);
        when(voltageRegulation.isRegulating()).thenReturn(true);
        when(svc.getVoltageRegulation()).thenReturn(voltageRegulation);
        when(svc.isRegulating()).thenReturn(true);

        when(svcTerminal.getP()).thenReturn(0.0);
        when(svc.getRegulatingTargetQ()).thenReturn(3.0);
        // When
        when(svcTerminal.getQ()).thenReturn(3.01);
        // Then
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        // When
        when(svcTerminal.getQ()).thenReturn(3.5); // diff > (threshold = 0.01)
        // Then
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: regulationMode = VOLTAGE, OK only if okMissingValues=true")
    @Test
    void checkSVCVoltageModeMissingInputs() {
        // Given regulation enabled, and regulationMode is VOLTAGE
        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.getTargetValue()).thenReturn(Double.NaN);
        when(voltageRegulation.getMode()).thenReturn(RegulationMode.VOLTAGE);
        when(voltageRegulation.isRegulating()).thenReturn(true);
        when(svc.getVoltageRegulation()).thenReturn(voltageRegulation);
        when(svc.isRegulating()).thenReturn(true);
        // Given Rule1, Rule 2 (OK)
        when(svcTerminal.getQ()).thenReturn(0.0);
        when(svc.getRegulatingTargetV()).thenReturn(Double.NaN);
        // When
        strictConfig.setOkMissingValues(false);
        // Then
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        // When
        strictConfig.setOkMissingValues(true);
        // Then
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: regulationMode = VOLTAGE, V controlled < V setPoint, then Q must match maxQ.")
    @Test
    void checkSVCVoltageModeVLowerThanSetpoint() {
        // Given regulation enabled, and regulationMode is VOLTAGE
        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.getTargetValue()).thenReturn(380.0);
        when(voltageRegulation.getMode()).thenReturn(RegulationMode.VOLTAGE);
        when(voltageRegulation.isRegulating()).thenReturn(true);
        when(svc.getVoltageRegulation()).thenReturn(voltageRegulation);
        when(svc.isRegulating()).thenReturn(true);
        when(svcTerminal.getP()).thenReturn(0.0);
        // Given V controlled < V setpoint
        Terminal regulatingTerminal = regulatingTerminalWithVoltage(360.0); // V controlled = 360.0
        when(svc.getRegulatingTerminal()).thenReturn(regulatingTerminal);
        when(svc.getRegulatingTargetV()).thenReturn(380.0); // V setpoint 380.0
        // Given q matching Qmax
        when(svcTerminal.getQ()).thenReturn(Q_MAX);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        // Given q not matching Qmax
        when(svcTerminal.getQ()).thenReturn(1300.0);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: regulationMode = VOLTAGE, V regulation > V setPoint, then Q must match minQ")
    @Test
    void checkSVCVoltageModeVHigherThanSetpoint() {
        // Given regulation enabled, and regulationMode is VOLTAGE
        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.getTargetValue()).thenReturn(380.0);
        when(voltageRegulation.getMode()).thenReturn(RegulationMode.VOLTAGE);
        when(voltageRegulation.isRegulating()).thenReturn(true);
        when(svc.getVoltageRegulation()).thenReturn(voltageRegulation);
        when(svc.isRegulating()).thenReturn(true);
        when(svcTerminal.getP()).thenReturn(0.0);
        // Given V controlled > V setpoint
        Terminal regulatingTerminal = regulatingTerminalWithVoltage(400.0); // V controlled = 400.0
        when(svc.getRegulatingTerminal()).thenReturn(regulatingTerminal);
        when(svc.getRegulatingTargetV()).thenReturn(380.0); // V setpoint 380.0
        // Given q matching Qmin
        when(svcTerminal.getQ()).thenReturn(Q_MIN);
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        // Given q not matching Qmin
        when(svcTerminal.getQ()).thenReturn(-13000.0);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: regulationMode = VOLTAGE, V regulation ~ V setPoint, then Q must be within [minQ, maxQ]")
    @Test
    void checkSVCVoltageModeVAtSetpoint() {
        // Given regulation enabled, and regulationMode is VOLTAGE
        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.getTargetValue()).thenReturn(380.0);
        when(voltageRegulation.getMode()).thenReturn(RegulationMode.VOLTAGE);
        when(voltageRegulation.isRegulating()).thenReturn(true);
        when(svc.getVoltageRegulation()).thenReturn(voltageRegulation);
        when(svc.isRegulating()).thenReturn(true);
        when(svcTerminal.getP()).thenReturn(0.0);
        // Given V controlled ~ V setpoint
        Terminal regulatingTerminal = regulatingTerminalWithVoltage(380.0); // V controlled = 380.0.0
        when(svc.getRegulatingTerminal()).thenReturn(regulatingTerminal);
        when(svc.getRegulatingTargetV()).thenReturn(380.0); // V setpoint 380.0
        // Given q inside bounds [-14440.0, 1444.0]
        when(svcTerminal.getQ()).thenReturn(0.0); // inside bounds [-14440.0, 1444.0]
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        // Given q outside bounds [-14440.0, 1444.0]
        when(svcTerminal.getQ()).thenReturn(2000.0);
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: regulationMode = VOLTAGE, if regulating is false then reactive power (Q) should be equal to 0 ")
    @Test
    void checkSVCWhenNoRegulatingQShouldBeZero() {
        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.getTargetValue()).thenReturn(380.0);
        when(voltageRegulation.getMode()).thenReturn(RegulationMode.VOLTAGE);
        when(voltageRegulation.isRegulating()).thenReturn(false);
        when(svc.getVoltageRegulation()).thenReturn(voltageRegulation);
        when(svc.isRegulating()).thenReturn(false);
        when(svcTerminal.getP()).thenReturn(0.0);
        when(svcTerminal.getQ()).thenReturn(0.009); // ~ threshold => invalid result
        assertTrue(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
        when(svcTerminal.getQ()).thenReturn(0.02); // > threshold => invalid result
        assertFalse(StaticVarCompensatorsValidation.checkSVC(svc, strictConfig, NullWriter.INSTANCE));
    }

    private Terminal regulatingTerminalWithVoltage(double vControlled) {
        Bus controlledBus = mock(Bus.class);
        when(controlledBus.getV()).thenReturn(vControlled);

        BusView controlledBusView = mock(BusView.class);
        when(controlledBusView.getBus()).thenReturn(controlledBus);

        Terminal regulatingTerminal = mock(Terminal.class);
        when(regulatingTerminal.getBusView()).thenReturn(controlledBusView);
        return regulatingTerminal;
    }
}
