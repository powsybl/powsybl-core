package com.powsybl.iidm.serde.util;

import com.powsybl.commons.io.TreeDataWriter;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.NetworkSerializerContext;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Stream;

public record TrackedAttribute<T>(String name, Supplier<T> getter, AttributeWriter<T> writer) {

    public record Group<T>(String name, List<TrackedAttribute<T>> trackedAttribute) {
        public boolean hasVariantDiff(Network network, NetworkSerializerContext context, String variantId) {
            return trackedAttribute().stream().anyMatch(a -> a.hasVariantDiff(network, context, variantId));
        }
        public Stream<TrackedAttribute<T>> streamVariantDiff(Network network, NetworkSerializerContext context, String variantId) {
            return trackedAttribute.stream().filter(a -> a.hasVariantDiff(network, context, variantId));
        }
    }

    @FunctionalInterface
    public interface AttributeWriter<T> {
        void write(TreeDataWriter writer, String name, T value);
    }

    public boolean hasVariantDiff(Network network, NetworkSerializerContext context, String variantId) {
        String workingVariant = network.getVariantManager().getWorkingVariantId();
        var originalAttributeValue = getter().get();
        network.getVariantManager().setWorkingVariant(variantId);
        var variantAttributeValue = getter().get();
        network.getVariantManager().setWorkingVariant(workingVariant);
        return !Objects.equals(originalAttributeValue, variantAttributeValue);
    }

    public void writeAttribute(TreeDataWriter writer) {
        this.writer().write(writer, this.name, this.getter().get());
    }

    public static TrackedAttribute<Boolean> ofBoolean(String name, Supplier<Boolean> getter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeBooleanAttribute);
    }

    public static TrackedAttribute<Double> ofDouble(String name, Supplier<Double> getter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeDoubleAttribute);
    }

    public static <E extends Enum<E>> TrackedAttribute<E> ofEnum(String name, Supplier<E> getter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeEnumAttribute);
    }

    public static TrackedAttribute<Integer> ofInt(String name, Supplier<Integer> getter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeIntAttribute);
    }

    public static TrackedAttribute<Integer> ofOptionalInt(String name, Supplier<Integer> getter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeOptionalIntAttribute);
    }

    public static TrackedAttribute<String> ofString(String name, Supplier<String> getter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeStringAttribute);
    }
}
