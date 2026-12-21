/**
 * Copyright (c) 2026, Elia Group (https://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.stateestimation;

import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ThreeSides;
import com.powsybl.iidm.network.VariantManagerConstants;
import com.powsybl.iidm.network.extensions.BranchObservability;
import com.powsybl.iidm.network.extensions.BranchObservabilityAdder;
import com.powsybl.iidm.network.extensions.InjectionObservability;
import com.powsybl.iidm.network.extensions.InjectionObservabilityAdder;
import com.powsybl.iidm.network.extensions.ObservabilityArea;
import com.powsybl.iidm.network.extensions.ObservabilityAreaAdder;
import com.powsybl.iidm.network.test.BoundaryLineNetworkFactory;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import com.powsybl.iidm.network.test.ThreeWindingsTransformerNetworkFactory;
import com.powsybl.stateestimation.ObservabilityResult.ElementObservability;
import com.powsybl.stateestimation.ObservabilityResult.IslandStatus;
import com.powsybl.stateestimation.ObservabilityResult.ObservableIsland;
import com.powsybl.stateestimation.ObservabilityResult.QuantityRedundancy;
import com.powsybl.stateestimation.StateEstimationResult.QuantityAccuracy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Šime Pavlić {@literal <sime.pavlic at kickstage.com>}
 */
class ObservabilityExtensionsWriterTest {

    private static ObservabilityResult resultWithIslands(ObservableIsland... islands) {
        return new ObservabilityResultImpl(ObservabilityResult.Status.COMPLETED, null, List.of(islands), List.of());
    }

    private static ObservabilityResult resultWithElements(ElementObservability... elements) {
        return new ObservabilityResultImpl(ObservabilityResult.Status.COMPLETED, null, List.of(), List.of(elements));
    }

    private static ObservableIsland island(int number, IslandStatus status, String... busIds) {
        return new ObservabilityResultImpl.ObservableIslandImpl(number, status, Set.of(busIds));
    }

    private static ElementObservability element(String elementId, boolean observable, QuantityRedundancy... redundancies) {
        return new ObservabilityResultImpl.ElementObservabilityImpl(elementId, observable, List.of(redundancies));
    }

    private static QuantityRedundancy redundancy(Quantity quantity, ThreeSides side, Boolean redundant) {
        return new ObservabilityResultImpl.QuantityRedundancyImpl(quantity, side, redundant);
    }

    private static StateEstimationResult estimateWith(QuantityAccuracy... accuracies) {
        return new StateEstimationResultImpl(VariantManagerConstants.INITIAL_VARIANT_ID, List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(accuracies));
    }

    private static QuantityAccuracy accuracy(String elementId, Quantity quantity, ThreeSides side, double standardDeviation) {
        return new StateEstimationResultImpl.QuantityAccuracyImpl(elementId, quantity, side, standardDeviation);
    }

    private static ObservabilityArea.AreaCharacteristics area(Network network, String voltageLevelId, String busId) {
        return network.getVoltageLevel(voltageLevelId).getExtension(ObservabilityArea.class)
                .getBusView().getObservabilityArea(busId);
    }

    @Test
    void addsAnAreaToTheVoltageLevelOfEachIslandBus() {
        Network network = EurostagTutorialExample1Factory.create();
        ObservabilityResult observability = resultWithIslands(
                island(0, IslandStatus.OBSERVABLE, "VLGEN_0", "VLHV1_0"),
                island(1, IslandStatus.BORDER, "VLHV2_0"),
                island(2, IslandStatus.NON_OBSERVABLE, "VLLOAD_0"));

        ObservabilityExtensionsWriter.write(network, observability, estimateWith());

        assertEquals(0, area(network, "VLGEN", "VLGEN_0").getAreaNumber());
        assertEquals(ObservabilityArea.ObservabilityStatus.OBSERVABLE, area(network, "VLGEN", "VLGEN_0").getStatus());
        assertEquals(0, area(network, "VLHV1", "VLHV1_0").getAreaNumber());
        assertEquals(1, area(network, "VLHV2", "VLHV2_0").getAreaNumber());
        assertEquals(ObservabilityArea.ObservabilityStatus.BORDER, area(network, "VLHV2", "VLHV2_0").getStatus());
        assertEquals(2, area(network, "VLLOAD", "VLLOAD_0").getAreaNumber());
        assertEquals(ObservabilityArea.ObservabilityStatus.NON_OBSERVABLE, area(network, "VLLOAD", "VLLOAD_0").getStatus());
    }

    @Test
    void addsNoAreaToAVoltageLevelWithoutABusInAnIsland() {
        Network network = EurostagTutorialExample1Factory.create();

        ObservabilityExtensionsWriter.write(network, resultWithIslands(island(0, IslandStatus.OBSERVABLE, "VLGEN_0")), estimateWith());

        assertNull(network.getVoltageLevel("VLLOAD").getExtension(ObservabilityArea.class));
    }

    @Test
    void skipsABusThatTheBusViewDoesNotContain() {
        Network network = EurostagTutorialExample1Factory.create();

        ObservabilityExtensionsWriter.write(network, resultWithIslands(island(0, IslandStatus.OBSERVABLE, "VLLOAD_0", "GONE_0")),
                estimateWith());

        assertEquals(0, area(network, "VLLOAD", "VLLOAD_0").getAreaNumber());
    }

    @Test
    void writesToANodeBreakerVoltageLevelAndItsBusbarSection() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        String busId = network.getVoltageLevel("S1VL1").getBusView().getBuses().iterator().next().getId();
        ObservabilityResult observability = new ObservabilityResultImpl(ObservabilityResult.Status.COMPLETED, null,
                List.of(island(0, IslandStatus.OBSERVABLE, busId)), List.of(element("S1VL1_BBS", true)));

        ObservabilityExtensionsWriter.write(network, observability, estimateWith());

        assertEquals(0, area(network, "S1VL1", busId).getAreaNumber());
        assertNotNull(network.getBusbarSection("S1VL1_BBS").getExtension(InjectionObservability.class));
    }

    @Test
    void writesTheObservableFlagOfAnElement() {
        Network network = EurostagTutorialExample1Factory.create();

        ObservabilityExtensionsWriter.write(network, resultWithElements(element("GEN", false), element("NHV1_NHV2_1", true)),
                estimateWith());

        assertFalse(network.getGenerator("GEN").getExtension(InjectionObservability.class).isObservable());
        assertTrue(network.getLine("NHV1_NHV2_1").getExtension(BranchObservability.class).isObservable());
    }

    @Test
    void pairsARedundancyOfAnInjectionWithTheAccuracyOfTheSameQuantity() {
        Network network = EurostagTutorialExample1Factory.create();
        ObservabilityResult observability = resultWithElements(element("LOAD", true,
                redundancy(Quantity.ACTIVE_POWER, null, true),
                redundancy(Quantity.REACTIVE_POWER, null, false)));
        StateEstimationResult estimate = estimateWith(
                accuracy("LOAD", Quantity.ACTIVE_POWER, null, 1.5),
                accuracy("LOAD", Quantity.REACTIVE_POWER, null, 2.5));

        ObservabilityExtensionsWriter.write(network, observability, estimate);

        InjectionObservability<Load> written = network.getLoad("LOAD").getExtension(InjectionObservability.class);
        assertEquals(1.5, written.getQualityP().orElseThrow().getStandardDeviation());
        assertTrue(written.getQualityP().orElseThrow().isRedundant().orElseThrow());
        assertEquals(2.5, written.getQualityQ().orElseThrow().getStandardDeviation());
        assertFalse(written.getQualityQ().orElseThrow().isRedundant().orElseThrow());
    }

    @Test
    void pairsARedundancyOfABranchWithTheAccuracyAtTheSameSide() {
        Network network = EurostagTutorialExample1Factory.create();
        ObservabilityResult observability = resultWithElements(element("NHV1_NHV2_1", true,
                redundancy(Quantity.ACTIVE_POWER, ThreeSides.ONE, true),
                redundancy(Quantity.ACTIVE_POWER, ThreeSides.TWO, false),
                redundancy(Quantity.REACTIVE_POWER, ThreeSides.ONE, false),
                redundancy(Quantity.REACTIVE_POWER, ThreeSides.TWO, true)));
        StateEstimationResult estimate = estimateWith(
                accuracy("NHV1_NHV2_1", Quantity.ACTIVE_POWER, ThreeSides.ONE, 1.0),
                accuracy("NHV1_NHV2_1", Quantity.ACTIVE_POWER, ThreeSides.TWO, 2.0),
                accuracy("NHV1_NHV2_1", Quantity.REACTIVE_POWER, ThreeSides.ONE, 3.0),
                accuracy("NHV1_NHV2_1", Quantity.REACTIVE_POWER, ThreeSides.TWO, 4.0));

        ObservabilityExtensionsWriter.write(network, observability, estimate);

        BranchObservability<Line> written = network.getLine("NHV1_NHV2_1").getExtension(BranchObservability.class);
        assertEquals(1.0, written.getQualityP1().orElseThrow().getStandardDeviation());
        assertTrue(written.getQualityP1().orElseThrow().isRedundant().orElseThrow());
        assertEquals(2.0, written.getQualityP2().orElseThrow().getStandardDeviation());
        assertFalse(written.getQualityP2().orElseThrow().isRedundant().orElseThrow());
        assertEquals(3.0, written.getQualityQ1().orElseThrow().getStandardDeviation());
        assertFalse(written.getQualityQ1().orElseThrow().isRedundant().orElseThrow());
        assertEquals(4.0, written.getQualityQ2().orElseThrow().getStandardDeviation());
        assertTrue(written.getQualityQ2().orElseThrow().isRedundant().orElseThrow());
    }

    @Test
    void writesNoQualityForAQuantityWithoutAnAccuracy() {
        Network network = EurostagTutorialExample1Factory.create();
        ObservabilityResult observability = resultWithElements(element("GEN", true,
                redundancy(Quantity.ACTIVE_POWER, null, true),
                redundancy(Quantity.REACTIVE_POWER, null, true),
                redundancy(Quantity.VOLTAGE, null, true)));

        ObservabilityExtensionsWriter.write(network, observability, StateEstimationResultImpl.failed(VariantManagerConstants.INITIAL_VARIANT_ID));

        InjectionObservability<Generator> written = network.getGenerator("GEN").getExtension(InjectionObservability.class);
        assertTrue(written.isObservable());
        assertTrue(written.getQualityP().isEmpty());
        assertTrue(written.getQualityQ().isEmpty());
        assertTrue(written.getQualityV().isEmpty());
    }

    @Test
    void writesAStandardDeviationWithoutAFlagWhenTheRedundancyIsUnknown() {
        Network network = EurostagTutorialExample1Factory.create();
        ObservabilityResult observability = resultWithElements(element("LOAD", true,
                redundancy(Quantity.ACTIVE_POWER, null, null)));
        StateEstimationResult estimate = estimateWith(
                accuracy("LOAD", Quantity.ACTIVE_POWER, null, 1.5),
                accuracy("LOAD", Quantity.REACTIVE_POWER, null, 2.5));

        ObservabilityExtensionsWriter.write(network, observability, estimate);

        InjectionObservability<Load> written = network.getLoad("LOAD").getExtension(InjectionObservability.class);
        assertEquals(1.5, written.getQualityP().orElseThrow().getStandardDeviation());
        assertTrue(written.getQualityP().orElseThrow().isRedundant().isEmpty(), "the analysis did not establish the redundancy");
        assertEquals(2.5, written.getQualityQ().orElseThrow().getStandardDeviation());
        assertTrue(written.getQualityQ().orElseThrow().isRedundant().isEmpty(), "the result has no redundancy for the quantity");
    }

    @Test
    void usesTheVoltageAccuracyOfTheBusWhenTheInjectionHasNone() {
        Network network = EurostagTutorialExample1Factory.create();

        ObservabilityExtensionsWriter.write(network, resultWithElements(element("LOAD", true)),
                estimateWith(accuracy("VLLOAD_0", Quantity.VOLTAGE, null, 0.2)));

        InjectionObservability<Load> written = network.getLoad("LOAD").getExtension(InjectionObservability.class);
        assertEquals(0.2, written.getQualityV().orElseThrow().getStandardDeviation());
    }

    @Test
    void prefersTheVoltageAccuracyOfAnInjectionToTheOneOfItsBus() {
        Network network = EurostagTutorialExample1Factory.create();
        StateEstimationResult estimate = estimateWith(
                accuracy("VLGEN_0", Quantity.VOLTAGE, null, 0.2),
                accuracy("GEN", Quantity.VOLTAGE, null, 0.1));

        ObservabilityExtensionsWriter.write(network, resultWithElements(element("GEN", true)), estimate);

        InjectionObservability<Generator> written = network.getGenerator("GEN").getExtension(InjectionObservability.class);
        assertEquals(0.1, written.getQualityV().orElseThrow().getStandardDeviation());
    }

    @Test
    void writesNoVoltageQualityForADisconnectedInjection() {
        Network network = EurostagTutorialExample1Factory.create();
        network.getLoad("LOAD").getTerminal().disconnect();

        ObservabilityExtensionsWriter.write(network, resultWithElements(element("LOAD", true)),
                estimateWith(accuracy("VLLOAD_0", Quantity.VOLTAGE, null, 0.2)));

        InjectionObservability<Load> written = network.getLoad("LOAD").getExtension(InjectionObservability.class);
        assertTrue(written.getQualityV().isEmpty());
    }

    @Test
    void writesABoundaryLineAsAnInjectionFromTheEntriesWithoutASide() {
        Network network = BoundaryLineNetworkFactory.create();
        ObservabilityResult observability = resultWithElements(element("BL", true,
                redundancy(Quantity.ACTIVE_POWER, null, true),
                redundancy(Quantity.REACTIVE_POWER, ThreeSides.ONE, true)));
        StateEstimationResult estimate = estimateWith(
                accuracy("BL", Quantity.ACTIVE_POWER, null, 1.0),
                accuracy("BL", Quantity.REACTIVE_POWER, ThreeSides.ONE, 2.0));

        ObservabilityExtensionsWriter.write(network, observability, estimate);

        InjectionObservability<BoundaryLine> written = network.getBoundaryLine("BL").getExtension(InjectionObservability.class);
        assertEquals(1.0, written.getQualityP().orElseThrow().getStandardDeviation());
        assertTrue(written.getQualityP().orElseThrow().isRedundant().orElseThrow());
        assertTrue(written.getQualityQ().isEmpty(), "an entry with a side is not used for a boundary line");
    }

    @Test
    void writesAndRemovesTheExtensionOfATieLine() {
        Network network = EurostagTutorialExample1Factory.createWithTieLine();

        ObservabilityExtensionsWriter.write(network, resultWithElements(element("NHV1_NHV2_1", true)), estimateWith());
        assertNotNull(network.getTieLine("NHV1_NHV2_1").getExtension(BranchObservability.class));

        ObservabilityExtensionsWriter.write(network, resultWithElements(), estimateWith());
        assertNull(network.getTieLine("NHV1_NHV2_1").getExtension(BranchObservability.class));
    }

    @Test
    void skipsAnUnknownElementAndAThreeWindingsTransformer() {
        Network network = ThreeWindingsTransformerNetworkFactory.create();
        ObservabilityResult observability = resultWithElements(element("3WT", true), element("GONE", true));

        assertDoesNotThrow(() -> ObservabilityExtensionsWriter.write(network, observability, estimateWith()));

        assertTrue(network.getThreeWindingsTransformer("3WT").getExtensions().isEmpty());
    }

    @Test
    void removesEveryObservabilityExtensionBeforeWriting() {
        Network network = EurostagTutorialExample1Factory.create();
        network.getGenerator("GEN").newExtension(InjectionObservabilityAdder.class).withObservable(true).add();
        network.getLine("NHV1_NHV2_2").newExtension(BranchObservabilityAdder.class).withObservable(true).add();
        network.getVoltageLevel("VLHV2").newExtension(ObservabilityAreaAdder.class)
                .withObservabilityAreaByBusViewBus("VLHV2_0", 7, ObservabilityArea.ObservabilityStatus.OBSERVABLE)
                .add();

        ObservabilityExtensionsWriter.write(network, resultWithElements(element("LOAD", true)), estimateWith());

        assertNull(network.getGenerator("GEN").getExtension(InjectionObservability.class));
        assertNull(network.getLine("NHV1_NHV2_2").getExtension(BranchObservability.class));
        assertNull(network.getVoltageLevel("VLHV2").getExtension(ObservabilityArea.class));
        assertNotNull(network.getLoad("LOAD").getExtension(InjectionObservability.class));
    }

    @Test
    void removesTheExtensionsAndAddsNothingForAFailedAnalysis() {
        Network network = EurostagTutorialExample1Factory.create();
        network.getGenerator("GEN").newExtension(InjectionObservabilityAdder.class).withObservable(true).add();
        ObservabilityResult failed = new ObservabilityResultImpl(ObservabilityResult.Status.FAILED, "no measurement",
                List.of(island(0, IslandStatus.OBSERVABLE, "VLGEN_0")), List.of(element("LOAD", true)));

        ObservabilityExtensionsWriter.write(network, failed, estimateWith());

        assertNull(network.getGenerator("GEN").getExtension(InjectionObservability.class));
        assertNull(network.getVoltageLevel("VLGEN").getExtension(ObservabilityArea.class));
        assertNull(network.getLoad("LOAD").getExtension(InjectionObservability.class));
    }
}
