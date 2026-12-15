/**
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.test;

import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.regulation.RegulationMode;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static com.powsybl.cgmes.conversion.Conversion.PROPERTY_IS_EQUIVALENT_SHUNT;
import static com.powsybl.cgmes.conversion.Conversion.PROPERTY_NORMAL_SECTIONS;
import static com.powsybl.cgmes.conversion.test.ConversionUtil.readCgmesResources;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Luma Zamarreño {@literal <zamarrenolm at aia.es>}
 * @author José Antonio Marqués {@literal <marquesja at aia.es>}
 */
class ShuntCompensatorUpdateTest {

    private static final String DIR = "/update/shunt-compensator/";

    @Test
    void importEqTest() {
        Network network = readCgmesResources(DIR, "shuntCompensator_EQ.xml");
        assertEquals(3, network.getShuntCompensatorCount());

        assertEq(network);
    }

    @Test
    void importEqAndSshTogetherTest() {
        Network network = readCgmesResources(DIR, "shuntCompensator_EQ.xml", "shuntCompensator_SSH.xml");
        assertEquals(3, network.getShuntCompensatorCount());

        assertFirstSsh(network);
    }

    @Test
    void importEqTwoSshsAndSvTest() {
        Network network = readCgmesResources(DIR, "shuntCompensator_EQ.xml");
        assertEquals(3, network.getShuntCompensatorCount());

        assertEq(network);

        readCgmesResources(network, DIR, "shuntCompensator_SSH.xml");
        assertFirstSsh(network);

        readCgmesResources(network, DIR, "shuntCompensator_SSH_1.xml");
        assertSecondSsh(network);

        assertUnassignedFlows(network);
        assertSectionsBeforeSv(network);
        readCgmesResources(network, DIR, "shuntCompensator_SV.xml");
        assertFlowsAfterSv(network);
        assertSectionsAfterSv(network, 1, 2);
    }

    @Test
    void usePreviousValuesTest() {
        Network network = readCgmesResources(DIR, "shuntCompensator_EQ.xml", "shuntCompensator_SSH.xml", "shuntCompensator_SV.xml");
        assertEquals(3, network.getShuntCompensatorCount());
        assertFirstSsh(network);
        assertSectionsAfterSv(network, 1, 2);
        assertFlowsAfterSv(network);

        Properties properties = new Properties();
        properties.put("iidm.import.cgmes.use-previous-values-during-update", "true");
        readCgmesResources(network, properties, DIR, "../empty_SSH.xml", "../empty_SV.xml");
        assertFirstSsh(network);
        assertSectionsAfterSv(network, null, null);
        assertUnassignedFlows(network);
    }

    @Test
    void usePreviousValuesKeepsRegulationTest() {
        Network network = readCgmesResources(DIR, "shuntCompensator_EQ.xml", "shuntCompensator_SSH_1.xml");
        assertSecondSsh(network);

        // An SSH file without the shunts keeps their regulation, as it keeps their sections and target values
        Properties properties = new Properties();
        properties.put("iidm.import.cgmes.use-previous-values-during-update", "true");
        readCgmesResources(network, properties, DIR, "../empty_SSH.xml", "../empty_SV.xml");
        assertSecondSsh(network);
    }

    @Test
    void removeAllPropertiesAndAliasesTest() {
        Network network = readCgmesResources(DIR, "shuntCompensator_EQ.xml", "shuntCompensator_SSH.xml");
        assertPropertiesAndAliasesEmpty(network, false);

        Properties properties = new Properties();
        properties.put("iidm.import.cgmes.remove-properties-and-aliases-after-import", "true");
        network = readCgmesResources(properties, DIR, "shuntCompensator_EQ.xml", "shuntCompensator_SSH.xml");
        assertPropertiesAndAliasesEmpty(network, true);
    }

    private static void assertPropertiesAndAliasesEmpty(Network network, boolean expected) {
        assertEquals(expected, network.getSubstationStream().allMatch(substation -> substation.getPropertyNames().isEmpty()));
        assertTrue(network.getSubstationStream().allMatch(substation -> substation.getAliases().isEmpty()));

        assertEquals(expected, network.getShuntCompensatorStream().allMatch(shc -> shc.getPropertyNames().isEmpty()));
        assertEquals(expected, network.getShuntCompensatorStream().allMatch(shc -> shc.getAliases().isEmpty()));
    }

    private static void assertEq(Network network) {
        assertEq(network.getShuntCompensator("LinearShuntCompensator"));
        assertEq(network.getShuntCompensator("NonLinearShuntCompensator"));
        assertEq(network.getShuntCompensator("EquivalentShunt"));
    }

    private static void assertFirstSsh(Network network) {
        assertSsh(network.getShuntCompensator("LinearShuntCompensator"), 1, 405.0, 0.0, false);
        assertSsh(network.getShuntCompensator("NonLinearShuntCompensator"), 1, 405.0, 0.0, false);
        assertSsh(network.getShuntCompensator("EquivalentShunt"), 0, Double.NaN, Double.NaN, false);
    }

    private static void assertSecondSsh(Network network) {
        assertSsh(network.getShuntCompensator("LinearShuntCompensator"), 1, 407.0, 0.2, true);
        assertSsh(network.getShuntCompensator("NonLinearShuntCompensator"), 1, 406.0, 0.1, true);
        assertSsh(network.getShuntCompensator("EquivalentShunt"), 0, Double.NaN, Double.NaN, false);
    }

    private static void assertUnassignedFlows(Network network) {
        assertFlows(network, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN);
    }

    private static void assertFlowsAfterSv(Network network) {
        assertFlows(network, 0.0, 50.0, 1.0, 25.0, 2.0, -5.0);
    }

    private static void assertFlows(Network network, double linearShuntCompensatorP, double linearShuntCompensatorQ,
                                    double nonLinearShuntCompensatorP, double nonLinearShuntCompensatorQ,
                                    double equivalentShuntP, double equivalentShuntQ) {
        assertFlows(network.getShuntCompensator("LinearShuntCompensator").getTerminal(), linearShuntCompensatorP, linearShuntCompensatorQ);
        assertFlows(network.getShuntCompensator("NonLinearShuntCompensator").getTerminal(), nonLinearShuntCompensatorP, nonLinearShuntCompensatorQ);
        assertFlows(network.getShuntCompensator("EquivalentShunt").getTerminal(), equivalentShuntP, equivalentShuntQ);
    }

    private static void assertSectionsBeforeSv(Network network) {
        assertNull(network.getShuntCompensator("LinearShuntCompensator").getSolvedSectionCount());
        assertNull(network.getShuntCompensator("NonLinearShuntCompensator").getSolvedSectionCount());
        assertNull(network.getShuntCompensator("EquivalentShunt").getSolvedSectionCount());
    }

    private static void assertSectionsAfterSv(Network network, Integer linearShuntCompensatorSolvedSectionCount, Integer nonLinearShuntCompensatorSolvedSectionCount) {
        assertEquals(linearShuntCompensatorSolvedSectionCount, network.getShuntCompensator("LinearShuntCompensator").getSolvedSectionCount());
        assertEquals(nonLinearShuntCompensatorSolvedSectionCount, network.getShuntCompensator("NonLinearShuntCompensator").getSolvedSectionCount());
        assertNull(network.getShuntCompensator("EquivalentShunt").getSolvedSectionCount());
    }

    private static void assertEq(ShuntCompensator shuntCompensator) {
        assertNotNull(shuntCompensator);
        if (shuntCompensator.getVoltageRegulation() != null) {
            assertTrue(Double.isNaN(shuntCompensator.getVoltageRegulation().getTargetValue()));
            assertTrue(Double.isNaN(shuntCompensator.getVoltageRegulation().getTargetDeadband()));
        }
        assertNotNull(shuntCompensator.getRegulatingTerminal());
        assertFalse(shuntCompensator.isRegulatingWithMode(RegulationMode.VOLTAGE));

        if (!shuntCompensator.getPropertyNames().contains(PROPERTY_IS_EQUIVALENT_SHUNT)) {
            assertNotNull(shuntCompensator.getProperty(PROPERTY_NORMAL_SECTIONS));
        }

        assertEquals(0, shuntCompensator.getSectionCount());
    }

    private static void assertSsh(ShuntCompensator shuntCompensator, int sectionsCount, double targetV, double targetDeadband, boolean isRegulatingOn) {
        assertNotNull(shuntCompensator);
        double tol = 0.0000001;
        assertEquals(sectionsCount, shuntCompensator.getSectionCount());
        double targetValue = shuntCompensator.getRegulatingTargetV();
        assertEquals(targetV, targetValue, tol);
        double actualTargetDeadband = shuntCompensator.getVoltageRegulation() != null ? shuntCompensator.getVoltageRegulation().getTargetDeadband() : Double.NaN;
        assertEquals(targetDeadband, actualTargetDeadband, tol);
        assertEquals(isRegulatingOn, shuntCompensator.isRegulatingWithMode(RegulationMode.VOLTAGE));
    }

    private static void assertFlows(Terminal terminal, double p, double q) {
        double tol = 0.0000001;
        assertEquals(p, terminal.getP(), tol);
        assertEquals(q, terminal.getQ(), tol);
    }
}
