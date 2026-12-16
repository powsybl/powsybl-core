/**
 * Copyright (c) 2025, Artelys (http://www.artelys.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.data;

import com.powsybl.iidm.network.TwoSides;

import java.util.Objects;

/**
 * Data used to validate the voltage regulation of a two-winding transformer with a ratio tap changer.
 *
 * @param twtId           the transformer id
 * @param rho             ratio of the current tap
 * @param rhoPreviousStep ratio of the previous tap, NaN at the lowest tap
 * @param rhoNextStep     ratio of the next tap, NaN at the highest tap
 * @param tapPosition     current tap position
 * @param lowTapPosition  lowest tap position
 * @param highTapPosition highest tap position
 * @param targetV         voltage target of the tap changer
 * @param regulatedSide   side of the regulated terminal, {@code null} if it is not a terminal of the transformer
 * @param v               voltage of the regulated bus, NaN if disconnected
 * @param connected       whether the regulated terminal is connected
 * @param mainComponent   whether the regulated terminal is in the main connected component
 *
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public record TransformerData(String twtId,
                              double rho, double rhoPreviousStep, double rhoNextStep,
                              int tapPosition, int lowTapPosition, int highTapPosition,
                              double targetV, TwoSides regulatedSide,
                              double v,
                              boolean connected, boolean mainComponent) {
    public TransformerData {
        Objects.requireNonNull(twtId);
    }

    /**
     * Create a placeholder for a missing element, e.g. when comparing results: doubles are NaN, booleans false,
     * objects null and tap positions -1.
     */
    public static TransformerData createEmpty(String twtId) {
        return new TransformerData(twtId,
                Double.NaN, Double.NaN, Double.NaN,
                -1, -1, -1,
                Double.NaN, null,
                Double.NaN,
                false, false
        );
    }

    /**
     * Deviation of the voltage from its target.
     */
    public double error() {
        return v - targetV;
    }

    /**
     * Voltage change if the tap moved to the next position, NaN at the highest tap or if the regulated side is unknown.
     */
    public double upIncrement() {
        return Double.isNaN(rhoNextStep) ? Double.NaN : evaluateVoltage(regulatedSide, v, rho, rhoNextStep) - v;
    }

    /**
     * Voltage change if the tap moved to the previous position, NaN at the lowest tap or if the regulated side is unknown.
     */
    public double downIncrement() {
        return Double.isNaN(rhoPreviousStep) ? Double.NaN : evaluateVoltage(regulatedSide, v, rho, rhoPreviousStep) - v;
    }

    /**
     *  Evaluates the voltage value for a transformation ratio different from the current ratio,
     *  assuming "nothing else changes": voltage on the other side is kept constant,
     *  voltage decrease through the impedance is kept constant (perfect transformer approximation).
     */
    private static double evaluateVoltage(TwoSides regulatedSide, double voltage, double ratio, double nextRatio) {
        if (regulatedSide == null) {
            return Double.NaN;
        }
        return switch (regulatedSide) {
            case ONE -> voltage * ratio / nextRatio;
            case TWO -> voltage * nextRatio / ratio;
        };
    }
}
