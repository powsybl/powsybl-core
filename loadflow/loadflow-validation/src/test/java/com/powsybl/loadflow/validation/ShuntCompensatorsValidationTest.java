/**
 * Copyright (c) 2017-2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation;

import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.Terminal.BusView;
import com.powsybl.loadflow.validation.data.ShuntData;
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
import java.util.OptionalInt;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.eu>}
 * @author Samir Romdhani {@literal <samir.romdhani at rte-france.com>}
 */
class ShuntCompensatorsValidationTest extends AbstractValidationTest {

    private static final double P = Double.NaN;
    private static final double Q = 170.50537;
    private static final int CURRENT_SECTION_COUNT = 1;
    private static final int MAXIMUM_SECTION_COUNT = 1;
    private static final double B_PER_SECTION = -0.0010387811;
    private static final double V = 405.14175;
    private static final double Q_MAX = -150;
    private static final double NOMINAL_V = 380;
    private static final boolean CONNECTED = true;
    private static final boolean MAIN_COMPONENT = true;
    private static final double EXPECTED_Q = -B_PER_SECTION * CURRENT_SECTION_COUNT * V * V;

    private ShuntCompensator shunt;
    private Terminal shuntTerminal;
    private BusView shuntBusView;

    private static ShuntData defaultShuntData() {
        return shuntData(P, Q, B_PER_SECTION, V, MAIN_COMPONENT);
    }

    private static ShuntData shuntData(double p, double q, double bPerSection, double v, boolean mainComponent) {
        return new ShuntData("test", p, q, CURRENT_SECTION_COUNT, MAXIMUM_SECTION_COUNT, bPerSection, Q_MAX, v,
                CONNECTED, NOMINAL_V, mainComponent);
    }

    @Override
    @BeforeEach
    void setUp() throws IOException {
        super.setUp();
        setUpShuntMocks();
    }

    private void setUpShuntMocks() {
        Bus shuntBus = mock(Bus.class);
        when(shuntBus.getV()).thenReturn(V);
        when(shuntBus.isInMainConnectedComponent()).thenReturn(MAIN_COMPONENT);

        shuntBusView = mock(BusView.class);
        when(shuntBusView.getBus()).thenReturn(shuntBus);
        when(shuntBusView.getConnectableBus()).thenReturn(shuntBus);

        VoltageLevel shuntVoltageLevel = mock(VoltageLevel.class);
        when(shuntVoltageLevel.getNominalV()).thenReturn(NOMINAL_V);

        shuntTerminal = mock(Terminal.class);
        when(shuntTerminal.getP()).thenReturn(P);
        when(shuntTerminal.getQ()).thenReturn(Q);
        when(shuntTerminal.getBusView()).thenReturn(shuntBusView);
        when(shuntTerminal.getVoltageLevel()).thenReturn(shuntVoltageLevel);

        ShuntCompensatorLinearModel shuntModel = mock(ShuntCompensatorLinearModel.class);
        when(shuntModel.getBPerSection()).thenReturn(B_PER_SECTION);

        shunt = mock(ShuntCompensator.class);
        when(shunt.getId()).thenReturn("shunt");
        when(shunt.getTerminal()).thenReturn(shuntTerminal);
        when(shunt.getSectionCount()).thenReturn(CURRENT_SECTION_COUNT);
        when(shunt.getMaximumSectionCount()).thenReturn(MAXIMUM_SECTION_COUNT);
        when(shunt.getModelType()).thenReturn(ShuntCompensatorModelType.LINEAR);
        when(shunt.getModel(ShuntCompensatorLinearModel.class)).thenReturn(shuntModel);
    }

    @Test
    void checkShuntValues() {
        assertTrue(ShuntCompensatorsValidation.checkShunt(defaultShuntData(), strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkShuntValuesWhenPNotZero() {
        // |p| < epsilon
        assertFalse(ShuntCompensatorsValidation.checkShunt(shuntData(1, Q, B_PER_SECTION, V, MAIN_COMPONENT), strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkShuntValuesWhenQNotMatchExpectedQ() {
        // expectedQ = -bPerSection * currentSectionCount * v^2
        ShuntData shuntDataSlightlyInvalid = shuntData(P, EXPECTED_Q + 0.05, B_PER_SECTION, V, MAIN_COMPONENT);
        assertFalse(ShuntCompensatorsValidation.checkShunt(shuntDataSlightlyInvalid, strictConfig, NullWriter.INSTANCE));
        assertTrue(ShuntCompensatorsValidation.checkShunt(shuntDataSlightlyInvalid, looseConfig, NullWriter.INSTANCE));
        ShuntData shuntDataInvalid = shuntData(P, EXPECTED_Q + 1, B_PER_SECTION, V, MAIN_COMPONENT);
        assertFalse(ShuntCompensatorsValidation.checkShunt(shuntDataInvalid, looseConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkShuntValuesOutsideMainComponentAreSkipped() {
        assertFalse(ShuntCompensatorsValidation.checkShunt(shuntData(P, EXPECTED_Q + 1, B_PER_SECTION, V, true), looseConfig, NullWriter.INSTANCE));
        assertTrue(ShuntCompensatorsValidation.checkShunt(shuntData(P, EXPECTED_Q + 1, B_PER_SECTION, V, false), looseConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkShuntValuesWithNaN() {
        ShuntData nanBPerSection = shuntData(P, Q, Double.NaN, V, MAIN_COMPONENT);
        ShuntData nanV = shuntData(P, Q, B_PER_SECTION, Double.NaN, MAIN_COMPONENT);
        assertFalse(ShuntCompensatorsValidation.checkShunt(nanBPerSection, strictConfig, NullWriter.INSTANCE));
        assertFalse(ShuntCompensatorsValidation.checkShunt(nanV, strictConfig, NullWriter.INSTANCE));
        strictConfig.setOkMissingValues(true);
        assertTrue(ShuntCompensatorsValidation.checkShunt(nanBPerSection, strictConfig, NullWriter.INSTANCE));
        assertTrue(ShuntCompensatorsValidation.checkShunt(nanV, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkShunts() {
        // expectedQ = -bPerSection * currentSectionCount * v^2
        assertTrue(ShuntCompensatorsValidation.checkShunt(shunt, strictConfig, NullWriter.INSTANCE));
        Mockito.when(shuntTerminal.getQ()).thenReturn(EXPECTED_Q + 0.05);
        assertFalse(ShuntCompensatorsValidation.checkShunt(shunt, strictConfig, NullWriter.INSTANCE));

        // if the shunt is disconnected then either “q” is not defined or “q” is 0
        Mockito.when(shuntBusView.getBus()).thenReturn(null);
        assertFalse(ShuntCompensatorsValidation.checkShunt(shunt, strictConfig, NullWriter.INSTANCE));
        Mockito.when(shuntTerminal.getQ()).thenReturn(Double.NaN);
        assertTrue(ShuntCompensatorsValidation.checkShunt(shunt, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkNetworkShunts() throws IOException {
        Network network = mock(Network.class);
        Mockito.when(network.getId()).thenReturn("network");
        Mockito.when(network.getShuntCompensatorStream()).thenAnswer(dummy -> Stream.of(shunt));

        assertTrue(ShuntCompensatorsValidation.checkShunts(network, strictConfig, data));

        assertTrue(ValidationType.SHUNTS.check(network, strictConfig, tmpDir));

        ValidationWriter validationWriter = ValidationUtils.createValidationWriter(network.getId(), strictConfig, NullWriter.INSTANCE, ValidationType.SHUNTS);
        assertTrue(ValidationType.SHUNTS.check(network, strictConfig, validationWriter));
    }

    @DisplayName("Rule: |p| < e")
    @ParameterizedTest(name = "connected p={0} => valid={1}")
    @MethodSource("connectedShuntPCase")
    void checkShuntShouldSucceedRulePMustBeZero(double p, boolean expectedValid) {
        when(shuntTerminal.getP()).thenReturn(p);
        boolean result = ShuntCompensatorsValidation.checkShunt(shunt, strictConfig, NullWriter.INSTANCE);
        assertEquals(expectedValid, result);
    }

    private static Stream<Arguments> connectedShuntPCase() {
        // threshold = 0.01
        return Stream.of(
                Arguments.of(Double.NaN, true),
                Arguments.of(0.0, true),
                Arguments.of(0.011, false), // |p| > threshold
                Arguments.of(-0.011, false) // |p| > threshold
        );
    }

    @DisplayName("Rule: q must match expectedQ: | q + expectedQ | <= ε")
    @ParameterizedTest(name = "epsilon={0} => valid={1}")
    @CsvSource({"0.000,  true", "0.009,  true", "-0.009, true", "0.010,  true", "0.011,  false", "-0.011, false"})
    void checkShuntsShouldSucceedRuleQMatchExpectedQ(double epsilon, boolean expectedValid) {
        // Given
        // connected and mainComponent = true, threshold = 0.01
        when(shuntTerminal.getP()).thenReturn(Double.NaN); // Rule1 OK
        when(shuntTerminal.getQ()).thenReturn(EXPECTED_Q + epsilon);
        boolean result = ShuntCompensatorsValidation.checkShunt(shunt, strictConfig, NullWriter.INSTANCE);
        assertEquals(expectedValid, result);
    }

    @DisplayName("Rule: if the shunt is disconnected, q should be undefined or 0")
    @ParameterizedTest(name = "disconnected q={0} => valid={1}")
    @MethodSource("disconnectedShuntCase")
    void checkShuntsShouldSucceedRuleWhenDisconnectedShuntQMustBeUndefinedOrZero(double qValue, boolean expectedValid) {
        when(shuntBusView.getBus()).thenReturn(null); // disconnect shunt
        // assert that shunt is disconnected
        assertFalse(shunt.getTerminal().isConnected());
        when(shuntTerminal.getQ()).thenReturn(qValue);
        boolean valid = ShuntCompensatorsValidation.checkShunt(shunt, strictConfig, NullWriter.INSTANCE);
        assertEquals(expectedValid, valid);
    }

    private static Stream<Arguments> disconnectedShuntCase() {
        // threshold = 0.01
        return Stream.of(
                Arguments.of(Double.NaN, true),
                Arguments.of(0.0, true),
                Arguments.of(0.001, true), // |q| <= threshold
                Arguments.of(0.011, false),  // |q| > threshold
                Arguments.of(-0.011, false)  // |q| > threshold
        );
    }

    @Test
    void checkShuntUsesSolvedSectionCountWhenPresent() {
        // Use solvedSectionCount for expectedQ when present
        int inputSectionCount = 0;
        int solvedSectionCount = 1;
        double expectedQFromSolved = -B_PER_SECTION * solvedSectionCount * V * V;

        when(shunt.getSectionCount()).thenReturn(inputSectionCount);
        when(shunt.findSolvedSectionCount()).thenReturn(OptionalInt.of(solvedSectionCount));
        when(shuntTerminal.getQ()).thenReturn(expectedQFromSolved);
        // check shunt is connected
        assertNotNull(shuntTerminal.getBusView().getBus());

        assertTrue(ShuntCompensatorsValidation.checkShunt(shunt, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkShuntFallsBackToSectionCountWhenSolvedMissing() {
        // Falls back to sectionCount when solvedSectionCount is missing
        when(shunt.getSectionCount()).thenReturn(CURRENT_SECTION_COUNT);
        when(shunt.findSolvedSectionCount()).thenReturn(OptionalInt.empty());
        when(shuntTerminal.getQ()).thenReturn(EXPECTED_Q);
        // check shunt is connected
        assertNotNull(shuntTerminal.getBusView().getBus());

        assertTrue(ShuntCompensatorsValidation.checkShunt(shunt, strictConfig, NullWriter.INSTANCE));
    }
}
