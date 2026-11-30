/**
 * Copyright (c) 2025, Artelys (http://www.artelys.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.data;

import java.util.Objects;

/**
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public record ShuntData(String shuntId,
                        double p, double q,
                        int currentSectionCount, int maximumSectionCount,
                        double bPerSection,
                        double qMax,
                        double v, boolean connected,
                        double nominalV,
                        boolean mainComponent) {
    public ShuntData {
        Objects.requireNonNull(shuntId);
    }

    public double expectedQ() {
        // “q” = - bPerSection * currentSectionCount * v^2
        return -bPerSection * currentSectionCount * v * v;
    }

    /**
     * Create a placeholder for a missing element, e.g. when comparing results: doubles are NaN, booleans false,
     * objects null and section counts -1.
     */
    public static ShuntData createEmpty(String shuntId) {
        return new ShuntData(shuntId,
                Double.NaN, Double.NaN,
                -1, -1,
                Double.NaN,
                Double.NaN,
                Double.NaN, false,
                Double.NaN,
                false
                );
    }
}
