/**
 * Copyright (c) 2025, Artelys (http://www.artelys.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.loadflow.validation.data;

import com.powsybl.iidm.network.regulation.RegulationMode;

import java.util.Objects;

/**
 * Data used to validate a static VAR compensator.
 *
 * @param svcId                 the static VAR compensator id
 * @param p                     active power at the compensator terminal, in load sign convention
 * @param q                     reactive power at the compensator terminal, in load sign convention
 * @param vControlled           voltage of the regulated bus (the compensator bus if there is no remote regulation)
 * @param vController           voltage of the bus the compensator is connected to, NaN if disconnected
 * @param nominalVcontroller    nominal voltage of the voltage level of the compensator
 * @param reactivePowerSetpoint reactive power target
 * @param voltageSetpoint       voltage target
 * @param regulationMode        voltage regulation mode ({@code REACTIVE_POWER} if the compensator has no voltage regulation)
 * @param regulating            whether the regulation is on
 * @param bMin                  minimum susceptance
 * @param bMax                  maximum susceptance
 * @param connected             whether the compensator is connected
 * @param mainComponent         whether the compensator is in the main connected component
 *
 * @author Damien Jeandemange {@literal <damien.jeandemange at artelys.com>}
 */
public record SvcData(String svcId,
                      double p, double q,
                      double vControlled, double vController,
                      double nominalVcontroller,
                      double reactivePowerSetpoint, double voltageSetpoint,
                      RegulationMode regulationMode, boolean regulating,
                      double bMin, double bMax,
                      boolean connected, boolean mainComponent) {
    public SvcData {
        Objects.requireNonNull(svcId);
    }

    /**
     * Create a placeholder for a missing element, e.g. when comparing results: doubles are NaN, booleans false,
     * objects null.
     */
    public static SvcData createEmpty(String svcId) {
        return new SvcData(svcId,
                Double.NaN, Double.NaN,
                Double.NaN, Double.NaN,
                Double.NaN,
                Double.NaN, Double.NaN,
                null, false,
                Double.NaN, Double.NaN,
                false, false
        );
    }
}
