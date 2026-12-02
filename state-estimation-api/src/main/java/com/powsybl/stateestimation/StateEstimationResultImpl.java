/**
 * Copyright (c) 2026, Elia Group (https://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.stateestimation;

import com.powsybl.commons.extensions.AbstractExtendable;
import com.powsybl.iidm.network.ThreeSides;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable {@link StateEstimationResult}. Every collection passed in is copied.
 *
 * @author Šime Pavlić {@literal <sime.pavlic at kickstage.com>}
 */
public class StateEstimationResultImpl extends AbstractExtendable<StateEstimationResult>
        implements StateEstimationResult {

    private final String variantId;
    private final Status status;
    private final List<ComponentResult> componentResults;
    private final List<BusResult> busResults;
    private final List<BranchResult> branchResults;
    private final List<ThreeWindingsTransformerResult> threeWindingsTransformerResults;
    private final List<InjectionResult> injectionResults;
    private final List<MeasurementResult> measurementResults;
    private final List<QuantityAccuracy> quantityAccuracies;

    /**
     * Records the outcome of an estimation. The overall status follows from the component results.
     *
     * @param variantId the variant the estimation ran against
     * @param componentResults one entry per synchronous component
     * @param busResults the estimated state, one entry per bus
     * @param branchResults the flows that follow from the estimated state, one entry per branch
     * @param threeWindingsTransformerResults the flows, one entry per three-winding transformer
     * @param injectionResults the injections that follow from the estimated state
     * @param measurementResults one entry per measurement the estimation consumed
     * @param quantityAccuracies one entry per quantity the estimation reported an accuracy for
     */
    public StateEstimationResultImpl(String variantId,
                                     List<ComponentResult> componentResults, List<BusResult> busResults,
                                     List<BranchResult> branchResults,
                                     List<ThreeWindingsTransformerResult> threeWindingsTransformerResults,
                                     List<InjectionResult> injectionResults,
                                     List<MeasurementResult> measurementResults,
                                     List<QuantityAccuracy> quantityAccuracies) {
        this.variantId = Objects.requireNonNull(variantId);
        this.componentResults = List.copyOf(Objects.requireNonNull(componentResults));
        this.busResults = List.copyOf(Objects.requireNonNull(busResults));
        this.branchResults = List.copyOf(Objects.requireNonNull(branchResults));
        this.threeWindingsTransformerResults = List.copyOf(Objects.requireNonNull(threeWindingsTransformerResults));
        this.injectionResults = List.copyOf(Objects.requireNonNull(injectionResults));
        this.measurementResults = List.copyOf(Objects.requireNonNull(measurementResults));
        this.quantityAccuracies = List.copyOf(Objects.requireNonNull(quantityAccuracies));
        this.status = computeStatus(this.componentResults);
    }

    private static Status computeStatus(List<ComponentResult> componentResults) {
        long estimated = componentResults.stream()
                .filter(c -> c.getStatus() == ComponentResult.Status.ESTIMATED)
                .count();
        if (estimated == 0) {
            return Status.FAILED;
        }
        return estimated == componentResults.size() ? Status.FULLY_ESTIMATED : Status.PARTIALLY_ESTIMATED;
    }

    /**
     * An estimation that produced nothing.
     *
     * @param variantId the variant the estimation ran against
     * @return a failed estimation, holding no component, bus, branch or measurement results
     */
    public static StateEstimationResultImpl failed(String variantId) {
        return new StateEstimationResultImpl(variantId, List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of());
    }

    @Override
    public String getVariantId() {
        return variantId;
    }

    @Override
    public Status getStatus() {
        return status;
    }

    @Override
    public List<ComponentResult> getComponentResults() {
        return componentResults;
    }

    @Override
    public List<BusResult> getBusResults() {
        return busResults;
    }

    @Override
    public List<BranchResult> getBranchResults() {
        return branchResults;
    }

    @Override
    public List<ThreeWindingsTransformerResult> getThreeWindingsTransformerResults() {
        return threeWindingsTransformerResults;
    }

    @Override
    public List<InjectionResult> getInjectionResults() {
        return injectionResults;
    }

    @Override
    public List<MeasurementResult> getMeasurementResults() {
        return measurementResults;
    }

    @Override
    public List<QuantityAccuracy> getQuantityAccuracies() {
        return quantityAccuracies;
    }

    /** Immutable {@link QuantityAccuracy}. */
    public static class QuantityAccuracyImpl implements QuantityAccuracy {

        private final String elementId;
        private final Quantity quantity;
        private final ThreeSides side;
        private final double standardDeviation;

        /**
         * {@code side} is null for a bus or an injection.
         *
         * @param elementId the identifier of the bus, injection or branch
         * @param quantity the estimated quantity
         * @param side the branch side, or null for a bus or an injection
         * @param standardDeviation the standard deviation of the estimate, in MW, MVar or kV
         * @throws IllegalArgumentException if a voltage is given a branch side
         */
        public QuantityAccuracyImpl(String elementId, Quantity quantity, ThreeSides side, double standardDeviation) {
            this.elementId = Objects.requireNonNull(elementId);
            this.quantity = Objects.requireNonNull(quantity);
            this.side = checkSide(quantity, side);
            this.standardDeviation = standardDeviation;
        }

        @Override
        public String getElementId() {
            return elementId;
        }

        @Override
        public Quantity getQuantity() {
            return quantity;
        }

        @Override
        public Optional<ThreeSides> getSide() {
            return Optional.ofNullable(side);
        }

        @Override
        public double getStandardDeviation() {
            return standardDeviation;
        }

        /** Voltage belongs to a bus, and {@code BranchObservability} carries no voltage quality. */
        private static ThreeSides checkSide(Quantity quantity, ThreeSides side) {
            if (quantity == Quantity.VOLTAGE && side != null) {
                throw new IllegalArgumentException("A voltage carries no branch side, was given " + side);
            }
            return side;
        }
    }

    /** Immutable {@link ComponentResult}. */
    public static class ComponentResultImpl implements ComponentResult {

        private final Status status;
        private final String statusText;
        private final int iterationCount;
        private final List<String> referenceBusIds;
        private final double objectiveFunctionValue;

        /**
         * {@code statusText} may be null and is read as empty; nothing else may.
         *
         * @param status the outcome being recorded
         * @param statusText implementation-defined text explaining the status, or null for none
         * @param iterationCount how many iterations the estimation took on this component
         * @param referenceBusId the identifier of the bus whose voltage angle was held fixed
         * @param objectiveFunctionValue the weighted sum of squared residuals at the solution
         */
        public ComponentResultImpl(Status status, String statusText, int iterationCount,
                                   String referenceBusId, double objectiveFunctionValue) {
            this(status, statusText, iterationCount, List.of(referenceBusId), objectiveFunctionValue);
        }

        /**
         * {@code statusText} may be null and is read as empty; nothing else may.
         *
         * @param status the outcome being recorded
         * @param statusText implementation-defined text explaining the status, or null for none
         * @param iterationCount how many iterations the estimation took on this component
         * @param referenceBusIds the identifiers of the buses whose voltage angles were held fixed, the one identifying the component first
         * @param objectiveFunctionValue the weighted sum of squared residuals at the solution
         * @throws IllegalArgumentException if {@code referenceBusIds} is empty
         */
        public ComponentResultImpl(Status status, String statusText, int iterationCount,
                                   List<String> referenceBusIds, double objectiveFunctionValue) {
            this.status = Objects.requireNonNull(status);
            this.statusText = Objects.requireNonNullElse(statusText, "");
            this.iterationCount = iterationCount;
            this.referenceBusIds = List.copyOf(Objects.requireNonNull(referenceBusIds));
            if (this.referenceBusIds.isEmpty()) {
                throw new IllegalArgumentException("A component has at least one reference bus");
            }
            this.objectiveFunctionValue = objectiveFunctionValue;
        }

        @Override
        public Status getStatus() {
            return status;
        }

        @Override
        public String getStatusText() {
            return statusText;
        }

        @Override
        public int getIterationCount() {
            return iterationCount;
        }

        @Override
        public String getReferenceBusId() {
            return referenceBusIds.get(0);
        }

        @Override
        public List<String> getReferenceBusIds() {
            return referenceBusIds;
        }

        @Override
        public double getObjectiveFunctionValue() {
            return objectiveFunctionValue;
        }

    }

    /** Immutable {@link BusResult}. */
    public static class BusResultImpl implements BusResult {

        private final String busId;
        private final String voltageLevelId;
        private final double v;
        private final double angle;
        private final double p;
        private final double q;

        /**
         * {@code v} is in kV and {@code angle} in degrees. The powers are left at {@code NaN}.
         *
         * @param busId the identifier of the bus
         * @param voltageLevelId the identifier of the voltage level holding the bus
         * @param v the voltage magnitude, in kV
         * @param angle the voltage angle, in degrees
         */
        public BusResultImpl(String busId, String voltageLevelId, double v, double angle) {
            this(busId, voltageLevelId, v, angle, Double.NaN, Double.NaN);
        }

        /**
         * {@code v} is in kV, {@code angle} in degrees, {@code p} in MW and {@code q} in MVar.
         *
         * @param busId the identifier of the bus
         * @param voltageLevelId the identifier of the voltage level holding the bus
         * @param v the voltage magnitude, in kV
         * @param angle the voltage angle, in degrees
         * @param p the active power the equipment connected to the bus consumes, in MW
         * @param q the reactive power the equipment connected to the bus consumes, in MVar
         */
        public BusResultImpl(String busId, String voltageLevelId, double v, double angle, double p, double q) {
            this.busId = Objects.requireNonNull(busId);
            this.voltageLevelId = Objects.requireNonNull(voltageLevelId);
            this.v = v;
            this.angle = angle;
            this.p = p;
            this.q = q;
        }

        @Override
        public String getBusId() {
            return busId;
        }

        @Override
        public String getVoltageLevelId() {
            return voltageLevelId;
        }

        @Override
        public double getV() {
            return v;
        }

        @Override
        public double getAngle() {
            return angle;
        }

        @Override
        public double getP() {
            return p;
        }

        @Override
        public double getQ() {
            return q;
        }
    }

    /** Immutable {@link ThreeWindingsTransformerResult}. */
    public static class ThreeWindingsTransformerResultImpl implements ThreeWindingsTransformerResult {

        private final String threeWindingsTransformerId;
        private final double p1;
        private final double q1;
        private final double i1;
        private final double p2;
        private final double q2;
        private final double i2;
        private final double p3;
        private final double q3;
        private final double i3;

        /**
         * Powers are in MW and MVar, currents in A, each positive when flowing from the bus into
         * the leg. A current of {@code NaN} means the implementation does not produce one.
         *
         * @param threeWindingsTransformerId the identifier of the transformer
         * @param p1 the active power at leg 1, in MW
         * @param q1 the reactive power at leg 1, in MVar
         * @param i1 the current magnitude at leg 1, in A
         * @param p2 the active power at leg 2, in MW
         * @param q2 the reactive power at leg 2, in MVar
         * @param i2 the current magnitude at leg 2, in A
         * @param p3 the active power at leg 3, in MW
         * @param q3 the reactive power at leg 3, in MVar
         * @param i3 the current magnitude at leg 3, in A
         */
        public ThreeWindingsTransformerResultImpl(String threeWindingsTransformerId,
                                                  double p1, double q1, double i1,
                                                  double p2, double q2, double i2,
                                                  double p3, double q3, double i3) {
            this.threeWindingsTransformerId = Objects.requireNonNull(threeWindingsTransformerId);
            this.p1 = p1;
            this.q1 = q1;
            this.i1 = i1;
            this.p2 = p2;
            this.q2 = q2;
            this.i2 = i2;
            this.p3 = p3;
            this.q3 = q3;
            this.i3 = i3;
        }

        /** The flows at the three legs, with no current magnitudes. */
        public ThreeWindingsTransformerResultImpl(String threeWindingsTransformerId,
                                                  double p1, double q1, double p2, double q2,
                                                  double p3, double q3) {
            this(threeWindingsTransformerId, p1, q1, Double.NaN, p2, q2, Double.NaN, p3, q3, Double.NaN);
        }

        @Override
        public String getThreeWindingsTransformerId() {
            return threeWindingsTransformerId;
        }

        @Override
        public double getP1() {
            return p1;
        }

        @Override
        public double getQ1() {
            return q1;
        }

        @Override
        public double getI1() {
            return i1;
        }

        @Override
        public double getP2() {
            return p2;
        }

        @Override
        public double getQ2() {
            return q2;
        }

        @Override
        public double getI2() {
            return i2;
        }

        @Override
        public double getP3() {
            return p3;
        }

        @Override
        public double getQ3() {
            return q3;
        }

        @Override
        public double getI3() {
            return i3;
        }
    }

    /** Immutable {@link InjectionResult}. */
    public static class InjectionResultImpl implements InjectionResult {

        private final String injectionId;
        private final double p;
        private final double q;
        private final double i;

        /**
         * Powers are in MW and MVar, the current in A, each positive when flowing from the bus
         * into the device. A current of {@code NaN} means the implementation does not produce one.
         *
         * @param injectionId the identifier of the injection
         * @param p the active power, in MW
         * @param q the reactive power, in MVar
         * @param i the current magnitude, in A
         */
        public InjectionResultImpl(String injectionId, double p, double q, double i) {
            this.injectionId = Objects.requireNonNull(injectionId);
            this.p = p;
            this.q = q;
            this.i = i;
        }

        /** The flow at the terminal, with no current magnitude. */
        public InjectionResultImpl(String injectionId, double p, double q) {
            this(injectionId, p, q, Double.NaN);
        }

        @Override
        public String getInjectionId() {
            return injectionId;
        }

        @Override
        public double getP() {
            return p;
        }

        @Override
        public double getQ() {
            return q;
        }

        @Override
        public double getI() {
            return i;
        }
    }

    /** Immutable {@link BranchResult}. */
    public static class BranchResultImpl implements BranchResult {

        private final String branchId;
        private final double p1;
        private final double q1;
        private final double i1;
        private final double p2;
        private final double q2;
        private final double i2;

        /**
         * Powers are in MW and MVar, currents in A, each positive when flowing from the bus into
         * the branch at that side. A current of {@code NaN} means the implementation does not
         * produce one.
         *
         * @param branchId the identifier of the branch
         * @param p1 the active power at side 1, in MW
         * @param q1 the reactive power at side 1, in MVar
         * @param i1 the current magnitude at side 1, in A
         * @param p2 the active power at side 2, in MW
         * @param q2 the reactive power at side 2, in MVar
         * @param i2 the current magnitude at side 2, in A
         */
        public BranchResultImpl(String branchId, double p1, double q1, double i1,
                                double p2, double q2, double i2) {
            this.branchId = Objects.requireNonNull(branchId);
            this.p1 = p1;
            this.q1 = q1;
            this.i1 = i1;
            this.p2 = p2;
            this.q2 = q2;
            this.i2 = i2;
        }

        /** The flows at the two ends, with no current magnitudes. */
        public BranchResultImpl(String branchId, double p1, double q1, double p2, double q2) {
            this(branchId, p1, q1, Double.NaN, p2, q2, Double.NaN);
        }

        @Override
        public String getBranchId() {
            return branchId;
        }

        @Override
        public double getP1() {
            return p1;
        }

        @Override
        public double getQ1() {
            return q1;
        }

        @Override
        public double getI1() {
            return i1;
        }

        @Override
        public double getP2() {
            return p2;
        }

        @Override
        public double getQ2() {
            return q2;
        }

        @Override
        public double getI2() {
            return i2;
        }
    }

    /**
     * Immutable {@link MeasurementResult}. The residual is computed from the measured and estimated
     * values.
     */
    public static class MeasurementResultImpl implements MeasurementResult {

        private final String measurementId;
        private final double measuredValue;
        private final double estimatedValue;
        private final double normalizedResidual;
        private final boolean residualAboveThreshold;

        /**
         * Values are in the unit the measurement was given in.
         *
         * @param measurementId the identifier of the IIDM measurement
         * @param measuredValue the value the meter reported
         * @param estimatedValue what a meter in this position would read in the estimated state
         * @param normalizedResidual the residual divided by its own standard deviation
         * @param residualAboveThreshold whether the absolute normalized residual exceeded the threshold
         */
        public MeasurementResultImpl(String measurementId, double measuredValue, double estimatedValue,
                                     double normalizedResidual, boolean residualAboveThreshold) {
            this.measurementId = Objects.requireNonNull(measurementId);
            this.measuredValue = measuredValue;
            this.estimatedValue = estimatedValue;
            this.normalizedResidual = normalizedResidual;
            this.residualAboveThreshold = residualAboveThreshold;
        }

        @Override
        public String getMeasurementId() {
            return measurementId;
        }

        @Override
        public double getMeasuredValue() {
            return measuredValue;
        }

        @Override
        public double getEstimatedValue() {
            return estimatedValue;
        }

        @Override
        public double getResidual() {
            return measuredValue - estimatedValue;
        }

        @Override
        public double getNormalizedResidual() {
            return normalizedResidual;
        }

        @Override
        public boolean isResidualAboveThreshold() {
            return residualAboveThreshold;
        }
    }

}
