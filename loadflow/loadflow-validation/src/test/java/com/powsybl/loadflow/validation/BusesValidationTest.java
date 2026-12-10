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
import com.powsybl.iidm.network.ThreeWindingsTransformer.Leg;
import com.powsybl.loadflow.validation.data.BusData;
import com.powsybl.loadflow.validation.io.ValidationWriter;
import org.apache.commons.io.output.NullWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.eu>}
 * @author Samir Romdhani {@literal <samir.romdhani at rte-france.com>}
 */
class BusesValidationTest extends AbstractValidationTest {

    // Incoming P / load P = 47.2786: unbalanced by ~0.05, valid with loose config (0.1) but not with strict (0.01) threshold
    // Incoming Q / load Q = 163.38244: balanced
    private static final double LOAD_P = 47.2786;
    private static final double LOAD_Q = 163.38244;
    private static final double GEN_P = -2020;
    private static final double GEN_Q = 91.54;
    private static final double BAT_P = -10;
    private static final double BAT_Q = 11;
    private static final double SHUNT_P = 0.0;
    private static final double SHUNT_Q = 175.8437;
    private static final double SVC_P = 0.0;
    private static final double SVC_Q = 0.0;
    private static final double VSC_CS_P = 0.0;
    private static final double VSC_CS_Q = 0.0;
    private static final double LINE_P = 1982.7713;
    private static final double LINE_Q = -441.7662;
    private static final double BOUNDARY_LINE_P = -15.0;
    private static final double BOUNDARY_LINE_Q = -10.0;
    private static final double T2WT_P = 5.25;
    private static final double T2WT_Q = 4.75;
    private static final double T3WT_P = 9.75;
    private static final double T3WT_Q = 5.25;
    private static final boolean DEFAULT_MAIN_COMPONENT = true;

    private Bus bus;
    private BoundaryLine boundaryLine;

    private static BusData defaultBusData() {
        return busData(LOAD_P, LOAD_Q, T2WT_Q, DEFAULT_MAIN_COMPONENT);
    }

    private static BusData busData(double loadP, double loadQ, double t2wtQ, boolean mainComponent) {
        return new BusData("test", loadP, loadQ, GEN_P, GEN_Q, BAT_P, BAT_Q, SHUNT_P, SHUNT_Q, SVC_P, SVC_Q, VSC_CS_P, VSC_CS_Q,
                LINE_P, LINE_Q, BOUNDARY_LINE_P, BOUNDARY_LINE_Q, T2WT_P, t2wtQ, T3WT_P, T3WT_Q, mainComponent);
    }

    @Override
    @BeforeEach
    void setUp() throws IOException {
        super.setUp();
        setUpBusesMocks();
    }

    private void setUpBusesMocks() {
        Terminal loadTerminal = mock(Terminal.class);
        when(loadTerminal.getP()).thenReturn(LOAD_P);
        when(loadTerminal.getQ()).thenReturn(LOAD_Q);
        Load load = mock(Load.class);
        when(load.getTerminal()).thenReturn(loadTerminal);

        Terminal genTerminal = mock(Terminal.class);
        when(genTerminal.getP()).thenReturn(GEN_P);
        when(genTerminal.getQ()).thenReturn(GEN_Q);
        Generator gen = mock(Generator.class);
        when(gen.getTerminal()).thenReturn(genTerminal);

        Terminal batTerminal = mock(Terminal.class);
        when(batTerminal.getP()).thenReturn(BAT_P);
        when(batTerminal.getQ()).thenReturn(BAT_Q);
        Battery bat = mock(Battery.class);
        when(bat.getTerminal()).thenReturn(batTerminal);

        Terminal shuntTerminal = mock(Terminal.class);
        when(shuntTerminal.getP()).thenReturn(SHUNT_P);
        when(shuntTerminal.getQ()).thenReturn(SHUNT_Q);
        ShuntCompensator shunt = mock(ShuntCompensator.class);
        when(shunt.getTerminal()).thenReturn(shuntTerminal);

        Bus lineBus = mock(Bus.class);
        when(lineBus.getId()).thenReturn("bus");
        BusView lineBusView = mock(BusView.class);
        when(lineBusView.getBus()).thenReturn(lineBus);
        Terminal lineTerminal = mock(Terminal.class);
        when(lineTerminal.getP()).thenReturn(LINE_P);
        when(lineTerminal.getQ()).thenReturn(LINE_Q);
        when(lineTerminal.isConnected()).thenReturn(true);
        when(lineTerminal.getBusView()).thenReturn(lineBusView);
        Line line = mock(Line.class);
        when(line.getTerminal1()).thenReturn(lineTerminal);

        Bus boundaryLineBus = mock(Bus.class);
        when(boundaryLineBus.getId()).thenReturn("bus");
        BusView boundaryLineBusView = mock(BusView.class);
        when(boundaryLineBusView.getBus()).thenReturn(boundaryLineBus);
        Terminal boundaryLineTerminal = mock(Terminal.class);
        when(boundaryLineTerminal.getP()).thenReturn(BOUNDARY_LINE_P);
        when(boundaryLineTerminal.getQ()).thenReturn(BOUNDARY_LINE_Q);
        when(boundaryLineTerminal.isConnected()).thenReturn(true);
        when(boundaryLineTerminal.getBusView()).thenReturn(boundaryLineBusView);
        boundaryLine = mock(BoundaryLine.class);
        when(boundaryLine.getTerminal()).thenReturn(boundaryLineTerminal);
        when(boundaryLine.isPaired()).thenReturn(false);

        Bus t2wBus = mock(Bus.class);
        when(t2wBus.getId()).thenReturn("bus");
        BusView t2wBusView = mock(BusView.class);
        when(t2wBusView.getBus()).thenReturn(t2wBus);
        Terminal t2wTerminal = mock(Terminal.class);
        when(t2wTerminal.getP()).thenReturn(T2WT_P);
        when(t2wTerminal.getQ()).thenReturn(T2WT_Q);
        when(t2wTerminal.isConnected()).thenReturn(true);
        when(t2wTerminal.getBusView()).thenReturn(t2wBusView);
        TwoWindingsTransformer t2w = mock(TwoWindingsTransformer.class);
        when(t2w.getTerminal1()).thenReturn(t2wTerminal);

        Bus t3wBus = mock(Bus.class);
        when(t3wBus.getId()).thenReturn("bus");
        BusView t3wBusView = mock(BusView.class);
        when(t3wBusView.getBus()).thenReturn(t3wBus);
        Terminal t3wTerminal = mock(Terminal.class);
        when(t3wTerminal.getP()).thenReturn(T3WT_P);
        when(t3wTerminal.getQ()).thenReturn(T3WT_Q);
        when(t3wTerminal.isConnected()).thenReturn(true);
        when(t3wTerminal.getBusView()).thenReturn(t3wBusView);
        ThreeWindingsTransformer t3w = mock(ThreeWindingsTransformer.class);
        Leg t3wLeg = mock(Leg.class);
        when(t3w.getLeg1()).thenReturn(t3wLeg);
        when(t3wLeg.getTerminal()).thenReturn(t3wTerminal);

        bus = mock(Bus.class);
        when(bus.getId()).thenReturn("bus");
        when(bus.getLoadStream()).thenAnswer(dummyLoads -> Stream.of(load));
        when(bus.getGeneratorStream()).thenAnswer(dummyGens -> Stream.of(gen));
        when(bus.getBatteryStream()).thenAnswer(dummyBats -> Stream.of(bat));
        when(bus.getShuntCompensatorStream()).thenAnswer(dummyShunts -> Stream.of(shunt));
        when(bus.getStaticVarCompensatorStream()).thenAnswer(dummyShunts -> Stream.empty());
        when(bus.getVscConverterStationStream()).thenAnswer(dummyShunts -> Stream.empty());
        when(bus.getLineStream()).thenAnswer(dummyLines -> Stream.of(line));
        when(bus.getBoundaryLineStream(BoundaryLineFilter.ALL)).thenAnswer(dummyBoundaryLines -> Stream.of(boundaryLine));
        when(bus.getTwoWindingsTransformerStream()).thenAnswer(dummyTwoWindingsTransformers -> Stream.of(t2w));
        when(bus.getThreeWindingsTransformerStream()).thenAnswer(dummyThreeWindingsTransformers -> Stream.of(t3w));
        when(bus.isInMainConnectedComponent()).thenReturn(DEFAULT_MAIN_COMPONENT);
    }

    @Test
    void checkBusValues() {
        assertTrue(BusesValidation.checkBus(defaultBusData(), looseConfig, NullWriter.INSTANCE));
        assertFalse(BusesValidation.checkBus(defaultBusData(), strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkBus() {
        assertTrue(BusesValidation.checkBus(bus, looseConfig, NullWriter.INSTANCE));
        assertFalse(BusesValidation.checkBus(bus, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkBusesValuesWhenQUnbalanced() {
        assertTrue(BusesValidation.checkBus(busData(LOAD_P, LOAD_Q, T2WT_Q, true), looseConfig, NullWriter.INSTANCE));
        // Q unbalanced
        assertFalse(BusesValidation.checkBus(busData(LOAD_P, 174.4932, T2WT_Q, true), looseConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkBusesValuesWithNaN() {
        BusData nanLoadP = busData(Double.NaN, LOAD_Q, T2WT_Q, true);
        BusData nanT2wtQ = busData(LOAD_P, LOAD_Q, Double.NaN, true);
        assertFalse(BusesValidation.checkBus(nanLoadP, looseConfig, NullWriter.INSTANCE));
        assertFalse(BusesValidation.checkBus(nanT2wtQ, looseConfig, NullWriter.INSTANCE));
        looseConfig.setOkMissingValues(true);
        assertTrue(BusesValidation.checkBus(nanLoadP, looseConfig, NullWriter.INSTANCE));
        assertTrue(BusesValidation.checkBus(nanT2wtQ, looseConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkBusesValuesOutsideMainComponentAreSkipped() {
        assertFalse(BusesValidation.checkBus(busData(LOAD_P, LOAD_Q, T2WT_Q, true), strictConfig, NullWriter.INSTANCE));
        // valid if not main component
        assertTrue(BusesValidation.checkBus(busData(LOAD_P, LOAD_Q, T2WT_Q, false), strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkBusShouldIgnoreBatteryWithoutFlow() {
        // battery flows not computed: they are counted as 0, like generators
        Terminal batTerminal = bus.getBatteryStream().findFirst().orElseThrow().getTerminal();
        when(batTerminal.getP()).thenReturn(Double.NaN);
        when(batTerminal.getQ()).thenReturn(Double.NaN);
        // keep the bus balanced by moving the battery flows to the generator
        Terminal genTerminal = bus.getGeneratorStream().findFirst().orElseThrow().getTerminal();
        when(genTerminal.getP()).thenReturn(GEN_P + BAT_P);
        when(genTerminal.getQ()).thenReturn(GEN_Q + BAT_Q);
        assertTrue(BusesValidation.checkBus(bus, looseConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkNetworkBus() throws IOException {
        Network.BusView networkBusView = mock(Network.BusView.class);
        when(networkBusView.getBusStream()).thenAnswer(dummy -> Stream.of(bus));
        Network network = mock(Network.class);
        when(network.getId()).thenReturn("network");
        when(network.getBusView()).thenReturn(networkBusView);

        // check network with path
        // Given Network
        // When Then
        assertTrue(BusesValidation.checkBuses(network, looseConfig, data));
        assertFalse(BusesValidation.checkBuses(network, strictConfig, data));

        assertTrue(ValidationType.BUSES.check(network, looseConfig, tmpDir));
        assertFalse(ValidationType.BUSES.check(network, strictConfig, tmpDir));

        // check network with writer
        // Given Network
        // When Then
        ValidationWriter validationWriter = ValidationUtils.createValidationWriter(network.getId(), looseConfig, NullWriter.INSTANCE, ValidationType.BUSES);
        assertTrue(ValidationType.BUSES.check(network, looseConfig, validationWriter));
    }

    // Rule: |incomingP + loadP| <= threshold and |incomingQ + loadQ| <= threshold
    @DisplayName("P and Q balanced")
    @Test
    void checkBusShouldSucceedWhenPAndQBalanced() {
        // Given threshold (0.01)
        Bus busForBalance = mockBusForBalance(100.0, 50.0, -100.0, -50.0);
        // When
        boolean result = BusesValidation.checkBus(busForBalance, strictConfig, NullWriter.INSTANCE);
        // Then
        assertTrue(result);
    }

    @DisplayName("Q unbalanced")
    @Test
    void checkBusShouldFailWhenQUnbalanced() {
        // Given threshold (0.01)
        Bus busForBalance = mockBusForBalance(100.0, 50.0, -100.0, -49.8);
        // When
        boolean result = BusesValidation.checkBus(busForBalance, strictConfig, NullWriter.INSTANCE);
        // Then
        assertFalse(result);
    }

    @DisplayName("P unbalanced")
    @Test
    void checkBusShouldFailWhenPUnbalanced() {
        // Given threshold (0.01)
        Bus busForBalance = mockBusForBalance(100.0, 50.0, -99.98, -50.0);
        // When
        boolean result = BusesValidation.checkBus(busForBalance, strictConfig, NullWriter.INSTANCE);
        // Then
        assertFalse(result);
    }

    private Bus mockBusForBalance(double loadP, double loadQ, double genP, double genQ) {
        Terminal loadTerminal = mock(Terminal.class);
        when(loadTerminal.getP()).thenReturn(loadP);
        when(loadTerminal.getQ()).thenReturn(loadQ);
        Load load = mock(Load.class);
        when(load.getTerminal()).thenReturn(loadTerminal);
        Terminal genTerminal = mock(Terminal.class);
        when(genTerminal.getP()).thenReturn(genP);
        when(genTerminal.getQ()).thenReturn(genQ);
        Generator generator = mock(Generator.class);
        when(generator.getTerminal()).thenReturn(genTerminal);

        Bus busForBalance = mock(Bus.class);
        when(busForBalance.getId()).thenReturn("bus-test");
        when(busForBalance.isInMainConnectedComponent()).thenReturn(true);
        when(busForBalance.getLoadStream()).thenAnswer(i -> Stream.of(load));
        when(busForBalance.getGeneratorStream()).thenAnswer(i -> Stream.of(generator));
        // other contributors = 0
        when(busForBalance.getBatteryStream()).thenAnswer(i -> Stream.empty());
        when(busForBalance.getShuntCompensatorStream()).thenAnswer(i -> Stream.empty());
        when(busForBalance.getStaticVarCompensatorStream()).thenAnswer(i -> Stream.empty());
        when(busForBalance.getVscConverterStationStream()).thenAnswer(i -> Stream.empty());
        when(busForBalance.getLineStream()).thenAnswer(i -> Stream.empty());
        when(busForBalance.getBoundaryLineStream(any())).thenAnswer(i -> Stream.empty());
        when(busForBalance.getTwoWindingsTransformerStream()).thenAnswer(i -> Stream.empty());
        when(busForBalance.getThreeWindingsTransformerStream()).thenAnswer(i -> Stream.empty());
        return busForBalance;
    }

}
