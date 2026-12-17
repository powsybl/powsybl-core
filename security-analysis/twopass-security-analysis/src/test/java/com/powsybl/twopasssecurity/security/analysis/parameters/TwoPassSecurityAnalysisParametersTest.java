/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.twopasssecurity.security.analysis.parameters;

import com.powsybl.commons.config.ModuleConfigRepository;
import com.powsybl.commons.config.PlatformConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Riad Benradi {@literal <riad.benradi_externe at rte-france.com>}
 */
class TwoPassSecurityAnalysisParametersTest {
    private TwoPassSecurityAnalysisParameters twoPassSecurityAnalysisParameters;

    @BeforeEach
    void setUp() {
        twoPassSecurityAnalysisParameters = new TwoPassSecurityAnalysisParameters();
    }

    @Test
    void testDefaultValues() {
        assertNull(twoPassSecurityAnalysisParameters.getFirstProviderName());
        assertNull(twoPassSecurityAnalysisParameters.getSecondProviderName());
    }

    @Test
    void testGetName() {
        assertEquals("twopass-security-analysis-parameters", twoPassSecurityAnalysisParameters.getName());
    }

    @Test
    void testSetGetFirstProviderName() {
        twoPassSecurityAnalysisParameters.setFirstProviderName("OpenLoadFlow");
        assertEquals("OpenLoadFlow", twoPassSecurityAnalysisParameters.getFirstProviderName());
    }

    @Test
    void testSetGetSecondProviderName() {
        twoPassSecurityAnalysisParameters.setSecondProviderName("Dynaflow");
        assertEquals("Dynaflow", twoPassSecurityAnalysisParameters.getSecondProviderName());
    }

    @Test
    void testCompleteConfiguration() {
        twoPassSecurityAnalysisParameters.setFirstProviderName("OpenLoadFlow")
                .setSecondProviderName("Dynaflow");
        assertEquals("OpenLoadFlow", twoPassSecurityAnalysisParameters.getFirstProviderName());
        assertEquals("Dynaflow", twoPassSecurityAnalysisParameters.getSecondProviderName());
    }

    @Test
    void testLoadFromConfigYml() {
        Path testConfigDir = Paths.get("src/test/resources");
        ModuleConfigRepository repository = PlatformConfig.loadModuleRepository(testConfigDir, "config");
        PlatformConfig config = new PlatformConfig(repository, testConfigDir);

        TwoPassSecurityAnalysisParameters parameters = TwoPassSecurityAnalysisParameters.load(config);

        assertEquals("LoadFlow", parameters.getFirstProviderName());
        assertEquals("DynaFlow", parameters.getSecondProviderName());
        assertEquals(List.of("contingency1", "contingency2", "contingency3"),
                parameters.getForcedSecondPassContingencies());
    }
}
