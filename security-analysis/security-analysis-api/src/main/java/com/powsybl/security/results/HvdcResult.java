/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.security.results;

import java.util.Objects;

/**
 * Active power flowing through a HVDC line: the active power at the terminal of each of its converter stations, with
 * the same sign convention as the one of a terminal (positive when the power goes from the AC network into the
 * converter station).
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public class HvdcResult {

    private final String hvdcLineId;
    private final double p1;
    private final double p2;

    public HvdcResult(String hvdcLineId, double p1, double p2) {
        this.hvdcLineId = Objects.requireNonNull(hvdcLineId);
        this.p1 = p1;
        this.p2 = p2;
    }

    public String getHvdcLineId() {
        return hvdcLineId;
    }

    /**
     * Active power at the terminal of the converter station 1, in MW
     */
    public double getP1() {
        return p1;
    }

    /**
     * Active power at the terminal of the converter station 2, in MW
     */
    public double getP2() {
        return p2;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        HvdcResult that = (HvdcResult) o;
        return Double.compare(that.p1, p1) == 0 && Double.compare(that.p2, p2) == 0 && hvdcLineId.equals(that.hvdcLineId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(hvdcLineId, p1, p2);
    }

    @Override
    public String toString() {
        return "HvdcResult{hvdcLineId='" + hvdcLineId + "', p1=" + p1 + ", p2=" + p2 + '}';
    }
}
