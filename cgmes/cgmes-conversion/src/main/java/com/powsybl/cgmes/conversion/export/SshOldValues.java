/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.events.ExtensionCreationNetworkEvent;
import com.powsybl.iidm.network.events.ExtensionUpdateNetworkEvent;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.events.UpdateNetworkEvent;

import java.util.*;

/**
 * The values of a network before a set of recorded changes.
 * A changed attribute has the old value of its first event. An attribute with no event has its live value, because it did not change.
 * The events of the working variant and the events with no variant are used. The events of the other variants are not used.
 * An old value that is null, or that has an unexpected type, is unknown: the methods throw an {@link UnknownOldValueException}.
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
final class SshOldValues {

    /**
     * The old value of an attribute is unknown, so the state before the changes cannot be described.
     */
    static final class UnknownOldValueException extends PowsyblException {
        UnknownOldValueException(String message) {
            super(message);
        }
    }

    /**
     * No old values: each value is the live value of the network.
     */
    static final SshOldValues NONE = new SshOldValues();

    private final Map<String, Map<String, Object>> oldValuesById = new HashMap<>();
    private final Map<String, Set<String>> createdExtensionsById = new HashMap<>();

    private SshOldValues() {
    }

    /**
     * Get the old values that the given events record on the working variant of the given network.
     */
    static SshOldValues of(Network network, Collection<NetworkEvent> events) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(events);
        String workingVariantId = network.getVariantManager().getWorkingVariantId();
        SshOldValues oldValues = new SshOldValues();
        for (NetworkEvent event : events) {
            switch (event) {
                case UpdateNetworkEvent e when isOfVariant(e.variantId(), workingVariantId) ->
                    oldValues.addFirst(e.id(), e.attribute(), e.oldValue());
                case ExtensionUpdateNetworkEvent e when isOfVariant(e.variantId(), workingVariantId) ->
                    oldValues.addFirst(e.id(), extensionAttribute(e.extensionName(), e.attribute()), e.oldValue());
                case ExtensionCreationNetworkEvent e ->
                    oldValues.createdExtensionsById.computeIfAbsent(e.id(), k -> new HashSet<>()).add(e.extensionName());
                default -> {
                    // The other events change no value of the network state
                }
            }
        }
        return oldValues;
    }

    private static boolean isOfVariant(String variantId, String workingVariantId) {
        return variantId == null || variantId.equals(workingVariantId);
    }

    private static String extensionAttribute(String extensionName, String attribute) {
        return extensionName + "#" + attribute;
    }

    private void addFirst(String id, String attribute, Object oldValue) {
        Map<String, Object> oldValues = oldValuesById.computeIfAbsent(id, k -> new HashMap<>());
        if (!oldValues.containsKey(attribute)) {
            oldValues.put(attribute, oldValue);
        }
    }

    /**
     * True if the attribute of the identifiable has an event.
     */
    boolean isChanged(Identifiable<?> identifiable, String attribute) {
        Map<String, Object> oldValues = oldValuesById.get(identifiable.getId());
        return oldValues != null && oldValues.containsKey(attribute);
    }

    /**
     * True if the changes created the extension of the identifiable. Before the changes, the identifiable had no such extension.
     */
    boolean isExtensionCreated(Identifiable<?> identifiable, String extensionName) {
        Set<String> createdExtensions = createdExtensionsById.get(identifiable.getId());
        return createdExtensions != null && createdExtensions.contains(extensionName);
    }

    double getDouble(Identifiable<?> identifiable, String attribute, double liveValue) {
        return isChanged(identifiable, attribute) ? oldValue(identifiable, attribute, Number.class).doubleValue() : liveValue;
    }

    float getFloat(Identifiable<?> identifiable, String attribute, float liveValue) {
        return isChanged(identifiable, attribute) ? oldValue(identifiable, attribute, Number.class).floatValue() : liveValue;
    }

    int getInt(Identifiable<?> identifiable, String attribute, int liveValue) {
        return isChanged(identifiable, attribute) ? oldValue(identifiable, attribute, Number.class).intValue() : liveValue;
    }

    boolean getBoolean(Identifiable<?> identifiable, String attribute, boolean liveValue) {
        return isChanged(identifiable, attribute) ? oldValue(identifiable, attribute, Boolean.class) : liveValue;
    }

    <T> T getObject(Identifiable<?> identifiable, String attribute, Class<T> type, T liveValue) {
        return isChanged(identifiable, attribute) ? oldValue(identifiable, attribute, type) : liveValue;
    }

    double getExtensionDouble(Identifiable<?> identifiable, String extensionName, String attribute, double liveValue) {
        return getDouble(identifiable, extensionAttribute(extensionName, attribute), liveValue);
    }

    /**
     * The old value of an attribute of an extension. If the changes created the extension, the old value is the given value of a missing extension.
     */
    int getExtensionInt(Identifiable<?> identifiable, String extensionName, String attribute, int valueOfMissingExtension, int liveValue) {
        if (isExtensionCreated(identifiable, extensionName)) {
            return valueOfMissingExtension;
        }
        return getInt(identifiable, extensionAttribute(extensionName, attribute), liveValue);
    }

    private <T> T oldValue(Identifiable<?> identifiable, String attribute, Class<T> type) {
        Object oldValue = oldValuesById.get(identifiable.getId()).get(attribute);
        if (!type.isInstance(oldValue)) {
            throw new UnknownOldValueException(String.format("The old value of %s of %s is not a %s: %s",
                attribute, identifiable.getId(), type.getSimpleName(), oldValue));
        }
        return type.cast(oldValue);
    }
}
