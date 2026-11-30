/**
 * Copyright (c) 2025, Artelys (http://www.artelys.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.data;

import com.powsybl.loadflow.validation.BalanceTypeGuesser;

import java.util.Objects;

/**
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public record GeneratorData(String generatorId,
                            double p, double q, double v,
                            double targetP, double targetQ, double targetV,
                            String regulationMode, boolean regulating,
                            double minP, double maxP, double minQ, double maxQ,
                            boolean connected, boolean mainComponent,
                            BalanceTypeGuesser guesser) {

    public GeneratorData {
        Objects.requireNonNull(generatorId);
        Objects.requireNonNull(guesser);
    }

    public double expectedP() {
        if (Math.abs(p + targetP) <= guesser.getThreshold()) {
            return targetP;
        }
        return switch (guesser.getBalanceType()) {
            case NONE -> generatorId.equals(guesser.getSlack()) ? -p : targetP;
            case PROPORTIONAL_TO_GENERATION_P_MAX ->
                Math.max(Math.max(0, minP), Math.min(maxP, targetP + maxP * guesser.getKMax()));
            case PROPORTIONAL_TO_GENERATION_P ->
                Math.max(Math.max(0, minP), Math.min(maxP, targetP + targetP * guesser.getKTarget()));
            case PROPORTIONAL_TO_GENERATION_HEADROOM ->
                Math.max(Math.max(0, minP), Math.min(maxP, targetP + (maxP - targetP) * guesser.getKHeadroom()));
        };
    }

    /**
     * Create a placeholder for a missing element, e.g. when comparing results: doubles are NaN, booleans false,
     * objects null (no balancing for the expected active power).
     */
    public static GeneratorData createEmpty(String generatorId) {
        return new GeneratorData(generatorId,
                Double.NaN, Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, Double.NaN,
                null, false,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                false, false,
                BalanceTypeGuesser.NO_BALANCING_GUESSER
        );
    }
}
