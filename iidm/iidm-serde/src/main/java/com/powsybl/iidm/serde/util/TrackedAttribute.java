package com.powsybl.iidm.serde.util;

import com.powsybl.commons.io.TreeDataWriter;

import java.util.function.Supplier;
import java.util.stream.Stream;

public record TrackedAttribute<T>(String name, Supplier<T> getter, AttributeWriter<T> writer) {

    public record Group(String name, Stream<TrackedAttribute<?>> trackedAttribute) {
    }

    @FunctionalInterface
    public interface AttributeWriter<T> {
        void write(TreeDataWriter writer, String name, T value);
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

    public static TrackedAttribute<String> ofString(String name, Supplier<String> getter) {
        return new TrackedAttribute<>(name, getter, TreeDataWriter::writeStringAttribute);
    }
}
