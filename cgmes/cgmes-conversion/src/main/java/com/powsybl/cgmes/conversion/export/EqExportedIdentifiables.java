/**
 * Copyright (c) 2026, Elia Group (http://www.eliagroup.eu)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.cgmes.conversion.export;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.events.NetworkEvent;
import com.powsybl.iidm.network.events.UpdateNetworkEvent;
import com.powsybl.iidm.network.events.VariantNetworkEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.util.Map.entry;

/**
 * Build the identifiables of an EQ difference export from the events recorded on a network,
 * for example with a {@link com.powsybl.iidm.network.NetworkEventRecorder}.
 *
 * <p>An EQ difference writes the EQ objects of each changed identifiable that contain the changed value.
 * A change is supported only if these objects contain it: an impedance of a line, a boundary line or a transformer,
 * a limit value or a duration of a temporary limit, or a voltage limit of a voltage level.
 * The changes that the SSH export supports are left to the SSH export. The other changes are unsupported,
 * and {@link SshExportedIdentifiables.UnsupportedChangeBehavior} tells what to do with them.</p>
 *
 * @author Marcos de Miguel {@literal <demiguelm at aia.es>}
 */
public final class EqExportedIdentifiables {

    private static final Logger LOGGER = LoggerFactory.getLogger(EqExportedIdentifiables.class);

    /** The impedance of a leg of a three windings transformer: leg1.r, leg2.x, ... */
    private static final Pattern LEG = Pattern.compile("^leg\\d\\.");

    /** The limits of a side or of a leg: limits1_CURRENT, limits_ACTIVE_POWER.permanentLimit, limits3_APPARENT_POWER.temporaryLimit.value, ... */
    /**
     * The attribute of a limits event: the limits attribute, the limit type, and the attribute of a value or null.
     */
    static final Pattern LIMITS = Pattern.compile("^(limits\\d?_(CURRENT|ACTIVE_POWER|APPARENT_POWER))(\\.permanentLimit|\\.temporaryLimit\\.value)?$");

    private static final List<String> LIMITS_CAPABILITIES = Stream.of(LimitType.CURRENT, LimitType.ACTIVE_POWER, LimitType.APPARENT_POWER)
        .flatMap(type -> Stream.of("limits_" + type, "limits_" + type + ".permanentLimit", "limits_" + type + ".temporaryLimit.value"))
        .toList();

    /** The attributes that the EQ objects of each type of identifiable contain. */
    private static final Map<Class<? extends Identifiable>, Set<String>> SUPPORTED_ATTRIBUTES = Map.ofEntries(
        entry(Line.class, withLimits("r", "x", "g1", "b1", "g2", "b2")),
        entry(BoundaryLine.class, withLimits("r", "x", "g", "b")),
        entry(TwoWindingsTransformer.class, withLimits("r", "x", "g", "b")),
        entry(ThreeWindingsTransformer.class, withLimits("leg.r", "leg.x", "leg.g", "leg.b")),
        entry(VoltageLevel.class, Set.of("lowVoltageLimit", "highVoltageLimit")));

    private EqExportedIdentifiables() {
    }

    private static Set<String> withLimits(String... attributes) {
        Set<String> supported = new HashSet<>(List.of(attributes));
        supported.addAll(LIMITS_CAPABILITIES);
        return Set.copyOf(supported);
    }

    /**
     * The changes that an EQ difference can write, as a map from the simple name of the IIDM interface to its supported changes.
     * The changes are the attributes of the events without the number of the leg or of the side,
     * for example {@code leg.r} or {@code limits_CURRENT.permanentLimit}.
     * The change {@code limits_CURRENT} is a new limits object: it is supported only if it changes durations of temporary limits.
     */
    public static Map<String, Set<String>> capabilities() {
        Map<String, Set<String>> capabilities = new TreeMap<>();
        SUPPORTED_ATTRIBUTES.forEach((type, attributes) -> capabilities.put(type.getSimpleName(), Collections.unmodifiableSet(new TreeSet<>(attributes))));
        return Collections.unmodifiableMap(capabilities);
    }

    /**
     * The change of {@link #capabilities()} that contains the attribute of an event.
     */
    static String capability(String attribute) {
        Matcher limits = LIMITS.matcher(attribute);
        return limits.matches() ? "limits_" + limits.group(2) + Objects.toString(limits.group(3), "") : LEG.matcher(attribute).replaceFirst("leg.");
    }

    /**
     * The identifiables changed by the events, each one only once, in the order of their first event.
     * The events that are not a change of the network state, and the changes that the SSH export supports, are skipped.
     *
     * @param network the network of the events
     * @param events the recorded events
     * @param behavior what to do with a change that no difference can write
     * @param context the context of the export
     * @throws PowsyblException with {@link SshExportedIdentifiables.UnsupportedChangeBehavior#FAIL}, at the first unsupported change
     */
    public static Set<Identifiable<?>> fromEvents(Network network, Collection<NetworkEvent> events,
                                                  SshExportedIdentifiables.UnsupportedChangeBehavior behavior, CgmesExportContext context) {
        Objects.requireNonNull(network);
        Objects.requireNonNull(events);
        Objects.requireNonNull(behavior);
        Objects.requireNonNull(context);
        Set<Identifiable<?>> identifiables = new LinkedHashSet<>();
        for (NetworkEvent event : events) {
            String reason = event instanceof VariantNetworkEvent ? null : unsupportedReason(network, event, context);
            // Skip the events that are not a change of the network state, and the changes of the SSH export
            boolean skipped = event instanceof VariantNetworkEvent || reason != null && SshExportedIdentifiables.isSupported(network, event);
            if (!skipped && reason == null) {
                identifiables.add(network.getIdentifiable(((UpdateNetworkEvent) event).id()));
            } else if (!skipped) {
                unsupported(event, reason, behavior);
            }
        }
        return identifiables;
    }

    /**
     * True if the EQ objects of the identifiable of the event contain the changed attribute, whatever the export.
     */
    static boolean isSupported(Network network, NetworkEvent event) {
        return event instanceof UpdateNetworkEvent e && e.variantId() == null && isSupportedAttribute(network.getIdentifiable(e.id()), e.attribute());
    }

    /**
     * Why the EQ difference cannot write the change, or null if it can write it.
     */
    private static String unsupportedReason(Network network, NetworkEvent event, CgmesExportContext context) {
        String reason = null;
        if (!(event instanceof UpdateNetworkEvent e)) {
            reason = "only the changes of attributes can be exported, but this is a " + event.getClass().getSimpleName();
        } else if (e.variantId() != null) {
            reason = "the EQ data does not depend on the variant, but the change was recorded on variant " + e.variantId();
        } else if (network.getIdentifiable(e.id()) == null) {
            reason = "the network has no identifiable with id " + e.id();
        } else if (!isSupportedAttribute(network.getIdentifiable(e.id()), e.attribute())) {
            reason = "no EQ data of " + network.getIdentifiable(e.id()).getType() + " in an EQ difference contains this value";
        } else if (context.isCim16BusBranchExport() && isPowerLimit(capability(e.attribute()))) {
            reason = "a CGMES 2.4 bus-branch EQ export writes no ActivePowerLimit and no ApparentPowerLimit";
        }
        return reason;
    }

    private static boolean isPowerLimit(String capability) {
        return capability.startsWith("limits_ACTIVE_POWER") || capability.startsWith("limits_APPARENT_POWER");
    }

    private static boolean isSupportedAttribute(Identifiable<?> identifiable, String attribute) {
        String capability = capability(attribute);
        return identifiable != null && SUPPORTED_ATTRIBUTES.entrySet().stream()
            .anyMatch(e -> e.getKey().isInstance(identifiable) && e.getValue().contains(capability));
    }

    private static void unsupported(NetworkEvent event, String reason, SshExportedIdentifiables.UnsupportedChangeBehavior behavior) {
        String change = event instanceof UpdateNetworkEvent e ? e.id() + "." + e.attribute() : String.valueOf(event);
        String message = "Change can not be exported to an EQ difference: " + reason + ". Change: " + change + ". " + EquipmentExport.EQ_DIFFERENCE_DOC;
        if (behavior == SshExportedIdentifiables.UnsupportedChangeBehavior.FAIL) {
            throw new PowsyblException(message);
        }
        LOGGER.warn("{}", message);
    }
}
