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
public record BusData(String busId,
                      double loadP, double loadQ,
                      double genP, double genQ,
                      double batP, double batQ,
                      double shuntP, double shuntQ,
                      double svcP, double svcQ,
                      double vscCSP, double vscCSQ,
                      double lineP, double lineQ,
                      double boundaryLineP, double boundaryLineQ,
                      double twtP, double twtQ,
                      double tltP, double tltQ,
                      boolean mainComponent) {
    public BusData {
        Objects.requireNonNull(busId);
    }

    public double incomingP() {
        return genP + batP + shuntP + svcP + vscCSP + lineP + boundaryLineP + twtP + tltP;
    }

    public double incomingQ() {
        return genQ + batQ + shuntQ + svcQ + vscCSQ + lineQ + boundaryLineQ + twtQ + tltQ;
    }

    /**
     * Create a placeholder for a missing element, e.g. when comparing results: doubles are NaN, booleans false,
     * objects null.
     */
    public static BusData createEmpty(String busId) {
        return new BusData(busId, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, Double.NaN, false);
    }
}
