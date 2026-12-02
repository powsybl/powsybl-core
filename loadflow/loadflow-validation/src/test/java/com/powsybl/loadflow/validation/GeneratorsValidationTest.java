/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ReactiveLimits;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.Terminal.BusView;
import com.powsybl.iidm.network.regulation.RegulationMode;
import com.powsybl.iidm.network.regulation.VoltageRegulation;
import com.powsybl.loadflow.validation.data.GeneratorData;
import com.powsybl.loadflow.validation.io.ValidationWriter;
import org.apache.commons.io.output.NullWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.eu>}
 * @author Samir Romdhani {@literal <samir.romdhani at rte-france.com>}
 */
class GeneratorsValidationTest extends AbstractValidationTest {

    private static final double DEFAULT_P = -39.5056;
    private static final double DEFAULT_Q = 3.72344;
    private static final double DEFAULT_V = 380.0;
    private static final double DEFAULT_TARGET_P = 39.5056;
    private static final double DEFAULT_TARGET_Q = -3.72344;
    private static final double DEFAULT_TARGET_V = 380.0;
    private static final double DEFAULT_MIN_P = 25.0;
    private static final double DEFAULT_MAX_P = 45.0;
    private static final double DEFAULT_MIN_Q = -10.0;
    private static final double DEFAULT_MAX_Q = 0.0;

    private final String regulationMode = RegulationMode.VOLTAGE.name();
    private final boolean regulating = true;
    private final boolean connected = true;
    private final boolean mainComponent = true;

    private BusView genBusView;
    private Terminal genTerminal;
    private Generator generator;

    private GeneratorData data(double p, double q, double v,
                               double targetP, double targetQ, double targetV,
                               String regulationMode, boolean regulating,
                               double minQ, double maxQ,
                               boolean mainComponent) {
        return new GeneratorData("test", p, q, v, targetP, targetQ, targetV,
                regulationMode, regulating, DEFAULT_MIN_P, DEFAULT_MAX_P, minQ, maxQ,
                connected, mainComponent, BalanceTypeGuesser.NO_BALANCING_GUESSER);
    }

    private static boolean check(GeneratorData d, ValidationConfig config) {
        return GeneratorsValidation.checkGenerator(d, config, NullWriter.INSTANCE);
    }

    @Override
    @BeforeEach
    void setUp() throws IOException {
        super.setUp();
        setUpGeneratorMocks();
    }

    private void setUpGeneratorMocks() {
        Bus genBus = mock(Bus.class);
        when(genBus.getV()).thenReturn(DEFAULT_V);
        when(genBus.isInMainConnectedComponent()).thenReturn(true);

        genBusView = mock(BusView.class);
        when(genBusView.getBus()).thenReturn(genBus);
        when(genBusView.getConnectableBus()).thenReturn(genBus);

        genTerminal = mock(Terminal.class);
        when(genTerminal.getP()).thenReturn(DEFAULT_P);
        when(genTerminal.getQ()).thenReturn(DEFAULT_Q);
        when(genTerminal.getBusView()).thenReturn(genBusView);

        ReactiveLimits genReactiveLimits = mock(ReactiveLimits.class);
        when(genReactiveLimits.getMinQ(anyDouble())).thenReturn(DEFAULT_MIN_Q);
        when(genReactiveLimits.getMaxQ(anyDouble())).thenReturn(DEFAULT_MAX_Q);
        when(genReactiveLimits.getMinQ(anyDouble())).thenReturn(DEFAULT_MIN_Q);
        when(genReactiveLimits.getMaxQ(anyDouble())).thenReturn(DEFAULT_MAX_Q);

        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.isRegulating()).thenReturn(true);
        when(voltageRegulation.getMode()).thenReturn(RegulationMode.REACTIVE_POWER);
        when(voltageRegulation.getTerminal()).thenReturn(genTerminal);
        when(voltageRegulation.getTargetValue()).thenReturn(DEFAULT_TARGET_Q);

        generator = mock(Generator.class);
        when(generator.getId()).thenReturn("gen");
        when(generator.getTerminal()).thenReturn(genTerminal);
        when(generator.getVoltageRegulation()).thenReturn(voltageRegulation);
        when(generator.getTargetP()).thenReturn(DEFAULT_TARGET_P);
        when(generator.getLocalTargetQ()).thenReturn(Double.NaN);
        when(generator.getLocalTargetV()).thenReturn(DEFAULT_TARGET_V);
        when(generator.getRegulatingTargetQ()).thenReturn(DEFAULT_TARGET_Q);
        when(generator.getRegulatingTargetV()).thenReturn(DEFAULT_TARGET_V);
        when(generator.getMaxP()).thenReturn(DEFAULT_MAX_P);
        when(generator.getMinP()).thenReturn(DEFAULT_MIN_P);
        when(generator.getReactiveLimits()).thenReturn(genReactiveLimits);
    }

    @Test
    void checkGeneratorFailsWhenPDoesNotMatchTargetP() {
        // active power should be equal to setpoint
        assertTrue(GeneratorsValidation.checkGenerator(generator, strictConfig, NullWriter.INSTANCE));
        Mockito.when(genTerminal.getP()).thenReturn(-39.8);
        assertFalse(GeneratorsValidation.checkGenerator(generator, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkGeneratorIsSkippedWhenDisconnected() {
        when(genTerminal.getP()).thenReturn(DEFAULT_TARGET_P);
        // the unit is disconnected
        when(genBusView.getBus()).thenReturn(null);
        assertTrue(GeneratorsValidation.checkGenerator(generator, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkActivePowerMatchesSetpoint() {
        assertTrue(check(data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
        assertFalse(check(data(-39.8, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
    }

    @Test
    void checkActivePowerWithNanTargetP() {
        GeneratorData d = data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, Double.NaN, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent);
        assertFalse(check(d, strictConfig));
        strictConfig.setOkMissingValues(true);
        assertTrue(check(d, strictConfig));
    }

    @Test
    void checkReactivePowerMatchesSetpointWhenNotVoltageRegulating() {
        String mode = RegulationMode.REACTIVE_POWER.name();
        assertTrue(check(data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                mode, false, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
        assertFalse(check(data(DEFAULT_P, 3.7, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                mode, false, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
        assertTrue(check(data(DEFAULT_P, 3.7, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                mode, false, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), looseConfig));
    }

    @Test
    void checkReactivePowerWithNanTargetQ() {
        String mode = RegulationMode.REACTIVE_POWER.name();
        GeneratorData generatorData = data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, Double.NaN, DEFAULT_TARGET_V,
                mode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent);
        assertFalse(check(generatorData, looseConfig));
        looseConfig.setOkMissingValues(true);
        assertTrue(check(generatorData, looseConfig));
    }

    @Test
    void checkVoltageRegulationAtTargetVWithinBounds() {
        // VoltageRegulation valid when V at Target and Q within bounds
        assertTrue(check(data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
        // voltageRegulation Invalid when V not at Target
        assertFalse(check(data(DEFAULT_P, DEFAULT_Q, 400.0, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
        // VoltageRegulation Invalid when V at Target but Q out of bounds
        assertFalse(check(data(DEFAULT_P, 11.0, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
    }

    @Test
    void checkMainComponentSkipped() {
        assertTrue(check(data(DEFAULT_P, 11.0, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                RegulationMode.VOLTAGE.name(), regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, false), strictConfig));
    }

    @Test
    void checkVoltageRegulationWithNanBoundsOrTargetV() {
        // minQ / maxQ / targetV: NaN
        assertFalse(check(data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, Double.NaN, DEFAULT_MAX_Q, mainComponent), strictConfig));
        assertFalse(check(data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, Double.NaN, mainComponent), strictConfig));
        assertFalse(check(data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, Double.NaN,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
        // same inputs accepted when missing values are tolerated
        strictConfig.setOkMissingValues(true);
        assertTrue(check(data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, Double.NaN, DEFAULT_MAX_Q, mainComponent), strictConfig));
        assertTrue(check(data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, Double.NaN, mainComponent), strictConfig));
        assertTrue(check(data(DEFAULT_P, DEFAULT_Q, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, Double.NaN,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
    }

    @Test
    void checkVoltageRegulationHighVRequiresMinQ() {
        // qGen at minQ but V < targetV => not valid
        double qAtMinQ = -DEFAULT_MIN_Q;
        double vBelowTarget = 360.0;
        assertFalse(check(data(DEFAULT_P, qAtMinQ, vBelowTarget, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));

        // qGen at minQ and V > targetV => valid
        double vAboveTarget = 400.0;
        assertTrue(check(data(DEFAULT_P, qAtMinQ, vAboveTarget, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));

        // V > targetV but qGen not at minQ => not valid
        double qNotAtLimit = 5.0;
        assertFalse(check(data(DEFAULT_P, qNotAtLimit, vAboveTarget, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
    }

    @Test
    void checkInvertedReactiveBounds() {
        // maxQ < minQ
        GeneratorData inverted = data(DEFAULT_P, 5.0, 400.0, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V, regulationMode, regulating, DEFAULT_MAX_Q, DEFAULT_MIN_Q, mainComponent);
        strictConfig.setNoRequirementIfReactiveBoundInversion(true);
        assertTrue(check(inverted, strictConfig));
        strictConfig.setNoRequirementIfReactiveBoundInversion(false);
        assertFalse(check(inverted, strictConfig));
    }

    @Test
    void checkVoltageRegulationLowVRequiresMaxQ() {
        // qGen at maxQ but V > targetV => not valid (should be at minQ)
        double qAtMaxQ = -DEFAULT_MAX_Q;
        double vAboveTarget = 400.0;
        assertFalse(check(data(DEFAULT_P, qAtMaxQ, vAboveTarget, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
        // qGen at maxQ and V < targetV => valid
        double vBelowTarget = 360.0;
        assertTrue(check(data(DEFAULT_P, qAtMaxQ, vBelowTarget, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
        // V < targetV but qGen not at maxQ => not valid
        double qNotAtLimit = 5.0;
        assertFalse(check(data(DEFAULT_P, qNotAtLimit, vBelowTarget, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
    }

    @Test
    void checkMissingPandQWithTargets() {
        assertFalse(check(data(Double.NaN, Double.NaN, DEFAULT_V, DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
        // targetP = 0 and targetQ = 0 when p and q are NaN => valid
        assertTrue(check(data(Double.NaN, Double.NaN, DEFAULT_V, 0.0, 0.0, DEFAULT_TARGET_V,
                regulationMode, regulating, DEFAULT_MIN_Q, DEFAULT_MAX_Q, mainComponent), strictConfig));
    }

    @Test
    void checkNetworkGeneratorsWithPathAndWriter() throws IOException {
        Generator generator1 = mockNetworkGenerator("gen1", DEFAULT_P, DEFAULT_Q, DEFAULT_V,
                DEFAULT_TARGET_P, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                DEFAULT_MIN_P, DEFAULT_MAX_P, DEFAULT_MIN_Q, DEFAULT_MAX_Q);

        // check generator with writer
        // Given Generator
        // When Then
        assertTrue(GeneratorsValidation.checkGenerator(generator1, strictConfig, NullWriter.INSTANCE));

        // check generator network with path
        // Given Network
        Network network = mock(Network.class);
        when(network.getId()).thenReturn("network");
        when(network.getGeneratorStream()).thenAnswer(dummy -> Stream.of(generator, generator1));
        // When Then
        assertTrue(GeneratorsValidation.checkGenerators(network, strictConfig, data));
        assertTrue(ValidationType.GENERATORS.check(network, strictConfig, tmpDir));

        // Given check generator network with writer
        // When Then
        ValidationWriter validationWriter = ValidationUtils.createValidationWriter(network.getId(), strictConfig, NullWriter.INSTANCE, ValidationType.GENERATORS);
        assertTrue(ValidationType.GENERATORS.check(network, strictConfig, validationWriter));
    }

    @Test
    void checkNetworkGeneratorsWithGenerationAdjustment() {
        Generator generator2 = mockNetworkGenerator("gen2", -155.236, DEFAULT_Q, DEFAULT_V,
                155.107, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                -227.5, 227.5, DEFAULT_MIN_Q, DEFAULT_MAX_Q);

        // Given generator2 is invalid alone: P (155.236) does not match targetP (155.107)
        assertFalse(GeneratorsValidation.checkGenerator(generator2, looseConfig, NullWriter.INSTANCE));

        // Given Network with generators
        Network network = mock(Network.class);
        when(network.getId()).thenReturn("network");
        when(network.getGeneratorStream()).thenAnswer(dummy -> Stream.of(generator, generator2));
        // When Then
        assertTrue(GeneratorsValidation.checkGenerators(network, looseConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: A validation error should be detected if there is both a voltage and a target but no p or q")
    @Test
    void checkGeneratorShouldFailWhenPAndQMissingButTargetsExist() {
        // Given
        when(genTerminal.getP()).thenReturn(Double.NaN);
        when(genTerminal.getQ()).thenReturn(Double.NaN);
        when(generator.getTargetP()).thenReturn(10.0);
        when(generator.getRegulatingTargetQ()).thenReturn(10.0);
        // When
        boolean result = GeneratorsValidation.checkGenerator(generator, strictConfig, NullWriter.INSTANCE);
        // Then
        assertFalse(result);
    }

    @DisplayName("Rule: If reactive limits are inverted (`maxQ < minQ`) and noRequirementIfReactiveBoundInversion = true, generator validation pass")
    @ParameterizedTest(name = "noRequirementIfReactiveBoundInversion flag={0} => valid={1}")
    @CsvSource({"true, true", "false, false"})
    void checkGeneratorShouldSucceedRuleWhenReactiveBoundsInvertedAndFlagEnabled(boolean noRequirementIfReactiveBoundInversion, boolean expectedValid) {
        // Given
        strictConfig.setNoRequirementIfReactiveBoundInversion(noRequirementIfReactiveBoundInversion);
        // maxQ < minQ
        ReactiveLimits invertedLimits = mock(ReactiveLimits.class);
        when(invertedLimits.getMinQ(anyDouble())).thenReturn(0.0);
        when(invertedLimits.getMaxQ(anyDouble())).thenReturn(-10.0);
        when(generator.getReactiveLimits()).thenReturn(invertedLimits);
        when(genTerminal.getQ()).thenReturn(5.0); // bypassed by rule 1
        // When
        boolean result = GeneratorsValidation.checkGenerator(generator, strictConfig, NullWriter.INSTANCE);
        // Then
        assertEquals(expectedValid, result);
    }

    @DisplayName("Rule: Active setpoint outside bounds, if `targetP` is outside `[minP, maxP]` and noRequirementIfSetpointOutsidePowerBounds = true, generator validation pass")
    @ParameterizedTest(name = "noRequirementIfReactiveBoundInversion flag={0} => valid={1}")
    @CsvSource({"true, true", "false, false"})
    void checkGeneratorsShouldFailWhenTargetPOutsideBoundsAndFlagEnabled(boolean noRequirementIfSetpointOutsidePowerBounds, boolean expectedValid) {
        // Given
        strictConfig.setNoRequirementIfSetpointOutsidePowerBounds(noRequirementIfSetpointOutsidePowerBounds);
        when(generator.getMinP()).thenReturn(20.0);
        when(generator.getMaxP()).thenReturn(30.0);
        when(generator.getTargetP()).thenReturn(40.0); // outside [minP=20.0, maxP=30.0]
        // When
        boolean result = GeneratorsValidation.checkGenerator(generator, strictConfig, NullWriter.INSTANCE);
        // Then
        assertEquals(expectedValid, result);
    }

    @DisplayName("Rule: Active power p matches expected setpoint = TargetP")
    @Test
    void checkGeneratorShouldFailWhenActivePowerNotMatchExpectedP() {
        // Given
        when(generator.getTargetP()).thenReturn(20.0);
        when(genTerminal.getP()).thenReturn(-22.0);
        // When
        boolean result = GeneratorsValidation.checkGenerator(generator, strictConfig, NullWriter.INSTANCE);
        // Then
        assertFalse(result);
    }

    @DisplayName("Rule: Active power p matches expected setpoint computed with the balance type guesser of the generator data")
    @Test
    void checkGeneratorShouldUseGuesserOfGeneratorData() {
        // Given: a network balanced proportionally to generation P (same data as BalanceTypeGuesserTest)
        Network network = mock(Network.class);
        Generator gen1 = mockGenerator("gen1", -126.083, 126.0, 0.0, 500.0);
        Generator gen2 = mockGenerator("gen2", -129.085, 129.0, 0.0, 500.0);
        Generator gen3 = mockGenerator("gen3", -155.236, 195.107, -227.5, 227.5);
        when(network.getGeneratorStream()).thenAnswer(dummy -> Stream.of(gen1, gen2, gen3));
        BalanceTypeGuesser guesser = new BalanceTypeGuesser(network, 0.1);
        assertEquals(BalanceType.PROPORTIONAL_TO_GENERATION_P, guesser.getBalanceType());

        double genTargetP = 100.0;
        double genMinP = 0.0;
        double genMaxP = 200.0;

        double balancedP = generatorData(Double.NaN, genTargetP, genMinP, genMaxP, guesser).expectedP();
        assertNotEquals(genTargetP, balancedP, 1.0);

        // When / Then: p matches the balanced setpoint with the network guesser, not targetP without balancing
        assertTrue(GeneratorsValidation.checkGenerator(
                generatorData(-balancedP, genTargetP, genMinP, genMaxP, guesser), strictConfig, NullWriter.INSTANCE));
        assertFalse(GeneratorsValidation.checkGenerator(
                generatorData(-balancedP, genTargetP, genMinP, genMaxP, BalanceTypeGuesser.NO_BALANCING_GUESSER), strictConfig, NullWriter.INSTANCE));
    }

    private GeneratorData generatorData(double p, double targetP, double minP, double maxP, BalanceTypeGuesser guesser) {
        return new GeneratorData("test", p, DEFAULT_Q, DEFAULT_V, targetP, DEFAULT_TARGET_Q, DEFAULT_TARGET_V,
                regulationMode, regulating, minP, maxP, DEFAULT_MIN_Q, DEFAULT_MAX_Q, connected, mainComponent, guesser);
    }

    @DisplayName("Rule: If voltage regulator is disabled, reactive power Q matches targetQ")
    @Test
    void checkGeneratorsShouldFailWhenVoltageRegulatorDisabledAndQNotMatchTargetQ() {
        // Given
        when(generator.getVoltageRegulation().getMode()).thenReturn(RegulationMode.VOLTAGE);
        when(generator.getVoltageRegulation().isRegulating()).thenReturn(false);
        // keep p consistent
        when(generator.getTargetP()).thenReturn(20.0);
        when(genTerminal.getP()).thenReturn(-20.0);

        when(generator.getRegulatingTargetQ()).thenReturn(10.0);
        //qGen = -q = -5 is within [-10, 0]
        when(genTerminal.getQ()).thenReturn(5.0); // expected q does not match -targetQ = -10
        // When
        boolean result = GeneratorsValidation.checkGenerator(generator, strictConfig, NullWriter.INSTANCE);
        // Then
        assertFalse(result);
    }

    @DisplayName("Rule: If voltage regulator is enabled, reactive power q follow V/targetV logic")
    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void checkGeneratorsShouldSucceedRuleWhenVoltageRegulationEnabled(String caseName, double v, double q, boolean expectedValid) {
        // Given
        strictConfig.setNoRequirementIfReactiveBoundInversion(false);
        strictConfig.setNoRequirementIfSetpointOutsidePowerBounds(false);
        Bus genBus = generator.getTerminal().getBusView().getBus();
        when(genBus.getV()).thenReturn(v);

        VoltageRegulation voltageRegulation1 = mock(VoltageRegulation.class);
        when(voltageRegulation1.isRegulating()).thenReturn(true);
        when(voltageRegulation1.getTerminal()).thenReturn(genTerminal);
        when(voltageRegulation1.getTargetValue()).thenReturn(v);
        when(voltageRegulation1.getMode()).thenReturn(RegulationMode.VOLTAGE);
        when(generator.getVoltageRegulation()).thenReturn(voltageRegulation1);
        when(generator.getRegulatingTargetQ()).thenReturn(DEFAULT_TARGET_Q);
        when(generator.getRegulatingTargetV()).thenReturn(DEFAULT_TARGET_V);
        when(generator.isRegulating()).thenReturn(true);

        // keep p consistent
        when(generator.getTargetP()).thenReturn(20.0);
        when(genTerminal.getP()).thenReturn(-20.0);

        // minQ and maxQ [-10, 0]
        ReactiveLimits reactiveLimits = mock(ReactiveLimits.class);
        when(reactiveLimits.getMinQ(anyDouble())).thenReturn(-10.0);
        when(reactiveLimits.getMaxQ(anyDouble())).thenReturn(0.0);
        when(generator.getReactiveLimits()).thenReturn(reactiveLimits);
        // q
        when(genTerminal.getQ()).thenReturn(q);
        // When
        boolean result = GeneratorsValidation.checkGenerator(generator, strictConfig, NullWriter.INSTANCE);
        // Then
        assertEquals(expectedValid, result, caseName);
    }

    private static Stream<Arguments> cases() {
        return Stream.of(
                // TargetV 380
                // V > targetV + threshold -> qGen ~= minQ (-10) -> q ~= +10
                Arguments.of("V > TargetV -> qGen ~ minQ -> valid", 400.0, 10.0, true),
                Arguments.of("V > TargetV -> qGen not ~ minQ -> invalid", 400.0, 5.0, false),

                // TargetV 380
                // V < targetV - threshold -> qGen ~= maxQ (0) -> q ~= 0
                Arguments.of("V < TargetV -> qGen ~ maxQ -> valid", 360.0, 0.0, true),
                Arguments.of("V < TargetV -> qGen not ~ maxQ -> invalid", 360.0, 5.0, false),

                // TargetV 380
                // |V-targetV| <= threshold -> qGen in [minQ, maxQ] = [-10, 0]
                Arguments.of("V ~ TargetV -> qGen within bounds -> valid", 380.0, 5.0, true),
                Arguments.of("V ~ TargetV -> qGen out of bounds -> invalid", 380.0, 11.0, false)
        );
    }

    private Generator mockNetworkGenerator(String id, double p, double q, double v,
                                           double targetP, double targetQ, double targetV,
                                           double minP, double maxP, double minQ, double maxQ) {
        Bus bus = mock(Bus.class);
        when(bus.getV()).thenReturn(v);
        when(bus.isInMainConnectedComponent()).thenReturn(mainComponent);

        BusView busView = mock(BusView.class);
        when(busView.getBus()).thenReturn(bus);
        when(busView.getConnectableBus()).thenReturn(bus);

        Terminal terminal = mock(Terminal.class);
        when(terminal.getP()).thenReturn(p);
        when(terminal.getQ()).thenReturn(q);
        when(terminal.getBusView()).thenReturn(busView);

        ReactiveLimits limits = mock(ReactiveLimits.class);
        when(limits.getMinQ(anyDouble())).thenReturn(minQ);
        when(limits.getMaxQ(anyDouble())).thenReturn(maxQ);

        // VoltageRegulation
        VoltageRegulation voltageRegulation = mock(VoltageRegulation.class);
        when(voltageRegulation.isRegulating()).thenReturn(true);
        when(voltageRegulation.getTerminal()).thenReturn(terminal);
        when(voltageRegulation.getTargetValue()).thenReturn(targetQ);
        when(voltageRegulation.getMode()).thenReturn(RegulationMode.VOLTAGE);

        Generator gen = mock(Generator.class);
        when(gen.getId()).thenReturn(id);
        when(gen.getTerminal()).thenReturn(terminal);
        when(gen.getVoltageRegulation()).thenReturn(voltageRegulation);
        when(gen.getTargetP()).thenReturn(targetP);
        when(gen.getLocalTargetQ()).thenReturn(Double.NaN);
        when(gen.getLocalTargetV()).thenReturn(targetV);
        when(gen.getRegulatingTargetQ()).thenReturn(targetQ);
        when(gen.getRegulatingTargetV()).thenReturn(targetV);
        when(gen.getMaxP()).thenReturn(maxP);
        when(gen.getMinP()).thenReturn(minP);
        when(gen.getReactiveLimits()).thenReturn(limits);
        return gen;
    }

    private static Generator mockGenerator(String id, double p, double targetP, double minP, double maxP) {
        Terminal terminal = mock(Terminal.class);
        when(terminal.getP()).thenReturn(p);
        Generator gen = mock(Generator.class);
        when(gen.getId()).thenReturn(id);
        when(gen.getTerminal()).thenReturn(terminal);
        when(gen.getTargetP()).thenReturn(targetP);
        when(gen.getMinP()).thenReturn(minP);
        when(gen.getMaxP()).thenReturn(maxP);
        return gen;
    }

}
