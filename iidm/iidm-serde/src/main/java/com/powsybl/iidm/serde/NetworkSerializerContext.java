/**
 * Copyright (c) 2016, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 * SPDX-License-Identifier: MPL-2.0
 */
package com.powsybl.iidm.serde;

import com.powsybl.commons.extensions.Extension;
import com.powsybl.commons.io.SerializerContext;
import com.powsybl.commons.io.TreeDataWriter;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TopologyLevel;
import com.powsybl.iidm.serde.anonymizer.Anonymizer;
import com.powsybl.iidm.serde.util.TrackedAttribute;

import java.util.*;
import java.util.stream.Stream;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public class NetworkSerializerContext extends AbstractNetworkSerDeContext<ExportOptions> implements SerializerContext {

    private final TreeDataWriter writer;
    private final ExportOptions options;
    private final BusFilter filter;
    private final boolean valid;
    private final Map<String, List<TrackedAttribute.Group>> variantCandidates;
    private final Set<Identifiable> exportedEquipments;
    private final Map<String, TopologyLevel> voltageLevelExportTopologyLevel;
    private final Map<String, List<Extension<? extends Identifiable<?>>>> extinctExtensionsToSerializeByIdentifiable;

    NetworkSerializerContext(Anonymizer anonymizer, TreeDataWriter writer, ExportOptions options, BusFilter filter, IidmVersion version, boolean valid) {
        super(anonymizer, version);
        this.writer = Objects.requireNonNull(writer);
        this.options = options;
        this.filter = filter;
        this.valid = valid;
        this.exportedEquipments = new HashSet<>();
        this.variantCandidates = new LinkedHashMap<>();
        this.voltageLevelExportTopologyLevel = new HashMap<>();
        this.extinctExtensionsToSerializeByIdentifiable = new HashMap<>();
    }

    @Override
    public TreeDataWriter getWriter() {
        return writer;
    }

    @Override
    public ExportOptions getOptions() {
        return options;
    }

    public BusFilter getFilter() {
        return filter;
    }

    public boolean isValid() {
        return valid;
    }

    public Set<Identifiable> getExportedEquipments() {
        return Collections.unmodifiableSet(exportedEquipments);
    }

    public void addExportedEquipment(Identifiable<?> equipment) {
        exportedEquipments.add(equipment);
    }

    public boolean isExportedEquipment(Identifiable<?> equipment) {
        return exportedEquipments.contains(equipment);
    }

    public Map<String, List<TrackedAttribute.Group>> getVariantCandidates() {
        return variantCandidates;
    }

    @FunctionalInterface
    interface VariantStateWriter<T> {
        void write(T element, Network network, NetworkSerializerContext context, String variantId);
    }

    record VariantCandidate<T extends Identifiable<T>>(T identifiable) { }

    <T extends Identifiable<T>> void registerVariantCandidate(String elementName, String elementId, Stream<TrackedAttribute<?>> trackedAttributes) {
        variantCandidates.computeIfAbsent(elementName, k -> new ArrayList<>()).add(new TrackedAttribute.Group(elementId, trackedAttributes.toList()));
    }

    public Optional<String> getExtensionVersion(String extensionName) {
        return options.getExtensionVersion(extensionName);
    }

    public String getNamespaceURI() {
        return getVersion().getNamespaceURI(valid);
    }

    public void addVoltageLevelExportTopologyLevel(String voltageLevelId, TopologyLevel topologyLevel) {
        if (!voltageLevelId.isEmpty()) {
            voltageLevelExportTopologyLevel.put(voltageLevelId, topologyLevel);
        }
    }

    public TopologyLevel getVoltageLevelExportTopologyLevel(String voltageLevelId) {
        return voltageLevelExportTopologyLevel.get(voltageLevelId);
    }

    public String anonymizeFromMinimumVersion(String val, IidmVersion version) {
        return getVersion().compareTo(version) >= 0 ? getAnonymizer().anonymizeString(val) : val;
    }

    public void addExtinctExtensionsToSerialize(String identifiableId, Extension<? extends Identifiable<?>> extension) {
        extinctExtensionsToSerializeByIdentifiable.computeIfAbsent(identifiableId, k -> new ArrayList<>()).add(extension);
    }

    public Stream<Extension<Identifiable<?>>> getExtinctExtensionsToSerialize(String identifiableId) {
        return extinctExtensionsToSerializeByIdentifiable.containsKey(identifiableId) ?
            extinctExtensionsToSerializeByIdentifiable.get(identifiableId).stream()
                    .map(e -> (Extension<Identifiable<?>>) e) : Stream.empty();
    }
}
