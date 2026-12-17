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
import com.powsybl.contingency.violations.LimitViolationHelper;
import com.powsybl.iidm.network.Network;
import com.powsybl.security.PostContingencyComputationStatus;
import com.powsybl.security.SecurityAnalysisResult;
import com.powsybl.security.results.PostContingencyResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Selects contingencies that require a second pass analysis.
 * <p>
 * By default, a contingency requires a second pass if it diverged or changed a phase tap changer.
 * Additionally, the user can force specific contingencies to be sent to the second pass
 * by providing their ids or names via {@code forcedSecondPassContingencies}.
 *
 * @author Riad Benradi {@literal <riad.benradi_externe at rte-france.com>}
 */
public class TwoPassContingencySelector {

    private static final Logger LOGGER = LoggerFactory.getLogger(TwoPassContingencySelector.class);

    private static final int DEFAULT_MAX_ACCEPTABLE_DURATION = 300; // 5 minutes in seconds
    private static final List<Double> DEFAULT_VOLTAGE_LEVELS = List.of(225.0, 400.0);

    private final Network network;

    public TwoPassContingencySelector(Network network) {
        this.network = Objects.requireNonNull(network);
    }

    /**
     * Determines whether a post-contingency result requires a second pass analysis.
     * Default criteria: divergence, changed phase tap changer, or limit violations
     * (acceptable duration < 5 min and nominal voltage 225 kV or 400 kV).
     *
     * @param result the post-contingency result from the first pass
     * @return true if the contingency should be re-analyzed in the second pass
     */
    public boolean requiresSecondPass(PostContingencyResult result) {
        PostContingencyComputationStatus status = result.getStatus();
        boolean diverged = status != PostContingencyComputationStatus.CONVERGED && status != PostContingencyComputationStatus.NO_IMPACT;
        boolean hasChangedPhaseTapChanger = !result.getChangedPhaseTapChangers().isEmpty();
        boolean hasLimitViolations = hasRelevantLimitViolations(result);
        if (hasChangedPhaseTapChanger) {
            LOGGER.debug("Contingency {} has changed phase tap changer (status: {}), scheduling second pass analysis", result.getContingency().getId(), status);
        }
        if (diverged) {
            LOGGER.debug("Contingency {} did not converge (status: {}), scheduling second pass analysis", result.getContingency().getId(), status);
        }
        if (hasLimitViolations) {
            LOGGER.debug("Contingency {} has relevant limit violations, scheduling second pass analysis", result.getContingency().getId());
        }
        return hasChangedPhaseTapChanger || diverged || hasLimitViolations;
    }

    /**
     * Checks if the post-contingency result has limit violations with acceptable duration
     * below 5 minutes and on equipment with nominal voltage of 225 kV or 400 kV.
     */
    private boolean hasRelevantLimitViolations(PostContingencyResult result) {
        return result.getLimitViolationsResult().getLimitViolations().stream()
            .anyMatch(this::isRelevantLimitViolation);
    }

    private boolean isRelevantLimitViolation(LimitViolation violation) {
        if (violation.getAcceptableDuration() >= DEFAULT_MAX_ACCEPTABLE_DURATION) {
            return false;
        }
        double nominalV = LimitViolationHelper.getNominalVoltage(violation, network);
        return DEFAULT_VOLTAGE_LEVELS.contains(nominalV);
    }

    /**
     * Selects contingencies eligible for the second pass analysis based on automatic criteria
     * and user-forced contingencies.
     *
     * @param firstPassResult the result of the first pass analysis
     * @param allContingencies all contingencies that were analyzed in the first pass
     * @param forcedSecondPassContingencies list of contingency ids or names forced to second pass by the user
     * @return the list of contingencies to re-analyze in the second pass
     */
    public List<Contingency> selectForSecondPass(SecurityAnalysisResult firstPassResult,
                                                  List<Contingency> allContingencies,
                                                  List<String> forcedSecondPassContingencies) {
        Map<String, Contingency> contingencyById = allContingencies.stream()
            .collect(Collectors.toMap(Contingency::getId, Function.identity()));

        Set<String> forced = new HashSet<>(forcedSecondPassContingencies);

        return firstPassResult.getPostContingencyResults().stream()
            .filter(r -> requiresSecondPass(r)
                || forced.contains(r.getContingency().getId())
                || r.getContingency().getName().filter(forced::contains).isPresent())
            .map(r -> contingencyById.get(r.getContingency().getId()))
            .filter(Objects::nonNull)
            .collect(Collectors.toList());
    }
}
