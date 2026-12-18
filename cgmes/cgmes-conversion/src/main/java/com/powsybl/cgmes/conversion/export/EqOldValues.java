/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.LoadingLimits;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.events.UpdateNetworkEvent;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.util.*;
import java.util.regex.Matcher;

/**
 * The EQ values of a network before a set of recorded changes, as {@link SshOldValues} does for the SSH values.
 * The impedances and the voltage limits have the old value of their first event.
 * The limits have their old values for each limits group and each acceptable duration.
 * If a limits object was replaced, the limits before the changes are the replaced object,
 * with the old values of the events before its replacement. The later events of these limits are not used.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
final class EqOldValues {

    /**
     * No old values: each value is the live value of the network.
     */
    static final EqOldValues NONE = new EqOldValues(SshOldValues.NONE);

    /** The attributes of the limits events: limits1_CURRENT, limits_ACTIVE_POWER.permanentLimit, limits2_CURRENT.temporaryLimit.value */
    private static final String PERMANENT_LIMIT = ".permanentLimit";
    private static final String GROUP_ID = "groupId";
    private static final String VALUE = "value";

    private final SshOldValues values;
    private final Map<String, Optional<LoadingLimits>> replacedLimits = new HashMap<>();
    private final Map<String, Double> limitValues = new HashMap<>();
    private final Map<String, String> unknownLimitsById = new HashMap<>();

    private EqOldValues(SshOldValues values) {
        this.values = values;
    }

    /**
     * Get the old values that the given events record on the given network.
     */
    static EqOldValues of(Network network, Collection<NetworkEvent> events) {
        EqOldValues oldValues = new EqOldValues(SshOldValues.of(network, events));
        for (NetworkEvent event : events) {
            if (event instanceof UpdateNetworkEvent e && e.variantId() == null) {
                Matcher limits = EqExportedIdentifiables.LIMITS.matcher(e.attribute());
                if (limits.matches()) {
                    oldValues.addLimitsEvent(e, limits.group(1), limits.group(3));
                }
            }
        }
        return oldValues;
    }

    private void addLimitsEvent(UpdateNetworkEvent event, String limitsAttribute, String valueAttribute) {
        try {
            String limitsKey = key(event.id(), limitsAttribute, (String) component(event.oldValue(), GROUP_ID));
            if (valueAttribute == null && !replacedLimits.containsKey(limitsKey)) {
                replacedLimits.put(limitsKey, Optional.ofNullable((LoadingLimits) component(event.oldValue(), VALUE)));
            } else if (PERMANENT_LIMIT.equals(valueAttribute) && !replacedLimits.containsKey(limitsKey)) {
                limitValues.putIfAbsent(limitsKey, (Double) component(event.oldValue(), VALUE));
            } else if (valueAttribute != null && !replacedLimits.containsKey(limitsKey)) {
                limitValues.putIfAbsent(key(limitsKey, component(event.oldValue(), "acceptableDuration")), (Double) component(event.oldValue(), VALUE));
            }
        } catch (ClassCastException | IllegalArgumentException e) {
            unknownLimitsById.putIfAbsent(event.id(), String.format("The old value of %s of %s is unknown: %s",
                event.attribute(), event.id(), event.oldValue()));
        }
    }

    // The given component of an old value that is a record
    private static Object component(Object oldValue, String name) {
        Object value = null;
        boolean found = false;
        if (oldValue instanceof Record oldRecord) {
            for (RecordComponent recordComponent : oldRecord.getClass().getRecordComponents()) {
                if (recordComponent.getName().equals(name)) {
                    value = invoke(recordComponent, oldRecord);
                    found = true;
                }
            }
        }
        if (!found) {
            throw new IllegalArgumentException("No component " + name + " in " + oldValue);
        }
        return value;
    }

    private static Object invoke(RecordComponent recordComponent, Record oldRecord) {
        try {
            return recordComponent.getAccessor().invoke(oldRecord);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static String key(Object... parts) {
        return String.join("#", Arrays.stream(parts).map(String::valueOf).toList());
    }

    double getDouble(Identifiable<?> identifiable, String attribute, double liveValue) {
        return values.getDouble(identifiable, attribute, liveValue);
    }

    /**
     * Check that the old values of all the limits of the identifiable are known.
     *
     * @throws SshOldValues.UnknownOldValueException if a limits event of the identifiable has an unexpected old value,
     * for example the change of the selected limits group
     */
    void checkLimits(Identifiable<?> identifiable) {
        String unknown = unknownLimitsById.get(identifiable.getId());
        if (unknown != null) {
            throw new SshOldValues.UnknownOldValueException(unknown);
        }
    }

    /**
     * The limits before the changes, for the given limits attribute (for example {@code limits1_CURRENT}) and group.
     */
    Optional<LoadingLimits> getLimits(Identifiable<?> identifiable, String limitsAttribute, String groupId, Optional<LoadingLimits> liveLimits) {
        return replacedLimits.getOrDefault(key(identifiable.getId(), limitsAttribute, groupId), liveLimits);
    }

    double getPermanentLimit(Identifiable<?> identifiable, String limitsAttribute, String groupId, double liveValue) {
        return limitValues.getOrDefault(key(identifiable.getId(), limitsAttribute, groupId), liveValue);
    }

    double getTemporaryLimitValue(Identifiable<?> identifiable, String limitsAttribute, String groupId, int acceptableDuration, double liveValue) {
        return limitValues.getOrDefault(key(identifiable.getId(), limitsAttribute, groupId, acceptableDuration), liveValue);
    }
}
