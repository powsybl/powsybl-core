/**
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion;

import com.powsybl.cgmes.conversion.elements.OperationalLimitConversion;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.iidm.network.*;

import java.util.*;
import java.util.stream.Stream;

/**
 * @author Miora Ralambotiana {@literal <miora.ralambotiana at rte-france.com>}
 * @author Romain Courtier {@literal <romain.courtier at rte-france.com>}
 */
public class LimitsMapping {

    private final Context context;
    private final Map<OperationalLimitsGroup, CurrentLimitsAdder> currentLimitsAdders;
    private final Map<OperationalLimitsGroup, ActivePowerLimitsAdder> activePowerLimitsAdders;
    private final Map<OperationalLimitsGroup, ApparentPowerLimitsAdder> apparentPowerLimitsAdders;

    LimitsMapping(Context context) {
        this.context = Objects.requireNonNull(context);
        this.currentLimitsAdders = new HashMap<>();
        this.activePowerLimitsAdders = new HashMap<>();
        this.apparentPowerLimitsAdders = new HashMap<>();
    }

    /**
     * Get or create the limit adder for the given limits group and limit subclass.
     * Different CGMES OperationalLimit can be mapped to the same IIDM LoadingLimit,
     * hence the need to retrieve the limit adder if it has already been created before.
     * @param limitsGroup The OperationalLimitsGroup to which the LoadingLimitsAdder shall add the limits.
     * @param limitSubClass The operational limit subclass indicating which LoadingLimitsAdder subclass shall be used.
     * @return The LoadingLimitsAdder for the given limits group and limit subclass.
     */
    public LoadingLimitsAdder getLoadingLimitsAdder(OperationalLimitsGroup limitsGroup, String limitSubClass) {
        return switch (limitSubClass) {
            case CgmesNames.CURRENT_LIMIT -> currentLimitsAdders.computeIfAbsent(limitsGroup, s -> limitsGroup.newCurrentLimits());
            case CgmesNames.ACTIVE_POWER_LIMIT -> activePowerLimitsAdders.computeIfAbsent(limitsGroup, s -> limitsGroup.newActivePowerLimits());
            case CgmesNames.APPARENT_POWER_LIMIT -> apparentPowerLimitsAdders.computeIfAbsent(limitsGroup, s -> limitsGroup.newApparentPowerLimits());
            default -> throw new IllegalArgumentException();
        };
    }

    /**
     * Execute the add method for all the valid LoadingLimitsAdder stored in this mapping class.
     * This method shall be called after all the CGMES OperationalLimit have been converted.
     */
    void addAll() {
        // Add all loading limits.
        Stream.of(currentLimitsAdders, activePowerLimitsAdders, apparentPowerLimitsAdders)
                .flatMap(m -> m.values().stream())
                .filter(adder -> !Double.isNaN(adder.getPermanentLimit()) || adder.hasTemporaryLimits())
                .forEach(adder -> {
                    // Low loading limits (tripping current limits) have no permanent limit: there is nothing to fix
                    if (adder.getDetectionKind() == DetectionKind.HIGH) {
                        adder.fixLimits(context.config().getMissingPermanentLimitPercentage(), context::fixed);
                    }
                    adder.add();
                });

        Stream.of(currentLimitsAdders, activePowerLimitsAdders, apparentPowerLimitsAdders).forEach(Map::clear);

        // Add all voltage limits.
        context.network().getVoltageLevelStream().forEach(vl -> OperationalLimitConversion.setNormalVoltageLimit(vl, context));
    }
}
