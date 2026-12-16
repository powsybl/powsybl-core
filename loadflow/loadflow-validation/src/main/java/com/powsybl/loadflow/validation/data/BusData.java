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
 * Data used to validate the power balance of a bus.
 * <p>
 * Powers are the sums of the active (P) and reactive (Q) powers at the terminals of the equipment of each type connected to
 * the bus, in load sign convention.
 *
 * @param busId          the bus id
 * @param loadP          active power of the loads
 * @param loadQ          reactive power of the loads
 * @param genP           active power of the generators
 * @param genQ           reactive power of the generators
 * @param batP           active power of the batteries
 * @param batQ           reactive power of the batteries
 * @param shuntP         active power of the shunt compensators
 * @param shuntQ         reactive power of the shunt compensators
 * @param svcP           active power of the static VAR compensators
 * @param svcQ           reactive power of the static VAR compensators
 * @param vscCSP         active power of the VSC converter stations
 * @param vscCSQ         reactive power of the VSC converter stations
 * @param lineP          active power of the lines, at the bus side
 * @param lineQ          reactive power of the lines, at the bus side
 * @param boundaryLineP  active power of the boundary lines
 * @param boundaryLineQ  reactive power of the boundary lines
 * @param twtP           active power of the two-winding transformers, at the bus side
 * @param twtQ           reactive power of the two-winding transformers, at the bus side
 * @param tltP           active power of the three-winding transformers, at the bus side
 * @param tltQ           reactive power of the three-winding transformers, at the bus side
 * @param mainComponent  whether the bus is in the main connected component
 *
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

    /**
     * Active power flowing into the bus from all the equipment except the loads.
     */
    public double incomingP() {
        return genP + batP + shuntP + svcP + vscCSP + lineP + boundaryLineP + twtP + tltP;
    }

    /**
     * Reactive power flowing into the bus from all the equipment except the loads.
     */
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
