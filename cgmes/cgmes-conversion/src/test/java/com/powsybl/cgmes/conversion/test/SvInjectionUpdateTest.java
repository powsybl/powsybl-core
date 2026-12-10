/**
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.test;

import com.powsybl.iidm.network.*;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static com.powsybl.cgmes.conversion.Conversion.PROPERTY_CGMES_ORIGINAL_CLASS;
import static com.powsybl.cgmes.conversion.test.ConversionUtil.readCgmesResources;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Luma Zamarreño {@literal <zamarrenolm at aia.es>}
 * @author José Antonio Marqués {@literal <marquesja at aia.es>}
 */
class SvInjectionUpdateTest {

    private static final String DIR = "/update/sv-injection/";

    @Test
    void importEqTest() {
        Network network = readCgmesResources(DIR, "svInjection_EQ.xml");
        assertEquals(0, network.getLoadCount());
    }

    @Test
    void importTogetherTest() {
        Network network = readCgmesResources(DIR, "svInjection_EQ.xml", "svInjection_TP.xml", "svInjection_SV.xml");
        assertEquals(1, network.getLoadCount());

        assertLoad(network.getLoad("ConnectivityNode-TN-SvInjection"), -9.0, -1.2, -9.0, -1.2);
    }

    @Test
    void importSeparatelyTest() {
        Network network = readCgmesResources(DIR, "svInjection_EQ.xml");
        assertEquals(0, network.getLoadCount());

        readCgmesResources(network, DIR, "svInjection_TP.xml", "svInjection_SV.xml");
        assertEquals(1, network.getLoadCount());
        assertLoad(network.getLoad("ConnectivityNode-TN-SvInjection"), -9.0, -1.2, -9.0, -1.2);
    }

    @Test
    void importTwoSvsTest() {
        Network network = readCgmesResources(DIR, "svInjection_EQ.xml", "svInjection_TP.xml", "svInjection_SV.xml");
        assertEquals(1, network.getLoadCount());
        assertLoad(network.getLoad("ConnectivityNode-TN-SvInjection"), -9.0, -1.2, -9.0, -1.2);

        readCgmesResources(network, DIR, "svInjection_TP.xml", "svInjection_SV_1.xml");
        assertEquals(2, network.getLoadCount());
        assertLoad(network.getLoad("ConnectivityNode-TN-SvInjection"), 0.0, 0.0, -9.0, -1.2);
        assertLoad(network.getLoad("ConnectivityNode-TN-SvInjection-1"), -9.0, -1.2, -9.0, -1.2);
    }

    @Test
    void usePreviousValuesTest() {
        Network network = readCgmesResources(DIR, "svInjection_EQ.xml", "svInjection_TP.xml", "svInjection_SV.xml");
        assertEquals(1, network.getLoadCount());
        Load load = network.getLoad("ConnectivityNode-TN-SvInjection");
        assertLoad(load, -9.0, -1.2, -9.0, -1.2);

        Properties properties = new Properties();
        properties.put("iidm.import.cgmes.use-previous-values-during-update", "true");
        readCgmesResources(network, properties, DIR, "../empty_SSH.xml", "../empty_SV.xml");
        assertLoad(load, 0.0, 0.0, -9.0, -1.2);
    }

    @Test
    void removeAllPropertiesAndAliasesTest() {
        Network network = readCgmesResources(DIR, "svInjection_EQ.xml", "svInjection_TP.xml", "svInjection_SV.xml");
        assertOnlyOriginalClassPropertyAndNoAliases(network);

        Properties properties = new Properties();
        properties.put("iidm.import.cgmes.remove-properties-and-aliases-after-import", "true");
        network = readCgmesResources(properties, DIR, "svInjection_EQ.xml", "svInjection_TP.xml", "svInjection_SV.xml");
        assertPropertiesAndAliasesEmpty(network);
    }

    private static void assertOnlyOriginalClassPropertyAndNoAliases(Network network) {
        assertFalse(network.getSubstationStream().allMatch(substation -> substation.getPropertyNames().isEmpty()));
        assertTrue(network.getSubstationStream().allMatch(substation -> substation.getAliases().isEmpty()));

        assertTrue(network.getLoadStream().allMatch(load -> load.getPropertyNames().size() == 1 && load.getPropertyNames().contains(PROPERTY_CGMES_ORIGINAL_CLASS)));
        assertTrue(network.getLoadStream().allMatch(load -> load.getAliases().isEmpty()));
    }

    private static void assertPropertiesAndAliasesEmpty(Network network) {
        assertTrue(network.getSubstationStream().allMatch(substation -> substation.getPropertyNames().isEmpty()));
        assertTrue(network.getSubstationStream().allMatch(substation -> substation.getAliases().isEmpty()));

        assertTrue(network.getLoadStream().allMatch(load -> load.getPropertyNames().isEmpty()));
        assertTrue(network.getLoadStream().allMatch(load -> load.getAliases().isEmpty()));
    }

    private static void assertLoad(Load load, double expectedP0, double expectedQ0, double expectedTerminalP, double expectedTerminalQ) {
        assertNotNull(load);
        double tol = 0.0000001;
        assertSame(LoadType.FICTITIOUS, load.getLoadType());
        assertTrue(load.isFictitious());
        assertEquals(expectedP0, load.getP0(), tol);
        assertEquals(expectedQ0, load.getQ0(), tol);
        assertEquals(expectedTerminalP, load.getTerminal().getP(), tol);
        assertEquals(expectedTerminalQ, load.getTerminal().getQ(), tol);
    }
}
