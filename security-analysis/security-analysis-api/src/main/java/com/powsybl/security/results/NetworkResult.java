/**
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.security.results;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.google.common.collect.ImmutableMap;

import java.util.*;
import java.util.function.Function;

/**
 * Provides information about the state of some elements of the network, either:
 *  - on N state
 *  - on post-contingency states
 *  - on post-corrective actions states
 *
 * @author Etienne Lesot {@literal <etienne.lesot@rte-france.com>}
 */
public class NetworkResult {

    private final Map<String, BranchResult> branchResults;

    private final Map<String, BusResult> busResults;

    private final Map<String, ThreeWindingsTransformerResult> threeWindingsTransformerResults;

    private final Map<String, HvdcResult> hvdcResults;

    private static final NetworkResult EMPTY = new NetworkResult(Collections.emptyList(), Collections.emptyList(), Collections.emptyList());

    public static NetworkResult empty() {
        return EMPTY;
    }

    public NetworkResult(Collection<BranchResult> branchResults, Collection<BusResult> busResults,
                         Collection<ThreeWindingsTransformerResult> threeWindingsTransformerResults) {
        this(branchResults, busResults, threeWindingsTransformerResults, Collections.emptyList());
    }

    public NetworkResult(Collection<BranchResult> branchResults, Collection<BusResult> busResults,
                         Collection<ThreeWindingsTransformerResult> threeWindingsTransformerResults,
                         Collection<HvdcResult> hvdcResults) {
        this.hvdcResults = Objects.requireNonNull(hvdcResults)
                        .stream()
                        .collect(ImmutableMap.toImmutableMap(HvdcResult::getHvdcLineId, Function.identity()));
        this.branchResults = Objects.requireNonNull(branchResults)
                        .stream()
                        .collect(ImmutableMap.toImmutableMap(BranchResult::getBranchId, Function.identity()));
        this.busResults = Objects.requireNonNull(busResults)
                        .stream()
                        .collect(ImmutableMap.toImmutableMap(BusResult::getBusId, Function.identity()));
        this.threeWindingsTransformerResults = Objects.requireNonNull(threeWindingsTransformerResults)
                        .stream()
                        .collect(ImmutableMap
                                .toImmutableMap(ThreeWindingsTransformerResult::getThreeWindingsTransformerId, Function.identity()));
    }

    public List<BranchResult> getBranchResults() {
        return List.copyOf(branchResults.values());
    }

    public BranchResult getBranchResult(String branchId) {
        return branchResults.get(branchId);
    }

    public List<BusResult> getBusResults() {
        return List.copyOf(busResults.values());
    }

    public BusResult getBusResult(String busId) {
        return busResults.get(busId);
    }

    public List<ThreeWindingsTransformerResult> getThreeWindingsTransformerResults() {
        return List.copyOf(threeWindingsTransformerResults.values());
    }

    /**
     * Results of the monitored HVDC lines. They are not serialized yet.
     */
    @JsonIgnore
    public List<HvdcResult> getHvdcResults() {
        return List.copyOf(hvdcResults.values());
    }

    @JsonIgnore
    public HvdcResult getHvdcResult(String hvdcLineId) {
        return hvdcResults.get(hvdcLineId);
    }

    public ThreeWindingsTransformerResult getThreeWindingsTransformerResult(String threeWindingsTransformerId) {
        return threeWindingsTransformerResults.get(threeWindingsTransformerId);
    }
}
