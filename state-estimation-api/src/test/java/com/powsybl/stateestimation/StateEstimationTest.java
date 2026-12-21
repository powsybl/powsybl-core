/**
 * Copyright (c) 2026, Elia Group (https://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.stateestimation;

import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.PowsyblCoreReportResourceBundle;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.test.PowsyblTestReportResourceBundle;
import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.extensions.ObservabilityArea;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Šime Pavlić {@literal <sime.pavlic at kickstage.com>}
 */
class StateEstimationTest {

    private Network network;

    @BeforeEach
    void setUp() {
        network = EurostagTutorialExample1Factory.create();
        StateEstimationProviderMock.forget();
    }

    @Test
    void findsTheDefaultProvider() {
        StateEstimation.Runner runner = StateEstimation.find();
        assertEquals(StateEstimationProviderMock.NAME, runner.getName());
        assertEquals("1.0", runner.getVersion());
    }

    @Test
    void findsAProviderByName() {
        assertEquals(StateEstimationProviderMock.NAME,
                StateEstimation.find(StateEstimationProviderMock.NAME).getName());
    }

    @Test
    void refusesAnUnknownProvider() {
        PowsyblException thrown = assertThrows(PowsyblException.class,
                () -> StateEstimation.find("NoSuchEstimator"));
        assertTrue(thrown.getMessage().contains("NoSuchEstimator"),
                "the message should name the implementation that was asked for: " + thrown.getMessage());
    }

    @Test
    void oneProviderServesAllThreeOperations() {
        StateEstimation.Runner runner = StateEstimation.find(StateEstimationProviderMock.NAME);

        ObservabilityResult observability = runner.analyseObservability(network);
        StateEstimationResult estimate = runner.estimate(network);
        BadDataResult badData = runner.detectBadData(network, estimate, observability);

        assertEquals(ObservabilityResult.Status.COMPLETED, observability.getStatus());
        assertEquals(ObservabilityResult.IslandStatus.OBSERVABLE, observability.getObservableIslands().get(0).getStatus());
        assertEquals(StateEstimationResult.Status.FULLY_ESTIMATED, estimate.getStatus());
        assertEquals(BadDataResult.Status.NO_BAD_DATA, badData.getStatus());
    }

    @Test
    void estimatesAgainstTheWorkingVariantByDefault() {
        StateEstimation.estimate(network);
        assertEquals(network.getVariantManager().getWorkingVariantId(), StateEstimationProviderMock.getLastWorkingVariantId());
        assertSame(network, StateEstimationProviderMock.getLastNetwork());
    }

    @Test
    void passesTheNamedVariantThrough() {
        network.getVariantManager().cloneVariant(
                network.getVariantManager().getWorkingVariantId(), "snapshot");

        StateEstimation.estimate(network, "snapshot", StateEstimationRunParameters.getDefault());
        assertEquals("snapshot", StateEstimationProviderMock.getLastWorkingVariantId());

        StateEstimation.analyseObservability(network, "snapshot", StateEstimationRunParameters.getDefault());
        assertEquals("snapshot", StateEstimationProviderMock.getLastWorkingVariantId());
    }

    @Test
    void passesParametersThrough() {
        StateEstimationParameters parameters = new StateEstimationParameters()
                .setZeroInjectionMode(StateEstimationParameters.ZeroInjectionMode.EQUALITY_CONSTRAINT)
                .setResidualThreshold(2.5);

        StateEstimation.estimate(network, parameters);

        StateEstimationParameters seen = StateEstimationProviderMock.getLastRunParameters().getStateEstimationParameters();
        assertSame(parameters, seen);
        assertEquals(StateEstimationParameters.ZeroInjectionMode.EQUALITY_CONSTRAINT, seen.getZeroInjectionMode());
        assertEquals(2.5, seen.getResidualThreshold());
    }

    @Test
    void fillsInDefaultsWhenGivenNoParameters() {
        StateEstimation.estimate(network);

        StateEstimationRunParameters runParameters = StateEstimationProviderMock.getLastRunParameters();
        assertEquals(StateEstimationParameters.DEFAULT_ZERO_INJECTION_MODE,
                runParameters.getStateEstimationParameters().getZeroInjectionMode());
        assertEquals(StateEstimationParameters.DEFAULT_RESIDUAL_THRESHOLD,
                runParameters.getStateEstimationParameters().getResidualThreshold());
        assertEquals(StateEstimationParameters.BusInjectionPolicy.REQUIRE_ALL_METERED,
                runParameters.getStateEstimationParameters().getBusInjectionPolicy());
    }

    @Test
    void passesTheBusInjectionPolicyThrough() {
        StateEstimationParameters parameters = new StateEstimationParameters()
                .setBusInjectionPolicy(StateEstimationParameters.BusInjectionPolicy.SUM_METERED);

        StateEstimation.estimate(network, parameters);

        assertEquals(StateEstimationParameters.BusInjectionPolicy.SUM_METERED,
                StateEstimationProviderMock.getLastRunParameters().getStateEstimationParameters().getBusInjectionPolicy());
    }

    @Test
    void estimatesAsynchronously() throws InterruptedException, ExecutionException {
        StateEstimationResult result = StateEstimation.find()
                .estimateAsync(network, network.getVariantManager().getWorkingVariantId(),
                        StateEstimationRunParameters.getDefault())
                .get();
        assertEquals(StateEstimationResult.Status.FULLY_ESTIMATED, result.getStatus());
    }

    @Test
    void returnsWhatTheProviderEstimated() {
        StateEstimationResult result = StateEstimation.estimate(network);

        assertEquals(StateEstimationResult.Status.FULLY_ESTIMATED, result.getStatus());

        assertEquals(1, result.getComponentResults().size());
        StateEstimationResult.ComponentResult component = result.getComponentResults().get(0);
        assertEquals(StateEstimationResult.ComponentResult.Status.ESTIMATED, component.getStatus());
        assertEquals(3, component.getIterationCount());
        assertEquals(List.of(StateEstimationProviderMock.BUS_ID), component.getReferenceBusIds());

        assertEquals(1, result.getBusResults().size());
        assertEquals(StateEstimationProviderMock.ESTIMATED_V, result.getBusResults().get(0).getV());
        assertEquals(StateEstimationProviderMock.ESTIMATED_ANGLE, result.getBusResults().get(0).getAngle());

        assertEquals(1, result.getMeasurementResults().size());
        assertEquals(0.5, result.getMeasurementResults().get(0).getResidual(), 1e-12);
    }

    @Test
    void reportsObservabilityInTheVocabularyOfTheIidmExtensions() {
        ObservabilityResult observability = StateEstimation.analyseObservability(network);

        assertEquals(1, observability.getObservableIslands().size());
        assertEquals(ObservabilityResult.Status.COMPLETED, observability.getStatus());
        assertEquals(ObservabilityResult.IslandStatus.OBSERVABLE, observability.getObservableIslands().get(0).getStatus());
        assertTrue(observability.getIsland(StateEstimationProviderMock.BUS_ID).isPresent());
        assertTrue(observability.getIsland("NotEstimated").isEmpty());

        ObservabilityResult.ElementObservability element =
                observability.getElementObservability(StateEstimationProviderMock.BUS_ID).orElseThrow();
        assertTrue(element.isObservable());
        assertEquals(1, element.getRedundancies().size());
        assertTrue(element.getRedundancies().get(0).isRedundant().orElseThrow());
        assertTrue(element.getRedundancies().get(0).getSide().isEmpty());
    }

    @Test
    void detectBadDataWorksFromAnEstimateItDidNotCompute() {
        ObservabilityResult observability = StateEstimation.analyseObservability(network);
        StateEstimationResult estimate = StateEstimation.estimate(network);
        StateEstimationProviderMock.forget();

        BadDataResult badData = StateEstimation.detectBadData(network, estimate, observability);

        assertSame(estimate, StateEstimationProviderMock.getLastEstimate());
        assertSame(observability, StateEstimationProviderMock.getLastObservability());
        assertEquals(BadDataResult.Status.NO_BAD_DATA, badData.getStatus());
        assertTrue(badData.getSuspectMeasurements().isEmpty());
    }

    @Test
    void reportsTheMeasurementsNoTestCanClear() {
        ObservabilityResult observability = StateEstimation.analyseObservability(network);
        StateEstimationResult estimate = StateEstimation.estimate(network);

        BadDataResult badData = StateEstimation.detectBadData(network, estimate, observability);

        assertEquals(1, badData.getUncheckableMeasurementIds().size());
        assertTrue(badData.getUncheckableMeasurementIds()
                .contains(StateEstimationProviderMock.CRITICAL_MEASUREMENT_ID));
    }

    @Test
    void carriesAnImplementationsOwnResultsAsAnExtension() {
        StateEstimationResultImpl result = (StateEstimationResultImpl) StateEstimation.estimate(network);
        ExampleExtension statistic = new ExampleExtension(21.4);

        result.addExtension(ExampleExtension.class, statistic);

        assertSame(statistic, result.getExtension(ExampleExtension.class));
        assertEquals(1, result.getExtensions().size());
    }

    @Test
    void writesItsFunctionalLogsToTheReportNodeItWasGiven() {
        ReportNode reportRoot = ReportNode.newRootReportNode()
                .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
                .withMessageTemplate("testStateEstimation")
                .build();

        StateEstimation.estimate(network, "InitialState",
                StateEstimationRunParameters.getDefault().setReportNode(reportRoot));

        assertEquals(1, reportRoot.getChildren().size());
        assertEquals("State estimation test variantId = InitialState", reportRoot.getChildren().get(0).getMessage());
    }

    @Test
    void reportsWhichSettingAnImplementationCannotHonor() {
        ReportNode reportRoot = ReportNode.newRootReportNode()
                .withResourceBundles(PowsyblTestReportResourceBundle.TEST_BASE_NAME, PowsyblCoreReportResourceBundle.BASE_NAME)
                .withMessageTemplate("testStateEstimation")
                .withUntypedValue("variantId", "InitialState")
                .build();

        StateEstimationRunParameters runParameters = new StateEstimationRunParameters()
                .setParameters(new StateEstimationParameters()
                        .setZeroInjectionMode(StateEstimationParameters.ZeroInjectionMode.EQUALITY_CONSTRAINT))
                .setReportNode(reportRoot);

        assertFalse(StateEstimation.checkParameters(runParameters));
        assertEquals(1, reportRoot.getChildren().size());
        assertEquals("State estimation parameter zeroInjectionMode value EQUALITY_CONSTRAINT is not supported",
                reportRoot.getChildren().get(0).getMessage());
    }

    @Test
    void honorsTheDefaultSettings() {
        assertTrue(StateEstimation.checkDefaultParameters(ReportNode.NO_OP));
        assertTrue(StateEstimation.find().checkDefaultParameters(ReportNode.NO_OP));
        assertTrue(StateEstimation.find().checkParameters(StateEstimationRunParameters.getDefault()));
    }

    @Test
    void reportsAMeasurementThatDisagreesWithTheEstimate() {
        ObservabilityResult observability = StateEstimation.analyseObservability(network);
        StateEstimationResult estimate = StateEstimation.estimate(network);

        StateEstimationRunParameters strict = new StateEstimationRunParameters()
                .setParameters(new StateEstimationParameters().setResidualThreshold(2.0));
        BadDataResult badData = StateEstimation.detectBadData(network, estimate, observability, strict);

        assertEquals(BadDataResult.Status.BAD_DATA_DETECTED, badData.getStatus());
        assertEquals(1, badData.getSuspectMeasurements().size());

        BadDataResult.SuspectMeasurement suspect = badData.getSuspectMeasurements().get(0);
        assertEquals(StateEstimationProviderMock.MEASUREMENT_ID, suspect.getMeasurementId());
        assertEquals(StateEstimationProviderMock.NORMALIZED_RESIDUAL, suspect.getNormalizedResidual());
    }

    @Test
    void writesTheEstimatedStateAndTheFlowsItImplies() {
        StateEstimationResult estimate = StateEstimation.estimate(network);

        StateEstimation.writeResultsToNetwork(network, estimate);

        Bus bus = network.getVoltageLevel(StateEstimationProviderMock.VOLTAGE_LEVEL_ID)
                .getBusView().getBus(StateEstimationProviderMock.BUS_ID);
        assertEquals(StateEstimationProviderMock.ESTIMATED_V, bus.getV(), 1e-12);
        assertEquals(StateEstimationProviderMock.ESTIMATED_ANGLE, bus.getAngle(), 1e-12);

        Branch<?> branch = network.getBranch(StateEstimationProviderMock.BRANCH_ID);
        assertEquals(StateEstimationProviderMock.ESTIMATED_P1, branch.getTerminal1().getP(), 1e-12);
        assertEquals(StateEstimationProviderMock.ESTIMATED_Q1, branch.getTerminal1().getQ(), 1e-12);
        assertEquals(StateEstimationProviderMock.ESTIMATED_P2, branch.getTerminal2().getP(), 1e-12,
                "the flows have to go in too, or the network holds new voltages next to stale flows");
        assertEquals(StateEstimationProviderMock.ESTIMATED_Q2, branch.getTerminal2().getQ(), 1e-12);
    }

    @Test
    void clearsWhateverTheResultDoesNotMention() {
        Bus stale = network.getVoltageLevel("VLLOAD").getBusView().getBus("VLLOAD_0");
        stale.setV(147.6).setAngle(-9.6);

        StateEstimation.writeResultsToNetwork(network, StateEstimation.estimate(network));

        assertTrue(Double.isNaN(stale.getV()),
                "a bus the estimation skipped is cleared, so the network says which parts carry an estimate");
        assertTrue(Double.isNaN(stale.getAngle()));
    }

    @Test
    void writesIntoTheNamedVariantAndLeavesTheWorkingOneSelected() {
        String initial = network.getVariantManager().getWorkingVariantId();
        network.getVariantManager().cloneVariant(initial, "snapshot");

        StateEstimationResult estimate = StateEstimation.estimate(network);
        StateEstimation.writeResultsToNetwork(network, "snapshot", estimate);

        assertEquals(initial, network.getVariantManager().getWorkingVariantId(),
                "the writer restores the variant it found");

        Bus bus = network.getVoltageLevel(StateEstimationProviderMock.VOLTAGE_LEVEL_ID)
                .getBusView().getBus(StateEstimationProviderMock.BUS_ID);
        assertTrue(Double.isNaN(bus.getV()), "the initial variant is untouched");
        assertTrue(Double.isNaN(bus.getAngle()));

        network.getVariantManager().setWorkingVariant("snapshot");
        bus = network.getVoltageLevel(StateEstimationProviderMock.VOLTAGE_LEVEL_ID)
                .getBusView().getBus(StateEstimationProviderMock.BUS_ID);
        assertEquals(StateEstimationProviderMock.ESTIMATED_V, bus.getV(), 1e-12);
        assertEquals(StateEstimationProviderMock.ESTIMATED_ANGLE, bus.getAngle(), 1e-12);
    }

    @Test
    void writesObservabilityToTheIidmExtensions() {
        ObservabilityResult observability = StateEstimation.analyseObservability(network);
        StateEstimationResult estimate = StateEstimation.estimate(network);

        StateEstimation.writeObservabilityToNetwork(network, observability, estimate);

        ObservabilityArea.AreaCharacteristics area = network.getVoltageLevel(StateEstimationProviderMock.VOLTAGE_LEVEL_ID)
                .getExtension(ObservabilityArea.class)
                .getBusView().getObservabilityArea(StateEstimationProviderMock.BUS_ID);
        assertEquals(0, area.getAreaNumber());
        assertEquals(ObservabilityArea.ObservabilityStatus.OBSERVABLE, area.getStatus());
    }

    @Test
    void passesTheNamedVariantToTheObservabilityWrite() {
        network.getVariantManager().cloneVariant(network.getVariantManager().getWorkingVariantId(), "snapshot");
        ObservabilityResult observability = StateEstimation.analyseObservability(network);
        StateEstimationResult estimate = StateEstimation.estimate(network);

        StateEstimation.writeObservabilityToNetwork(network, "snapshot", observability, estimate);

        assertEquals("snapshot", StateEstimationProviderMock.getLastWorkingVariantId());
    }

    @Test
    void refusesToWriteObservabilityWhenAnArgumentIsNull() {
        StateEstimation.Runner runner = StateEstimation.find();
        ObservabilityResult observability = StateEstimation.analyseObservability(network);
        StateEstimationResult estimate = StateEstimation.estimate(network);

        assertThrows(NullPointerException.class, () -> runner.writeObservabilityToNetwork(null, observability, estimate));
        assertThrows(NullPointerException.class, () -> runner.writeObservabilityToNetwork(network, null, estimate));
        assertThrows(NullPointerException.class, () -> runner.writeObservabilityToNetwork(network, observability, null));
        assertThrows(NullPointerException.class, () -> runner.writeObservabilityToNetwork(network, null, observability, estimate));
    }

    @Test
    void refusesToWriteWithoutANetworkOrAResult() {
        StateEstimation.Runner runner = StateEstimation.find();
        StateEstimationResult estimate = StateEstimation.estimate(network);

        assertThrows(NullPointerException.class, () -> runner.writeResultsToNetwork(null, estimate));
        assertThrows(NullPointerException.class, () -> runner.writeResultsToNetwork(network, null));
        assertThrows(NullPointerException.class, () -> runner.writeResultsToNetwork(network, null, estimate));
    }
}
