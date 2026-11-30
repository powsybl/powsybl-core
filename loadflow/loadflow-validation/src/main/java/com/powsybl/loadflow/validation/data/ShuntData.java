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
 * Data used to validate a linear shunt compensator.
 *
 * @param shuntId             the shunt compensator id
 * @param p                   active power at the shunt terminal
 * @param q                   reactive power at the shunt terminal
 * @param currentSectionCount number of sections in service
 * @param maximumSectionCount maximum number of sections
 * @param bPerSection         susceptance per section
 * @param qMax                reactive power with all sections in service, at nominal voltage
 * @param v                   voltage of the bus the shunt is connected to, NaN if disconnected
 * @param connected           whether the shunt is connected
 * @param nominalV            nominal voltage of the voltage level of the shunt
 * @param mainComponent       whether the shunt is in the main connected component
 *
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

    /**
     * Reactive power expected from the sections in service: {@code -bPerSection * currentSectionCount * v²}.
     */
    public double expectedQ() {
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
