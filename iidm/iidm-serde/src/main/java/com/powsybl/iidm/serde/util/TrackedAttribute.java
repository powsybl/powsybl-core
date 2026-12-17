package com.powsybl.iidm.serde.util;

import com.powsybl.commons.io.TreeDataWriter;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.NetworkSerializerContext;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

public record TrackedAttribute<T>(String name, Supplier<T> getter, AttributeWriter<T> writer, AttributeReader<T> reader, Consumer<T> setter) {

    public record Group<T>(String id, List<TrackedAttribute<T>> trackedAttributes) {
        public boolean hasVariantDiff(Network network, NetworkSerializerContext context, String variantId) {
            return trackedAttributes().stream().anyMatch(a -> a.hasVariantDiff(network, context, variantId));
        }
    }

    @FunctionalInterface
    public interface AttributeWriter<T> {
        void write(TreeDataWriter writer, String name, T value);
    }

    @FunctionalInterface
    public interface AttributeReader<T> {
        T read(TreeDataReader reader, String name);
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

    public void readAndApply(TreeDataReader treeDataReader) {
        T value = reader.read(treeDataReader, name);
        setter.accept(value);
    }

    public static TrackedAttribute<Boolean> ofBoolean(String name, Supplier<Boolean> getter, Consumer<Boolean> setter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeBooleanAttribute,
                (r, n) -> r.readOptionalBooleanAttribute(n).orElse(null), setter);
    }

    public static TrackedAttribute<Double> ofDouble(String name, Supplier<Double> getter, Consumer<Double> setter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeDoubleAttribute,
                TreeDataReader::readDoubleAttribute, setter);
    }

    public static <E extends Enum<E>> TrackedAttribute<E> ofEnum(String name, Class<E> enumClass, Supplier<E> getter, Consumer<E> setter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeEnumAttribute,
                (r, n) -> r.readEnumAttribute(n, enumClass, null), setter);
    }

    public static TrackedAttribute<Integer> ofInt(String name, Supplier<Integer> getter, Consumer<Integer> setter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeIntAttribute,
                TreeDataReader::readIntAttribute, setter);
    }

    public static TrackedAttribute<Integer> ofOptionalInt(String name, Supplier<Integer> getter, Consumer<Integer> setter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeOptionalIntAttribute,
                TrackedAttribute::readOptionalInt, setter);
    }

    public static TrackedAttribute<String> ofString(String name, Supplier<String> getter, Consumer<String> setter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeStringAttribute,
                (r, n) -> r.readStringAttribute(n, null), setter);
    }

    private static Integer readOptionalInt(TreeDataReader reader, String name) {
        OptionalInt value = reader.readOptionalIntAttribute(name);
        return value.isPresent() ? value.getAsInt() : null;
    }
}
