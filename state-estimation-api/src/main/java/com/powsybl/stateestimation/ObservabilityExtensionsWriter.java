/**
 * Copyright (c) 2026, Elia Group (https://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.stateestimation;

import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Injection;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ThreeSides;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.iidm.network.extensions.BranchObservability;
import com.powsybl.iidm.network.extensions.BranchObservabilityAdder;
import com.powsybl.iidm.network.extensions.InjectionObservability;
import com.powsybl.iidm.network.extensions.InjectionObservabilityAdder;
import com.powsybl.iidm.network.extensions.ObservabilityArea;
import com.powsybl.iidm.network.extensions.ObservabilityAreaAdder;
import com.powsybl.stateestimation.ObservabilityResult.ElementObservability;
import com.powsybl.stateestimation.ObservabilityResult.ObservableIsland;
import com.powsybl.stateestimation.ObservabilityResult.QuantityRedundancy;
import com.powsybl.stateestimation.StateEstimationResult.QuantityAccuracy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Writes an {@link ObservabilityResult} to the IIDM observability extensions of a network. The
 * contract is described in
 * {@link StateEstimationProvider#writeObservabilityToNetwork(Network, String, ObservabilityResult, StateEstimationResult)}.
 *
 * <p>For a quantity without an accuracy, the writer passes NaN to the adder as the standard
 * deviation. The adders of the IIDM implementation create no {@code ObservabilityQuality} for NaN.</p>
 *
 * @author Šime Pavlić {@literal <sime.pavlic at kickstage.com>}
 */
final class ObservabilityExtensionsWriter {

    private final Network network;
    private final Map<String, List<QuantityAccuracy>> accuraciesByElementId;

    private ObservabilityExtensionsWriter(Network network, StateEstimationResult estimate) {
        this.network = network;
        this.accuraciesByElementId = estimate.getQuantityAccuracies().stream()
                .collect(Collectors.groupingBy(QuantityAccuracy::getElementId));
    }

    static void write(Network network, ObservabilityResult observability, StateEstimationResult estimate) {
        ObservabilityExtensionsWriter writer = new ObservabilityExtensionsWriter(network, estimate);
        writer.removeExtensions();
        if (observability.getStatus() == ObservabilityResult.Status.FAILED) {
            return;
        }
        writer.writeAreas(observability.getObservableIslands());
        for (ElementObservability element : observability.getElementObservabilities()) {
            Identifiable<?> identifiable = network.getIdentifiable(element.getElementId());
            if (identifiable instanceof Injection<?> injection) {
                writer.writeInjection(injection, element);
            } else if (identifiable instanceof Branch<?> branch) {
                writer.writeBranch(branch, element);
            }
        }
    }

    /** Removes every observability extension of the network, so that the extensions describe this result only. */
    private void removeExtensions() {
        for (Identifiable<?> identifiable : network.getIdentifiables()) {
            if (identifiable instanceof VoltageLevel voltageLevel) {
                voltageLevel.removeExtension(ObservabilityArea.class);
            } else if (identifiable instanceof Injection<?> injection) {
                injection.removeExtension(InjectionObservability.class);
            } else if (identifiable instanceof Branch<?> branch) {
                branch.removeExtension(BranchObservability.class);
            }
        }
    }

    /**
     * Adds an {@code ObservabilityArea} to each voltage level that has a bus in an island. The area
     * stores the island number and the island status of each of these buses.
     */
    private void writeAreas(List<ObservableIsland> islands) {
        if (islands.isEmpty()) {
            return;
        }
        Map<String, Bus> busesById = network.getBusView().getBusStream()
                .collect(Collectors.toMap(Bus::getId, Function.identity()));
        Map<VoltageLevel, ObservabilityAreaAdder> adders = new LinkedHashMap<>();
        for (ObservableIsland island : islands) {
            ObservabilityArea.ObservabilityStatus status = switch (island.getStatus()) {
                case OBSERVABLE -> ObservabilityArea.ObservabilityStatus.OBSERVABLE;
                case NON_OBSERVABLE -> ObservabilityArea.ObservabilityStatus.NON_OBSERVABLE;
                case BORDER -> ObservabilityArea.ObservabilityStatus.BORDER;
            };
            for (String busId : island.getBusIds()) {
                Bus bus = busesById.get(busId);
                if (bus != null) {
                    adders.computeIfAbsent(bus.getVoltageLevel(), voltageLevel -> voltageLevel.newExtension(ObservabilityAreaAdder.class))
                            .withObservabilityAreaByBusViewBus(busId, island.getIslandNumber(), status);
                }
            }
        }
        adders.values().forEach(ObservabilityAreaAdder::add);
    }

    private <I extends Injection<I>> void writeInjection(Injection<I> injection, ElementObservability element) {
        InjectionObservabilityAdder<I> adder = injection.newExtension(InjectionObservabilityAdder.class);
        adder.withObservable(element.isObservable())
                .withStandardDeviationP(findStandardDeviation(element.getElementId(), Quantity.ACTIVE_POWER, null))
                .withRedundantP(findRedundancy(element, Quantity.ACTIVE_POWER, null))
                .withStandardDeviationQ(findStandardDeviation(element.getElementId(), Quantity.REACTIVE_POWER, null))
                .withRedundantQ(findRedundancy(element, Quantity.REACTIVE_POWER, null))
                .withStandardDeviationV(findVoltageStandardDeviation(injection, element.getElementId()))
                .withRedundantV(findRedundancy(element, Quantity.VOLTAGE, null))
                .add();
    }

    private <B extends Branch<B>> void writeBranch(Branch<B> branch, ElementObservability element) {
        BranchObservabilityAdder<B> adder = branch.newExtension(BranchObservabilityAdder.class);
        adder.withObservable(element.isObservable())
                .withStandardDeviationP1(findStandardDeviation(element.getElementId(), Quantity.ACTIVE_POWER, ThreeSides.ONE))
                .withRedundantP1(findRedundancy(element, Quantity.ACTIVE_POWER, ThreeSides.ONE))
                .withStandardDeviationP2(findStandardDeviation(element.getElementId(), Quantity.ACTIVE_POWER, ThreeSides.TWO))
                .withRedundantP2(findRedundancy(element, Quantity.ACTIVE_POWER, ThreeSides.TWO))
                .withStandardDeviationQ1(findStandardDeviation(element.getElementId(), Quantity.REACTIVE_POWER, ThreeSides.ONE))
                .withRedundantQ1(findRedundancy(element, Quantity.REACTIVE_POWER, ThreeSides.ONE))
                .withStandardDeviationQ2(findStandardDeviation(element.getElementId(), Quantity.REACTIVE_POWER, ThreeSides.TWO))
                .withRedundantQ2(findRedundancy(element, Quantity.REACTIVE_POWER, ThreeSides.TWO))
                .add();
    }

    /**
     * The standard deviation of the voltage accuracy of the injection, or of its bus view bus when
     * the injection has none. NaN when neither exists.
     */
    private double findVoltageStandardDeviation(Injection<?> injection, String elementId) {
        double standardDeviation = findStandardDeviation(elementId, Quantity.VOLTAGE, null);
        if (Double.isNaN(standardDeviation)) {
            Bus bus = injection.getTerminal().getBusView().getBus();
            if (bus != null) {
                return findStandardDeviation(bus.getId(), Quantity.VOLTAGE, null);
            }
        }
        return standardDeviation;
    }

    /** The standard deviation of the accuracy of a quantity, or NaN when the estimate has none. */
    private double findStandardDeviation(String elementId, Quantity quantity, ThreeSides side) {
        return accuraciesByElementId.getOrDefault(elementId, List.of()).stream()
                .filter(accuracy -> accuracy.getQuantity() == quantity && accuracy.getSide().orElse(null) == side)
                .mapToDouble(QuantityAccuracy::getStandardDeviation)
                .findFirst()
                .orElse(Double.NaN);
    }

    /**
     * The redundancy flag of a quantity, or null when the analysis did not establish it. The
     * extensions store an unknown redundancy flag as null.
     */
    private static Boolean findRedundancy(ElementObservability element, Quantity quantity, ThreeSides side) {
        return element.getRedundancies().stream()
                .filter(redundancy -> redundancy.getQuantity() == quantity && redundancy.getSide().orElse(null) == side)
                .findFirst()
                .flatMap(QuantityRedundancy::isRedundant)
                .orElse(null);
    }
}
