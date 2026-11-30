package com.powsybl.iidm.serde.util;


import com.powsybl.commons.io.TreeDataWriter;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

public record TrackedAttribute<T>(String name, Supplier<T> getter, AttributeWriter<T> writer) {
    @FunctionalInterface
    public interface AttributeWriter<T> {
        void write(TreeDataWriter writer, String name, T value);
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

    public static TrackedAttribute<String> ofString(String name, Supplier<String> getter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeStringAttribute);
    }

    public Snapshot<T> snapshot() {
        return new Snapshot<>(this, getter.get());
    }

    public record Snapshot<T>(TrackedAttribute<T> trackedAttribute, T attribueValue) {
        public Optional<Consumer<TreeDataWriter>> diff() {
            T attribueValueAfter = trackedAttribute.getter().get();
            return !Objects.equals(attribueValue, attribueValueAfter)
                    ? Optional.of(writer -> trackedAttribute.writer().write(writer, trackedAttribute.name(), attribueValueAfter))
                    : Optional.empty();
        }
    }
}