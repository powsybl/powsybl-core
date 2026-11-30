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

    private final double rho = 1.034;
    private final double rhoPreviousStep = 1.043;
    private final double rhoNextStep = 1.024;
    private final int tapPosition = 8;
    private final int lowTapPosition = 0;
    private final int highTapPosition = 30;
    private final double targetV = 92.7781;
    private final TwoSides regulatedSide = TwoSides.ONE;
    private final double v = 92.8007;
    private final double lowV = 88.13;
    private final double highV = 97.342;
    private final boolean connected = true;
    private final boolean mainComponent = true;

    private TwoWindingsTransformer transformer;
    private Bus bus;

    @Override
    @BeforeEach
    void setUp() throws IOException {
        super.setUp();

        bus = Mockito.mock(Bus.class);
        Mockito.when(bus.getV()).thenReturn(v);
        Mockito.when(bus.isInMainConnectedComponent()).thenReturn(mainComponent);

        BusView busView = Mockito.mock(BusView.class);
        Mockito.when(busView.getBus()).thenReturn(bus);
        Mockito.when(busView.getConnectableBus()).thenReturn(bus);

        Terminal terminal = Mockito.mock(Terminal.class);
        Mockito.when(terminal.getBusView()).thenReturn(busView);

        RatioTapChangerStep currentStep = Mockito.mock(RatioTapChangerStep.class);
        Mockito.when(currentStep.getRho()).thenReturn(rho);
        RatioTapChangerStep previousStep = Mockito.mock(RatioTapChangerStep.class);
        Mockito.when(previousStep.getRho()).thenReturn(rhoPreviousStep);
        RatioTapChangerStep nextStep = Mockito.mock(RatioTapChangerStep.class);
        Mockito.when(nextStep.getRho()).thenReturn(rhoNextStep);

        RatioTapChanger ratioTapChanger = Mockito.mock(RatioTapChanger.class);
        Mockito.when(ratioTapChanger.isRegulating()).thenReturn(true);
        Mockito.when(ratioTapChanger.getRegulatingTerminal()).thenReturn(terminal);
        Mockito.when(ratioTapChanger.getTapPosition()).thenReturn(tapPosition);
        Mockito.when(ratioTapChanger.getLowTapPosition()).thenReturn(lowTapPosition);
        Mockito.when(ratioTapChanger.getHighTapPosition()).thenReturn(highTapPosition);
        Mockito.when(ratioTapChanger.getCurrentStep()).thenReturn(currentStep);
        Mockito.when(ratioTapChanger.getStep(tapPosition - 1)).thenReturn(previousStep);
        Mockito.when(ratioTapChanger.getStep(tapPosition + 1)).thenReturn(nextStep);
        Mockito.when(ratioTapChanger.getRegulatingTargetV()).thenReturn(targetV);

        transformer = Mockito.mock(TwoWindingsTransformer.class);
        Mockito.when(transformer.getId()).thenReturn("transformer");
        Mockito.when(transformer.getTerminal1()).thenReturn(terminal);
        Mockito.when(transformer.getRatioTapChanger()).thenReturn(ratioTapChanger);
        Mockito.when(transformer.hasRatioTapChanger()).thenReturn(true);
    }

    @Test
    void checkTwtsValues() {
        assertTrue(TransformersValidation.checkTransformer(new TransformerData("test", rho, rhoPreviousStep, rhoNextStep, tapPosition, lowTapPosition, highTapPosition,
                                                            targetV, regulatedSide, v, connected, mainComponent), strictConfig, NullWriter.INSTANCE));
        // Error >= -Max(UpIncrement, DownIncrement)
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", rho, rhoPreviousStep, rhoNextStep, tapPosition, lowTapPosition, highTapPosition,
                                                             targetV, regulatedSide, lowV, connected, mainComponent), strictConfig, NullWriter.INSTANCE));
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", rho, Float.NaN, rhoNextStep, lowTapPosition, lowTapPosition, highTapPosition,
                                                             targetV, regulatedSide, lowV, connected, mainComponent), strictConfig, NullWriter.INSTANCE));
        // Error <= -Min(UpIncrement, DownIncrement)
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", rho, rhoPreviousStep, rhoNextStep, tapPosition, lowTapPosition, highTapPosition,
                                                             targetV, regulatedSide, highV, connected, mainComponent), strictConfig, NullWriter.INSTANCE));
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", rho, rhoPreviousStep, Float.NaN, highTapPosition, lowTapPosition, highTapPosition,
                                                             targetV, regulatedSide, highV, connected, mainComponent), strictConfig, NullWriter.INSTANCE));
        // check NaN vales
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", rho, rhoPreviousStep, rhoNextStep, tapPosition, lowTapPosition, highTapPosition,
                                                             Float.NaN, regulatedSide, v, connected, mainComponent), strictConfig, NullWriter.INSTANCE));
        assertFalse(TransformersValidation.checkTransformer(new TransformerData("test", rho, rhoPreviousStep, rhoNextStep, tapPosition, lowTapPosition, highTapPosition,
                                                             targetV, regulatedSide, Float.NaN, connected, mainComponent), strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule 2 (voltage is higher than target): if voltageDeviation (error) > 0 -> fail when required decrease > available decrease + threshold")
    @Test
    void checkTransformerShouldSucceedWhenVoltageTooHigh() {
        assertTrue(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
        Mockito.when(bus.getV()).thenReturn(highV);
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
        Mockito.when(bus.getV()).thenReturn(lowV);
        assertFalse(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
    }

    @DisplayName("Rule: voltage is higher than target")
    @Test
    void checkTransformerShouldFailWhenVoltageTooHigh() {
        Mockito.when(bus.getV()).thenReturn(highV);
        assertFalse(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
    }

    @Test
    void checkTransformerShouldSucceedWhenVoltageMatchTargetV() {
        Mockito.when(bus.getV()).thenReturn(targetV);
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
        Mockito.when(ratioTapChanger.getStep(tapPosition - 1)).thenReturn(previousStep);
        Mockito.when(ratioTapChanger.getStep(tapPosition + 1)).thenReturn(nextStep);
        Mockito.when(transformer.getRatioTapChanger()).thenReturn(ratioTapChanger);
        // When Then
        assertTrue(TransformersValidation.checkTransformer(transformer, strictConfig, NullWriter.INSTANCE));
    }

}
