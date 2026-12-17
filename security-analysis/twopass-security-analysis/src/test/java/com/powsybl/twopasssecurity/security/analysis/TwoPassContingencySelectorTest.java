/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.twopasssecurity.security.analysis;

import com.powsybl.contingency.Contingency;
import com.powsybl.contingency.violations.LimitViolation;
import com.powsybl.contingency.violations.LimitViolationType;
import com.powsybl.iidm.network.*;
import com.powsybl.security.LimitViolationsResult;
import com.powsybl.security.PostContingencyComputationStatus;
import com.powsybl.security.SecurityAnalysisResult;
import com.powsybl.security.results.ChangedPhaseTapChanger;
import com.powsybl.security.results.ConnectivityResult;
import com.powsybl.security.results.NetworkResult;
import com.powsybl.security.results.PostContingencyResult;
import com.powsybl.security.results.PreContingencyResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Riad Benradi {@literal <riad.benradi_externe at rte-france.com>}
 */
class TwoPassContingencySelectorTest {

    private TwoPassContingencySelector selector;
    private Network network;

    @BeforeEach
    void setUp() {
        network = mock(Network.class);
        selector = new TwoPassContingencySelector(network);
    }

    @Test
    void testRequiresSecondPassWhenDiverged() {
        PostContingencyResult result = createResult(new Contingency("c1"), PostContingencyComputationStatus.FAILED);
        assertTrue(selector.requiresSecondPass(result));
    }

    @Test
    void testRequiresSecondPassWhenConverged() {
        PostContingencyResult result = createResult(new Contingency("c1"), PostContingencyComputationStatus.CONVERGED);
        assertFalse(selector.requiresSecondPass(result));
    }

    @Test
    void testRequiresSecondPassWhenNoImpact() {
        PostContingencyResult result = createResult(new Contingency("c1"), PostContingencyComputationStatus.NO_IMPACT);
        assertFalse(selector.requiresSecondPass(result));
    }

    @Test
    void testRequiresSecondPassWhenChangedPhaseTapChanger() {
        List<ChangedPhaseTapChanger> changedPtc = Collections.singletonList(
                new ChangedPhaseTapChanger("transformer1", ThreeSides.ONE, 1, 2));
        PostContingencyResult result = new PostContingencyResult(
                new Contingency("c1"), PostContingencyComputationStatus.CONVERGED,
                new LimitViolationsResult(Collections.emptyList()),
                NetworkResult.empty(), ConnectivityResult.empty(), Double.NaN, changedPtc);
        assertTrue(selector.requiresSecondPass(result));
    }

    @Test
    void testRequiresSecondPassWithLimitViolationBelow5MinAt225kV() {
        LimitViolation violation = new LimitViolation("line1", LimitViolationType.CURRENT,
                "limit", 200, 1000.0, 1.0, 1100.0, TwoSides.ONE);
        mockNetworkForViolation("line1", 225.0);

        PostContingencyResult result = createResultWithViolations(new Contingency("c1"),
                PostContingencyComputationStatus.CONVERGED, Collections.singletonList(violation));
        assertTrue(selector.requiresSecondPass(result));
    }

    @Test
    void testRequiresSecondPassWithLimitViolationBelow5MinAt400kV() {
        LimitViolation violation = new LimitViolation("line2", LimitViolationType.CURRENT,
                "limit", 100, 2000.0, 1.0, 2200.0, TwoSides.ONE);
        mockNetworkForViolation("line2", 400.0);

        PostContingencyResult result = createResultWithViolations(new Contingency("c1"),
                PostContingencyComputationStatus.CONVERGED, Collections.singletonList(violation));
        assertTrue(selector.requiresSecondPass(result));
    }

    @Test
    void testDoesNotRequireSecondPassWithLimitViolationAbove5Min() {
        LimitViolation violation = new LimitViolation("line1", LimitViolationType.CURRENT,
                "limit", 600, 1000.0, 1.0, 1100.0, TwoSides.ONE);
        mockNetworkForViolation("line1", 225.0);

        PostContingencyResult result = createResultWithViolations(new Contingency("c1"),
                PostContingencyComputationStatus.CONVERGED, Collections.singletonList(violation));
        assertFalse(selector.requiresSecondPass(result));
    }

    @Test
    void testDoesNotRequireSecondPassWithLimitViolationAtLowVoltage() {
        LimitViolation violation = new LimitViolation("line1", LimitViolationType.CURRENT,
                "limit", 200, 1000.0, 1.0, 1100.0, TwoSides.ONE);
        mockNetworkForViolation("line1", 90.0);

        PostContingencyResult result = createResultWithViolations(new Contingency("c1"),
                PostContingencyComputationStatus.CONVERGED, Collections.singletonList(violation));
        assertFalse(selector.requiresSecondPass(result));
    }

    @Test
    void testSelectForSecondPassWithAutomaticCriteria() {
        Contingency c1 = new Contingency("c1");
        Contingency c2 = new Contingency("c2");
        List<Contingency> all = Arrays.asList(c1, c2);

        PostContingencyResult r1 = createResult(c1, PostContingencyComputationStatus.FAILED);
        PostContingencyResult r2 = createResult(c2, PostContingencyComputationStatus.CONVERGED);
        SecurityAnalysisResult saResult = new SecurityAnalysisResult(
                new PreContingencyResult(), Arrays.asList(r1, r2), Collections.emptyList());

        List<Contingency> selected = selector.selectForSecondPass(saResult, all, Collections.emptyList());
        assertEquals(1, selected.size());
        assertEquals("c1", selected.get(0).getId());
    }

    @Test
    void testSelectForSecondPassWithForcedById() {
        Contingency c1 = new Contingency("c1");
        Contingency c2 = new Contingency("c2");
        List<Contingency> all = Arrays.asList(c1, c2);

        PostContingencyResult r1 = createResult(c1, PostContingencyComputationStatus.CONVERGED);
        PostContingencyResult r2 = createResult(c2, PostContingencyComputationStatus.CONVERGED);
        SecurityAnalysisResult saResult = new SecurityAnalysisResult(
                new PreContingencyResult(), Arrays.asList(r1, r2), Collections.emptyList());

        List<Contingency> selected = selector.selectForSecondPass(saResult, all, Collections.singletonList("c2"));
        assertEquals(1, selected.size());
        assertEquals("c2", selected.get(0).getId());
    }

    @Test
    void testSelectForSecondPassWithForcedByName() {
        Contingency c1 = new Contingency("c1", "Contingency One", Collections.emptyList());
        Contingency c2 = new Contingency("c2", "Contingency Two", Collections.emptyList());
        List<Contingency> all = Arrays.asList(c1, c2);

        PostContingencyResult r1 = createResult(c1, PostContingencyComputationStatus.CONVERGED);
        PostContingencyResult r2 = createResult(c2, PostContingencyComputationStatus.CONVERGED);
        SecurityAnalysisResult saResult = new SecurityAnalysisResult(
                new PreContingencyResult(), Arrays.asList(r1, r2), Collections.emptyList());

        List<Contingency> selected = selector.selectForSecondPass(saResult, all, Collections.singletonList("Contingency Two"));
        assertEquals(1, selected.size());
        assertEquals("c2", selected.get(0).getId());
    }

    @Test
    void testSelectForSecondPassCombinesAutomaticAndForced() {
        Contingency c1 = new Contingency("c1");
        Contingency c2 = new Contingency("c2");
        Contingency c3 = new Contingency("c3");
        List<Contingency> all = Arrays.asList(c1, c2, c3);

        PostContingencyResult r1 = createResult(c1, PostContingencyComputationStatus.FAILED);
        PostContingencyResult r2 = createResult(c2, PostContingencyComputationStatus.CONVERGED);
        PostContingencyResult r3 = createResult(c3, PostContingencyComputationStatus.CONVERGED);
        SecurityAnalysisResult saResult = new SecurityAnalysisResult(
                new PreContingencyResult(), Arrays.asList(r1, r2, r3), Collections.emptyList());

        List<Contingency> selected = selector.selectForSecondPass(saResult, all, Collections.singletonList("c3"));
        assertEquals(2, selected.size());
        assertTrue(selected.stream().anyMatch(c -> "c1".equals(c.getId())));
        assertTrue(selected.stream().anyMatch(c -> "c3".equals(c.getId())));
    }

    @Test
    void testSelectForSecondPassReturnsEmptyWhenNothingMatches() {
        Contingency c1 = new Contingency("c1");
        List<Contingency> all = Collections.singletonList(c1);

        PostContingencyResult r1 = createResult(c1, PostContingencyComputationStatus.CONVERGED);
        SecurityAnalysisResult saResult = new SecurityAnalysisResult(
                new PreContingencyResult(), Collections.singletonList(r1), Collections.emptyList());

        List<Contingency> selected = selector.selectForSecondPass(saResult, all, Collections.emptyList());
        assertTrue(selected.isEmpty());
    }

    @Test
    void testSelectForSecondPassWithLimitViolations() {
        Contingency c1 = new Contingency("c1");
        Contingency c2 = new Contingency("c2");
        List<Contingency> all = Arrays.asList(c1, c2);

        LimitViolation violation = new LimitViolation("line1", LimitViolationType.CURRENT,
                "limit", 200, 1000.0, 1.0, 1100.0, TwoSides.ONE);
        mockNetworkForViolation("line1", 400.0);

        PostContingencyResult r1 = createResultWithViolations(c1, PostContingencyComputationStatus.CONVERGED,
                Collections.singletonList(violation));
        PostContingencyResult r2 = createResult(c2, PostContingencyComputationStatus.CONVERGED);
        SecurityAnalysisResult saResult = new SecurityAnalysisResult(
                new PreContingencyResult(), Arrays.asList(r1, r2), Collections.emptyList());

        List<Contingency> selected = selector.selectForSecondPass(saResult, all, Collections.emptyList());
        assertEquals(1, selected.size());
        assertEquals("c1", selected.get(0).getId());
    }

    @SuppressWarnings("unchecked")
    private void mockNetworkForViolation(String subjectId, double nominalV) {
        Line line = mock(Line.class);
        Terminal terminal = mock(Terminal.class);
        VoltageLevel voltageLevel = mock(VoltageLevel.class);
        when(voltageLevel.getNominalV()).thenReturn(nominalV);
        when(terminal.getVoltageLevel()).thenReturn(voltageLevel);
        when(line.getTerminal(any(TwoSides.class))).thenReturn(terminal);
        doReturn(line).when(network).getIdentifiable(subjectId);
    }

    private PostContingencyResult createResult(Contingency contingency, PostContingencyComputationStatus status) {
        return new PostContingencyResult(contingency, status,
                new LimitViolationsResult(Collections.emptyList()),
                NetworkResult.empty(), ConnectivityResult.empty(), Double.NaN, Collections.emptyList());
    }

    private PostContingencyResult createResultWithViolations(Contingency contingency, PostContingencyComputationStatus status,
                                                              List<LimitViolation> violations) {
        return new PostContingencyResult(contingency, status,
                new LimitViolationsResult(violations),
                NetworkResult.empty(), ConnectivityResult.empty(), Double.NaN, Collections.emptyList());
    }
}
