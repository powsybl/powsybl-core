/**
 * Copyright (c) 2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.RatioTapChanger;
import com.powsybl.iidm.network.RatioTapChangerStep;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.Terminal.BusView;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.loadflow.validation.data.TransformerData;
import com.powsybl.loadflow.validation.io.ValidationWriter;
import org.apache.commons.io.output.NullWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 *
 * @author Massimo Ferraro {@literal <massimo.ferraro@techrain.eu>}
 */
class TransformersValidationTest extends AbstractValidationTest {

    private static final double RHO = 1.034;
    private static final double RHO_PREVIOUS_STEP = 1.043;
    private static final double RHO_NEXT_STEP = 1.024;
    private static final int TAP_POSITION = 8;
    private static final int LOW_TAP_POSITION = 0;
    private static final int HIGH_TAP_POSITION = 30;
    private static final double TARGET_V = 92.7781;
    private static final TwoSides REGULATED_SIDE = TwoSides.ONE;
    private static final double V = 92.8007;
    private static final double LOW_V = 88.13;
    private static final double HIGH_V = 97.342;
    private static final boolean CONNECTED = true;
    private static final boolean MAIN_COMPONENT = true;

    private TwoWindingsTransformer transformer;
    private Bus bus;

    @Override
    @BeforeEach
    void setUp() throws IOException {
        super.setUp();

        bus = Mockito.mock(Bus.class);
        Mockito.when(bus.getV()).thenReturn(V);
        Mockito.when(bus.isInMainConnectedComponent()).thenReturn(MAIN_COMPONENT);

        BusView busView = Mockito.mock(BusView.class);
        Mockito.when(busView.getBus()).thenReturn(bus);
        Mockito.when(busView.getConnectableBus()).thenReturn(bus);

        Terminal terminal = Mockito.mock(Terminal.class);
        Mockito.when(terminal.getBusView()).thenReturn(busView);

        RatioTapChangerStep currentStep = Mockito.mock(RatioTapChangerStep.class);
        Mockito.when(currentStep.getRho()).thenReturn(RHO);
        RatioTapChangerStep previousStep = Mockito.mock(RatioTapChangerStep.class);
        Mockito.when(previousStep.getRho()).thenReturn(RHO_PREVIOUS_STEP);
        RatioTapChangerStep nextStep = Mockito.mock(RatioTapChangerStep.class);
        Mockito.when(nextStep.getRho()).thenReturn(RHO_NEXT_STEP);

        RatioTapChanger ratioTapChanger = Mockito.mock(RatioTapChanger.class);
        Mockito.when(ratioTapChanger.isRegulating()).thenReturn(true);
        Mockito.when(ratioTapChanger.getRegulatingTerminal()).thenReturn(terminal);
        Mockito.when(ratioTapChanger.getTapPosition()).thenReturn(TAP_POSITION);
        Mockito.when(ratioTapChanger.getLowTapPosition()).thenReturn(LOW_TAP_POSITION);
        Mockito.when(ratioTapChanger.getHighTapPosition()).thenReturn(HIGH_TAP_POSITION);
        Mockito.when(ratioTapChanger.getCurrentStep()).thenReturn(currentStep);
        Mockito.when(ratioTapChanger.getStep(TAP_POSITION - 1)).thenReturn(previousStep);
        Mockito.when(ratioTapChanger.getStep(TAP_POSITION + 1)).thenReturn(nextStep);
        Mockito.when(ratioTapChanger.getRegulatingTargetV()).thenReturn(TARGET_V);

        transformer = Mockito.mock(TwoWindingsTransformer.class);
        Mockito.when(transformer.getId()).thenReturn("transformer");
        Mockito.when(transformer.getTerminal1()).thenReturn(terminal);
        Mockito.when(transformer.getRatioTapChanger()).thenReturn(ratioTapChanger);
        Mockito.when(transformer.hasRatioTapChanger()).thenReturn(true);
    }

    @Test
    void checkTwtsValues() {
        assertTrue(TransformersValidation.checkTransformer(new TransformerData("test", RHO, RHO_PREVIOUS_STEP, RHO_NEXT_STEP, TAP_POSITION, LOW_TAP_POSITION, HIGH_TAP_POSITION,
                                                            TARGET_V, REGULATED_SIDE, V, CONNECTED, MAIN_COMPONENT), strictConfig, NullWriter.INSTANCE));
        // Error >= -Max(UpIncrement, DownIncrement)
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", RHO, RHO_PREVIOUS_STEP, RHO_NEXT_STEP, TAP_POSITION, LOW_TAP_POSITION, HIGH_TAP_POSITION,
                                                             TARGET_V, REGULATED_SIDE, LOW_V, CONNECTED, MAIN_COMPONENT), strictConfig, NullWriter.INSTANCE));
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", RHO, Double.NaN, RHO_NEXT_STEP, LOW_TAP_POSITION, LOW_TAP_POSITION, HIGH_TAP_POSITION,
                                                             TARGET_V, REGULATED_SIDE, LOW_V, CONNECTED, MAIN_COMPONENT), strictConfig, NullWriter.INSTANCE));
        // Error <= -Min(UpIncrement, DownIncrement)
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", RHO, RHO_PREVIOUS_STEP, RHO_NEXT_STEP, TAP_POSITION, LOW_TAP_POSITION, HIGH_TAP_POSITION,
                                                             TARGET_V, REGULATED_SIDE, HIGH_V, CONNECTED, MAIN_COMPONENT), strictConfig, NullWriter.INSTANCE));
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", RHO, RHO_PREVIOUS_STEP, Double.NaN, HIGH_TAP_POSITION, LOW_TAP_POSITION, HIGH_TAP_POSITION,
                                                             TARGET_V, REGULATED_SIDE, HIGH_V, CONNECTED, MAIN_COMPONENT), strictConfig, NullWriter.INSTANCE));
        // check NaN vales
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", RHO, RHO_PREVIOUS_STEP, RHO_NEXT_STEP, TAP_POSITION, LOW_TAP_POSITION, HIGH_TAP_POSITION,
                                                             Double.NaN, REGULATED_SIDE, V, CONNECTED, MAIN_COMPONENT), strictConfig, NullWriter.INSTANCE));
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", RHO, RHO_PREVIOUS_STEP, RHO_NEXT_STEP, TAP_POSITION, LOW_TAP_POSITION, HIGH_TAP_POSITION,
                                                             TARGET_V, REGULATED_SIDE, Double.NaN, CONNECTED, MAIN_COMPONENT), strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule 2 (voltage is higher than target): if voltageDeviation (error) > 0 -> fail when required decrease > available decrease + threshold")
    @Test
    void checkTransformerShouldSucceedWhenVoltageTooHigh() {
        assertTrue(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
        Mockito.when(bus.getV()).thenReturn(HIGH_V);
        assertFalse(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkNetworkTwts() throws IOException {
        Network network = Mockito.mock(Network.class);
        Mockito.when(network.getId()).thenReturn("network");
        Mockito.when(network.getTwoWindingsTransformerStream()).thenAnswer(dummy -> Stream.of(transformer));
        assertTrue(TransformersValidation.checkTransformers(network, strictConfig, data));

        assertTrue(ValidationType.TWTS.check(network, strictConfig, tmpDir));

        ValidationWriter validationWriter = ValidationUtils.createValidationWriter(network.getId(), strictConfig, NullWriter.INSTANCE, ValidationType.TWTS);
        assertTrue(ValidationType.TWTS.check(network, strictConfig, validationWriter));
    }

    @Test
    void checkNetworkTwtsWritesTwtsTable() throws IOException {
        Network network = Mockito.mock(Network.class);
        Mockito.when(network.getId()).thenReturn("network");
        Mockito.when(network.getTwoWindingsTransformerStream()).thenAnswer(dummy -> Stream.of(transformer));

        Writer writer = new StringWriter();
        assertTrue(TransformersValidation.checkTransformers(network, strictConfig, writer));
        String content = writer.toString();
        assertEquals(String.join(System.lineSeparator(),
                "network TWTS check",
                "id;characteristic;value",
                "transformer;error;0.0226000",
                "transformer;upIncrement;0.906257",
                "transformer;downIncrement;-0.800773"), content.trim());

        assertTrue(TransformersValidation.checkTransformers(network, strictConfig, data));
        assertEquals(content, Files.readString(data));
    }

    @DisplayName("Rule: voltage is lower than target")
    @Test
    void checkTransformerShouldFailWhenVoltageTooLow() {
        Mockito.when(bus.getV()).thenReturn(LOW_V);
        assertFalse(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: voltage is higher than target")
    @Test
    void checkTransformerShouldFailWhenVoltageTooHigh() {
        Mockito.when(bus.getV()).thenReturn(HIGH_V);
        assertFalse(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkTransformerShouldSucceedWhenVoltageMatchTargetV() {
        Mockito.when(bus.getV()).thenReturn(TARGET_V);
        assertTrue(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: if no increase/decrease is possible, the check is not applies")
    @Test
    void checkTransformerShouldSucceedWhenIncreaseDecreaseNotPossible() {
        // Given no increase/decrease is possible: voltage ratio are undefined
        RatioTapChanger ratioTapChanger = transformer.getRatioTapChanger();
        RatioTapChangerStep previousStep = Mockito.mock(RatioTapChangerStep.class);
        RatioTapChangerStep nextStep = Mockito.mock(RatioTapChangerStep.class);
        Mockito.when(previousStep.getRho()).thenReturn(Double.NaN);
        Mockito.when(nextStep.getRho()).thenReturn(Double.NaN);
        Mockito.when(ratioTapChanger.getStep(TAP_POSITION - 1)).thenReturn(previousStep);
        Mockito.when(ratioTapChanger.getStep(TAP_POSITION + 1)).thenReturn(nextStep);
        Mockito.when(transformer.getRatioTapChanger()).thenReturn(ratioTapChanger);
        // When Then
        assertTrue(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
    }

}
