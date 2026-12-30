/**
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.test;

import com.powsybl.commons.datasource.GenericReadOnlyDataSource;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.StaticVarCompensator;
import com.powsybl.iidm.network.regulation.RegulationMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static com.powsybl.cgmes.conversion.test.ConversionUtil.readCgmesResources;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Luma Zamarreño {@literal <zamarrenolm at aia.es>}
 * @author José Antonio Marqués {@literal <marquesja at aia.es>}
 */
class StaticVarCompensatorTest {

    private static final String DIR = "/issues/static-var-compensator/";

    @Test
    void staticVarCompensatorControlTest() {
        Network network = readCgmesResources(DIR, "staticVarCompensator_EQ.xml", "staticVarCompensator_SSH.xml");
        assertEquals(7, network.getStaticVarCompensatorCount());

        StaticVarCompensator svc = network.getStaticVarCompensator("StaticVarCompensator");
        assertExpectedControl(svc, RegulationMode.VOLTAGE, Double.NaN, Double.NaN, false);

        svc = network.getStaticVarCompensator("StaticVarCompensator-voltageSetPoint");
        assertExpectedControl(svc, RegulationMode.VOLTAGE, 405.0, Double.NaN, false);

        svc = network.getStaticVarCompensator("StaticVarCompensator-voltage-svcControlMode");
        assertExpectedControl(svc, RegulationMode.VOLTAGE, Double.NaN, Double.NaN, false);

        svc = network.getStaticVarCompensator("StaticVarCompensator-voltageSetPoint-svcControlMode");
        assertExpectedControl(svc, RegulationMode.VOLTAGE, 405.0, Double.NaN, false);

        svc = network.getStaticVarCompensator("StaticVarCompensator-voltageSetPoint-svcControlMode-on");
        assertExpectedControl(svc, RegulationMode.VOLTAGE, 405.0, 10.0, true);

        svc = network.getStaticVarCompensator("StaticVarCompensator-reactivePower-svcControlMode");
        assertExpectedControl(svc, RegulationMode.REACTIVE_POWER, Double.NaN, Double.NaN, false);

        svc = network.getStaticVarCompensator("StaticVarCompensator-reactivePower-svcControlMode-on");
        assertExpectedControl(svc, RegulationMode.REACTIVE_POWER, Double.NaN, 10.0, true);
    }

    @Test
    void staticVarCompensatorSlopeCgmesRoundTripTest(@TempDir Path tmpDir) throws IOException {
        String svcId = "StaticVarCompensator-slope";
        double expectedSlope = 0.01;
        Network network = readCgmesResources(DIR, "staticVarCompensator_slope_roundtrip_EQ.xml");
        StaticVarCompensator svc = network.getStaticVarCompensator(svcId);
        assertEquals(expectedSlope, svc.getVoltageRegulation().getSlope(), 1e-7);

        String basename = "svc-slope-roundtrip";
        network.write("CGMES", null, tmpDir.resolve(basename));

        Network reimported = Network.read(new GenericReadOnlyDataSource(tmpDir, basename));
        StaticVarCompensator reimportedSvc = reimported.getStaticVarCompensator(svcId);
        assertNotNull(reimportedSvc);
        assertEquals(expectedSlope, reimportedSvc.getVoltageRegulation().getSlope(), 1e-7);
    }

    private static void assertExpectedControl(StaticVarCompensator staticVarCompensator, RegulationMode defaultRegulationMode,
                                              double defaultTargetV, double defaultTargetQ, boolean regulating) {
        assertNotNull(staticVarCompensator);
        assertNotNull(staticVarCompensator.getRegulatingTerminal());
        double tol = 0.0000001;
        assertEquals(defaultTargetV, staticVarCompensator.getRegulatingTargetV(), tol);
        assertEquals(defaultTargetQ, staticVarCompensator.getRegulatingTargetQ(), tol);
        assertEquals(defaultRegulationMode, staticVarCompensator.getVoltageRegulation().getMode());
        assertEquals(regulating, staticVarCompensator.getVoltageRegulation().isRegulating());
    }
}
